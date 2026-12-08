package com.silentcallrecorder.app.data

import android.content.Context
import android.content.SharedPreferences

class RecorderSettings(context: Context) {

    enum class FilterMode {
        RECORD_ALL,
        RECORD_UNKNOWN,
        WHITELIST_SELECTED,
        BLACKLIST_IGNORE
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences("silent_recorder_settings", Context.MODE_PRIVATE)

    var isRecorderEnabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    var recordOutgoingCalls: Boolean
        get() = prefs.getBoolean(KEY_OUTGOING, true)
        set(value) = prefs.edit().putBoolean(KEY_OUTGOING, value).apply()

    var recordIncomingCalls: Boolean
        get() = prefs.getBoolean(KEY_INCOMING, true)
        set(value) = prefs.edit().putBoolean(KEY_INCOMING, value).apply()

    var recordSimCalls: Boolean
        get() = prefs.getBoolean(KEY_SIM_CALLS, true)
        set(value) = prefs.edit().putBoolean(KEY_SIM_CALLS, value).apply()

    var recordWhatsAppAudio: Boolean
        get() = prefs.getBoolean(KEY_WA_AUDIO, true)
        set(value) = prefs.edit().putBoolean(KEY_WA_AUDIO, value).apply()

    var recordWhatsAppVideoAudioOnly: Boolean
        get() = prefs.getBoolean(KEY_WA_VIDEO_AUDIO_ONLY, true)
        set(value) = prefs.edit().putBoolean(KEY_WA_VIDEO_AUDIO_ONLY, value).apply()

    fun getFilterMode(): FilterMode {
        val raw = prefs.getString(KEY_FILTER_MODE, FilterMode.RECORD_ALL.name) ?: FilterMode.RECORD_ALL.name
        return try {
            FilterMode.valueOf(raw)
        } catch (_: IllegalArgumentException) {
            FilterMode.RECORD_ALL
        }
    }

    fun setFilterMode(mode: FilterMode) {
        prefs.edit().putString(KEY_FILTER_MODE, mode.name).apply()
    }

    fun getSelectedNumbers(): Set<String> {
        return prefs.getStringSet(KEY_SELECTED_NUMBERS, emptySet())?.toSet() ?: emptySet()
    }

    fun setSelectedNumbers(numbers: Set<String>) {
        prefs.edit().putStringSet(KEY_SELECTED_NUMBERS, numbers.toSet()).apply()
    }

    companion object {
        private const val KEY_ENABLED = "recorder_enabled"
        private const val KEY_OUTGOING = "record_outgoing"
        private const val KEY_INCOMING = "record_incoming"
        private const val KEY_SIM_CALLS = "record_sim_calls"
        private const val KEY_WA_AUDIO = "record_wa_audio"
        private const val KEY_WA_VIDEO_AUDIO_ONLY = "record_wa_video_audio_only"
        private const val KEY_FILTER_MODE = "filter_mode"
        private const val KEY_SELECTED_NUMBERS = "selected_numbers"
    }
}
