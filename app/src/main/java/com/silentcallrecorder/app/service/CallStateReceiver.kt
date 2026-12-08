package com.silentcallrecorder.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import com.silentcallrecorder.app.data.RecorderSettings
import com.silentcallrecorder.app.model.CallRecording

class CallStateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val settings = RecorderSettings(context)
        if (!settings.isRecorderEnabled) return

        val action = intent.action ?: return
        if (action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return

        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        when (state) {
            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                if (settings.recordSimCalls) {
                    val startIntent = Intent(context, CallRecordingService::class.java).apply {
                        this.action = CallRecordingService.ACTION_START_RECORDING
                        putExtra(CallRecordingService.EXTRA_SOURCE_TYPE, CallRecording.SourceType.SIM_CALL.name)
                    }
                    context.startService(startIntent)
                }
            }
            TelephonyManager.EXTRA_STATE_IDLE -> {
                val stopIntent = Intent(context, CallRecordingService::class.java).apply {
                    this.action = CallRecordingService.ACTION_STOP_RECORDING
                }
                context.startService(stopIntent)
            }
        }
    }
}
