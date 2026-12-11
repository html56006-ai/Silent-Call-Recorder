package com.silentcallrecorder.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

class CallRecordingService : Service() {

    private lateinit var captureHelper: CallAudioCaptureHelper
    private var isRecordingActive = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        captureHelper = CallAudioCaptureHelper(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_RECORDING -> {
                val direction = intent.getStringExtra(EXTRA_CALL_DIRECTION) ?: "CALL"
                startAsForeground("Recording $direction call...")
                if (!isRecordingActive) {
                    val created = captureHelper.startRecording(direction)
                    isRecordingActive = created != null
                    if (!isRecordingActive) {
                        clearForegroundAndNotification()
                        stopSelf()
                    }
                }
            }
            ACTION_STOP_RECORDING -> {
                if (isRecordingActive) {
                    captureHelper.stopRecording()
                    isRecordingActive = false
                }
                clearForegroundAndNotification()
                stopSelf()
            }
            else -> {
                clearForegroundAndNotification()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun clearForegroundAndNotification() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        runCatching {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.cancel(NOTIFICATION_ID)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (isRecordingActive) {
            captureHelper.stopRecording()
            isRecordingActive = false
        }
        clearForegroundAndNotification()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (isRecordingActive) {
            captureHelper.stopRecording()
            isRecordingActive = false
        }
        clearForegroundAndNotification()
        super.onDestroy()
    }

    private fun startAsForeground(message: String) {
        val notification = buildNotification(message)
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

    private fun buildNotification(message: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Silent Call Recorder")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setOngoing(false)
            .setAutoCancel(true)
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
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.createNotificationChannel(channel)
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
