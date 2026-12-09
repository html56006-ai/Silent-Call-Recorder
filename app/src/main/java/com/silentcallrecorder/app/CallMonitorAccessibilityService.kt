package com.silentcallrecorder.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telephony.TelephonyManager
import android.view.accessibility.AccessibilityEvent

class CallMonitorAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val prefs = getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("recording_enabled", false)) return

        val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        when (tm?.callState) {
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                val i = Intent(this, CallRecordingService::class.java).apply {
                    action = CallRecordingService.ACTION_START_RECORDING
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(i)
                } else {
                    startService(i)
                }
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                val i = Intent(this, CallRecordingService::class.java).apply {
                    action = CallRecordingService.ACTION_STOP_RECORDING
                }
                runCatching { startService(i) }
            }
        }
    }

    override fun onInterrupt() {}
}
