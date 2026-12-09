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
    private var currentFilePath: String? = null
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
                val directionTag = intent.getStringExtra(EXTRA_CALL_DIRECTION) ?: "CALL"
                startAsForeground("Recording $directionTag audio...")
                mainHandler.removeCallbacksAndMessages(null)
                mainHandler.postDelayed({
                    startRecordingInternal(directionTag)
                }, 300L)
            }
            ACTION_STOP_RECORDING -> {
                mainHandler.removeCallbacksAndMessages(null)
                stopRecordingInternal()
            }
        }
        return START_STICKY
    }

    private fun ensureMicReady() {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (am != null) {
                if (am.isMicrophoneMute) {
                    am.isMicrophoneMute = false
                }
            }
        }
    }

    private fun startRecordingInternal(directionTag: String) {
        if (isRecording) return
        ensureMicReady()

        val prefs = getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        val outDir = File(getExternalFilesDir(null), "Recordings").apply {
            if (!exists()) mkdirs()
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(outDir, "${directionTag}_$stamp.m4a")
        currentFilePath = outFile.absolutePath

        val sources = listOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.CAMCORDER,
            MediaRecorder.AudioSource.DEFAULT
        )

        for (source in sources) {
            try {
                ensureMicReady()
                val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    MediaRecorder(this)
                } else {
                    @Suppress("DEPRECATION")
                    MediaRecorder()
                }
                recorder.apply {
                    setAudioSource(source)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioEncodingBitRate(128000)
                    setAudioSamplingRate(44100)
                    setOutputFile(outFile.absolutePath)
                    prepare()
                    start()
                }
                mediaRecorder = recorder
                isRecording = true
                prefs.edit().putString("last_rec_status", "Recording: ${outFile.name}").apply()
                return
            } catch (_: Exception) {
                runCatching { File(outFile.absolutePath).delete() }
            }
        }

        isRecording = false
        currentFilePath = null
        removeForegroundNotification()
        prefs.edit().putString("last_rec_status", "Could not open mic stream").apply()
    }

    private fun stopRecordingInternal() {
        val prefs = getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        try {
            mediaRecorder?.apply {
                stop()
                release()
            }
            currentFilePath?.let { path ->
                val f = File(path)
                if (f.exists() && f.length() >= 1024L) {
                    prefs.edit().putString("last_rec_status", "Saved: ${f.name} (${f.length() / 1024} KB)").apply()
                } else {
                    runCatching { f.delete() }
                }
            }
        } catch (_: Exception) {
            currentFilePath?.let { path -> runCatching { File(path).delete() } }
        } finally {
            mediaRecorder = null
            isRecording = false
            currentFilePath = null
            ensureMicReady()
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
        stopRecordingInternal()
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
