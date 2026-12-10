package com.silentcallrecorder.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CallRecordingService : Service() {

    private var mediaRecorder: MediaRecorder? = null
    private var currentFile: File? = null
    private var isRecording = false
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_RECORDING -> {
                val direction = intent.getStringExtra(EXTRA_CALL_DIRECTION) ?: "CALL"
                startAsForeground("Recording $direction call...")
                if (!isRecording) {
                    beginCallRecording(direction)
                }
            }
            ACTION_STOP_RECORDING -> {
                finishCallRecording()
            }
        }
        return START_STICKY
    }

    private fun keepMicActive() {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (am.isMicrophoneMute) {
                am.isMicrophoneMute = false
            }
        }
    }

    private fun beginCallRecording(direction: String) {
        keepMicActive()
        val prefs = getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        val outDir = File(getExternalFilesDir(null), "Recordings").apply {
            if (!exists()) mkdirs()
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

        val sources = listOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.DEFAULT,
            MediaRecorder.AudioSource.CAMCORDER
        )

        // Attempt 1: Low/voice-band MPEG_4 + AAC (16kHz mono)
        val m4aFile = File(outDir, "${direction}_$stamp.m4a")
        for (src in sources) {
            if (tryStartRecorder(m4aFile, src, MediaRecorder.OutputFormat.MPEG_4, MediaRecorder.AudioEncoder.AAC, 16000, 32000)) {
                currentFile = m4aFile
                isRecording = true
                prefs.edit().putString("last_rec_status", "Recording ($direction): ${m4aFile.name}").apply()
                return
            }
        }

        // Attempt 2: Low-frequency AMR_WB / AMR_NB (8kHz/16kHz) so file always creates
        val amrFile = File(outDir, "${direction}_$stamp.3gp")
        for (src in sources) {
            if (tryStartRecorder(amrFile, src, MediaRecorder.OutputFormat.THREE_GPP, MediaRecorder.AudioEncoder.AMR_NB, 8000, 12200)) {
                currentFile = amrFile
                isRecording = true
                prefs.edit().putString("last_rec_status", "Recording ($direction): ${amrFile.name}").apply()
                return
            }
        }

        isRecording = false
        currentFile = null
        prefs.edit().putString("last_rec_status", "Could not open recorder on call").apply()
    }

    private fun tryStartRecorder(
        outFile: File,
        source: Int,
        outputFormat: Int,
        audioEncoder: Int,
        sampleRate: Int,
        bitRate: Int
    ): Boolean {
        return try {
            keepMicActive()
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.apply {
                setAudioSource(source)
                setOutputFormat(outputFormat)
                setAudioEncoder(audioEncoder)
                setAudioChannels(1)
                setAudioSamplingRate(sampleRate)
                setAudioEncodingBitRate(bitRate)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            mediaRecorder = rec
            true
        } catch (_: Exception) {
            runCatching { mediaRecorder?.release() }
            mediaRecorder = null
            false
        }
    }

    private fun finishCallRecording() {
        val prefs = getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        val fileRef = currentFile
        try {
            mediaRecorder?.apply {
                stop()
                release()
            }
            if (fileRef != null && fileRef.exists()) {
                val kb = maxOf(1L, fileRef.length() / 1024L)
                prefs.edit().putString("last_rec_status", "Saved: ${fileRef.name} ($kb KB)").apply()
            }
        } catch (_: Exception) {
            if (fileRef != null && fileRef.exists()) {
                prefs.edit().putString("last_rec_status", "Saved: ${fileRef.name}").apply()
            }
        } finally {
            mediaRecorder = null
            currentFile = null
            isRecording = false
            keepMicActive()
            removeForegroundNotification()
        }
    }

    private fun removeForegroundNotification() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        finishCallRecording()
        super.onDestroy()
    }

    private fun startAsForeground(msg: String) {
        val notification = buildNotification(msg)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(msg: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Silent Call Recorder")
            .setContentText(msg)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setOngoing(false)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Call Recorder",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                enableVibration(false)
                setSound(null, null)
                setShowBadge(false)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "scr_call_channel"
        const val NOTIFICATION_ID = 1001
        const val EXTRA_CALL_DIRECTION = "extra_call_direction"
        const val ACTION_START_RECORDING = "com.silentcallrecorder.app.START_RECORDING"
        const val ACTION_STOP_RECORDING = "com.silentcallrecorder.app.STOP_RECORDING"
    }
}
