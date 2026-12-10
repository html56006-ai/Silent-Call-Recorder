package com.silentcallrecorder.app.ui

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.silentcallrecorder.app.CallRecordingService

class CallMonitorAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("accessibility_connected", true)
            .apply()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val prefs = getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        val recordingEnabled = prefs.getBoolean("recording_enabled", false)
        if (!recordingEnabled) return

        val pkgName = event.packageName?.toString().orEmpty()
        if (pkgName.isEmpty()) return

        val isCallUi = pkgName.contains("dialer", ignoreCase = true) ||
            pkgName.contains("incallui", ignoreCase = true) ||
            pkgName.contains("telecom", ignoreCase = true) ||
            pkgName.contains("whatsapp", ignoreCase = true)

        if (!isCallUi) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                val classText = event.className?.toString().orEmpty()
                val isActiveCallScreen = classText.contains("call", ignoreCase = true) ||
                    pkgName.contains("incallui", ignoreCase = true) ||
                    pkgName.contains("whatsapp", ignoreCase = true)

                if (isActiveCallScreen && !prefs.getBoolean("acc_call_session_active", false)) {
                    prefs.edit().putBoolean("acc_call_session_active", true).apply()
                    val dir = prefs.getString("last_call_dir", "CALL") ?: "CALL"
                    val startIntent = Intent(this, CallRecordingService::class.java).apply {
                        action = CallRecordingService.ACTION_START_RECORDING
                        putExtra(CallRecordingService.EXTRA_CALL_DIRECTION, dir)
                    }
                    runCatching {
                        ContextCompat.startForegroundService(this, startIntent)
                    }
                }
            }
        }
    }

    override fun onInterrupt() {
        // Required override
    }

    override fun onDestroy() {
        getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("accessibility_connected", false)
            .putBoolean("acc_call_session_active", false)
            .apply()
        super.onDestroy()
    }
}
