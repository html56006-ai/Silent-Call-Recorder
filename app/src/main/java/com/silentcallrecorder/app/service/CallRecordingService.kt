package com.silentcallrecorder.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat

class CallRecordingService : Service() {

    private lateinit var captureHelper: CallAudioCaptureHelper
    private var isRecordingActive = false
    private var sawOffhook = false
    private var telephonyManager: TelephonyManager? = null

    @Suppress("DEPRECATION")
    private var legacyPhoneListener: PhoneStateListener? = null
    private var modernCallStateCallback: Any? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        captureHelper = CallAudioCaptureHelper(this)
        createNotificationChannel()
        registerAutoStopCallWatcher()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_RECORDING -> {
                val direction = intent.getStringExtra(EXTRA_CALL_DIRECTION) ?: "CALL"
                startAsForeground("Recording $direction call (Tap to stop)")
                if (!isRecordingActive) {
                    val created = captureHelper.startRecording(direction)
                    isRecordingActive = created != null
                    if (!isRecordingActive) {
                        shutdownServiceAndNotification()
                    }
                }
            }
            ACTION_STOP_RECORDING -> {
                shutdownServiceAndNotification()
            }
            else -> {
                shutdownServiceAndNotification()
            }
        }
        return START_NOT_STICKY
    }

    private fun registerAutoStopCallWatcher() {
        runCatching {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return
            telephonyManager = tm

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        handleTelephonyState(state)
                    }
                }
                modernCallStateCallback = cb
                tm.registerTelephonyCallback(mainExecutor, cb)
            } else {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        handleTelephonyState(state)
                    }
                }
                legacyPhoneListener = listener
                @Suppress("DEPRECATION")
                tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            }
        }
    }

    private fun unregisterAutoStopCallWatcher() {
        runCatching {
            val tm = telephonyManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (modernCallStateCallback as? TelephonyCallback)?.let {
                    tm.unregisterTelephonyCallback(it)
                }
            } else {
                @Suppress("DEPRECATION")
                legacyPhoneListener?.let {
                    tm.listen(it, PhoneStateListener.LISTEN_NONE)
                }
            }
        }
        modernCallStateCallback = null
        legacyPhoneListener = null
    }

    private fun handleTelephonyState(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                sawOffhook = true
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                if (sawOffhook || isRecordingActive) {
                    shutdownServiceAndNotification()
                }
            }
        }
    }

    private fun shutdownServiceAndNotification() {
        if (isRecordingActive) {
            captureHelper.stopRecording()
            isRecordingActive = false
        }
        unregisterAutoStopCallWatcher()
        clearForegroundAndNotification()
        stopSelf()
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
            manager?.cancelAll()
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        shutdownServiceAndNotification()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (isRecordingActive) {
            captureHelper.stopRecording()
            isRecordingActive = false
        }
        unregisterAutoStopCallWatcher()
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
        val stopIntent = Intent(this, CallRecordingService::class.java).apply {
            action = ACTION_STOP_RECORDING
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            2002,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Silent Call Recorder")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(stopPendingIntent)
            .addAction(android.R.drawable.ic_media_pause, "Stop & Save", stopPendingIntent)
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
