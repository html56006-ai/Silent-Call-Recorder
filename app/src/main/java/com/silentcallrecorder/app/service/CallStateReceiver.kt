package com.silentcallrecorder.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.silentcallrecorder.app.CallRecordingService

class CallStateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val prefs = context.getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean("recording_enabled", false)
        if (!enabled) return

        when (intent.action) {
            Intent.ACTION_NEW_OUTGOING_CALL -> {
                prefs.edit().putString("last_call_dir", "OUT").apply()
                startServiceForCall(context, "OUT")
            }
            TelephonyManager.ACTION_PHONE_STATE_CHANGED -> {
                val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
                when (state) {
                    TelephonyManager.EXTRA_STATE_RINGING -> {
                        prefs.edit().putString("last_call_dir", "IN").apply()
                    }
                    TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                        val dir = prefs.getString("last_call_dir", "CALL") ?: "CALL"
                        startServiceForCall(context, dir)
                    }
                    TelephonyManager.EXTRA_STATE_IDLE -> {
                        prefs.edit().putString("last_call_dir", "CALL").apply()
                        stopServiceForCall(context)
                    }
                }
            }
        }
    }

    private fun startServiceForCall(context: Context, direction: String) {
        runCatching {
            val svcIntent = Intent(context, CallRecordingService::class.java).apply {
                action = CallRecordingService.ACTION_START_RECORDING
                putExtra(CallRecordingService.EXTRA_CALL_DIRECTION, direction)
            }
            ContextCompat.startForegroundService(context, svcIntent)
        }
    }

    private fun stopServiceForCall(context: Context) {
        runCatching {
            val svcIntent = Intent(context, CallRecordingService::class.java).apply {
                action = CallRecordingService.ACTION_STOP_RECORDING
            }
            context.startService(svcIntent)
        }
    }
}
