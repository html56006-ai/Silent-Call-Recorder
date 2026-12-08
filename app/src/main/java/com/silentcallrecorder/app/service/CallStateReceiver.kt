package com.silentcallrecorder.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telephony.TelephonyManager
import com.silentcallrecorder.app.CallRecordingService

class CallStateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return

        val prefs = context.getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        val recordingEnabled = prefs.getBoolean("recording_enabled", true)
        if (!recordingEnabled) return

        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return

        when (state) {
            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                val startIntent = Intent(context, CallRecordingService::class.java).apply {
                    action = CallRecordingService.ACTION_START_RECORDING
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(startIntent)
                } else {
                    context.startService(startIntent)
                }
            }

            TelephonyManager.EXTRA_STATE_IDLE -> {
                val stopIntent = Intent(context, CallRecordingService::class.java).apply {
                    action = CallRecordingService.ACTION_STOP_RECORDING
                }
                runCatching {
                    context.startService(stopIntent)
                }
            }
        }
    }
}
