package com.silentcallrecorder.app.model

data class CallRecording(
    val id: Long,
    val title: String,
    val phoneNumber: String,
    val callType: CallType,
    val sourceType: SourceType,
    val timestampMillis: Long,
    val durationSeconds: Long,
    val filePath: String,
    val isFavorite: Boolean = false
) {
    enum class CallType {
        INCOMING,
        OUTGOING
    }

    enum class SourceType {
        SIM_CALL,
        WHATSAPP_AUDIO,
        WHATSAPP_VIDEO_AUDIO_ONLY
    }
}
