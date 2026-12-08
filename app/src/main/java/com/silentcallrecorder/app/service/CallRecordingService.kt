package com.silentcallrecorder.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CallRecordingService : Service() {

    private var mediaRecorder: MediaRecorder? = null
    private var currentFilePath: String? = null
    private var isRecording = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startAsForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        when (intent?.action) {
            ACTION_START_RECORDING -> startSimCallRecording()
            ACTION_STOP_RECORDING -> stopSimCallRecording()
        }
        return START_STICKY
    }

    private fun startSimCallRecording() {
        if (isRecording) return
        val prefs = getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        try {
            val outDir = File(getExternalFilesDir(null), "Recordings").apply {
                if (!exists()) mkdirs()
            }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val outFile = File(outDir, "SIM_Call_$stamp.m4a")
            currentFilePath = outFile.absolutePath

            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }

            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }

            mediaRecorder = recorder
            isRecording = true
            prefs.edit().putString("last_rec_status", "Recording started: ${outFile.name}").apply()
        } catch (ex: Exception) {
            prefs.edit().putString("last_rec_status", "Blocked/Failed: ${ex.javaClass.simpleName}").apply()
            stopSimCallRecording()
        }
    }

    private fun stopSimCallRecording() {
        val prefs = getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        try {
            mediaRecorder?.apply {
                stop()
                release()
            }
            currentFilePath?.let { path ->
                val f = File(path)
                if (f.exists() && f.length() > 0L) {
                    prefs.edit().putString("last_rec_status", "Saved: ${f.name} (${f.length() / 1024} KB)").apply()
                } else {
                    runCatching { f.delete() }
                    prefs.edit().putString("last_rec_status", "Empty audio file discarded").apply()
                }
            }
        } catch (ex: Exception) {
            currentFilePath?.let { path ->
                runCatching { File(path).delete() }
            }
            prefs.edit().putString("last_rec_status", "Stop error: ${ex.javaClass.simpleName}").apply()
        } finally {
            mediaRecorder = null
            isRecording = false
            currentFilePath = null
        }
    }

    override fun onDestroy() {
        stopSimCallRecording()
        super.onDestroy()
    }

    private fun startAsForeground() {
        val notification = buildNotification()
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

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Silent Call Recorder")
            .setContentText("SIM call monitor active")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "SIM Call Recorder",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "scr_sim_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START_RECORDING = "com.silentcallrecorder.app.START_SIM_RECORDING"
        const val ACTION_STOP_RECORDING = "com.silentcallrecorder.app.STOP_SIM_RECORDING"
    }
}
