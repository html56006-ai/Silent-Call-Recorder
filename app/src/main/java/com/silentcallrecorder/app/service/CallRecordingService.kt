package com.silentcallrecorder.app.service

import android.app.Service
import android.content.Intent
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import com.silentcallrecorder.app.data.RecorderSettings
import com.silentcallrecorder.app.model.CallRecording
import java.io.File

class CallRecordingService : Service() {

    private var mediaRecorder: MediaRecorder? = null
    private var currentOutputFile: File? = null
    private var isRecording = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val settings = RecorderSettings(this)
        if (!settings.isRecorderEnabled) {
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_START_RECORDING -> {
                val sourceName = intent.getStringExtra(EXTRA_SOURCE_TYPE) ?: CallRecording.SourceType.SIM_CALL.name
                val sourceType = try {
                    CallRecording.SourceType.valueOf(sourceName)
                } catch (_: IllegalArgumentException) {
                    CallRecording.SourceType.SIM_CALL
                }

                if (shouldRecordSource(settings, sourceType) && !isRecording) {
                    startAudioRecording(sourceType)
                }
            }
            ACTION_STOP_RECORDING -> {
                stopAudioRecording()
                stopSelf()
            }
        }

        return START_NOT_STICKY
    }

    private fun shouldRecordSource(settings: RecorderSettings, source: CallRecording.SourceType): Boolean {
        return when (source) {
            CallRecording.SourceType.SIM_CALL -> settings.recordSimCalls
            CallRecording.SourceType.WHATSAPP_AUDIO -> settings.recordWhatsAppAudio
            CallRecording.SourceType.WHATSAPP_VIDEO_AUDIO_ONLY -> settings.recordWhatsAppVideoAudioOnly
        }
    }

    private fun startAudioRecording(source: CallRecording.SourceType) {
        try {
            val vaultDir = File(filesDir, "vault_audio").apply {
                if (!exists()) mkdirs()
            }
            val fileName = "${source.name}_${System.currentTimeMillis()}.m4a"
            val outputFile = File(vaultDir, fileName)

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
                setOutputFile(outputFile.absolutePath)
                prepare()
                start()
            }

            mediaRecorder = recorder
            currentOutputFile = outputFile
            isRecording = true
        } catch (_: Exception) {
            cleanupRecorder()
        }
    }

    private fun stopAudioRecording() {
        try {
            mediaRecorder?.apply {
                stop()
                release()
            }
        } catch (_: Exception) {
            currentOutputFile?.let { file ->
                if (file.exists()) file.delete()
            }
        } finally {
            mediaRecorder = null
            currentOutputFile = null
            isRecording = false
        }
    }

    private fun cleanupRecorder() {
        try {
            mediaRecorder?.release()
        } catch (_: Exception) {
        }
        currentOutputFile?.let { file ->
            if (file.exists()) file.delete()
        }
        mediaRecorder = null
        currentOutputFile = null
        isRecording = false
    }

    override fun onDestroy() {
        stopAudioRecording()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_RECORDING = "com.silentcallrecorder.app.action.START_RECORDING"
        const val ACTION_STOP_RECORDING = "com.silentcallrecorder.app.action.STOP_RECORDING"
        const val EXTRA_SOURCE_TYPE = "extra_source_type"
    }
}
