package com.silentcallrecorder.app

import android.content.Context
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CallAudioCaptureHelper(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var activeSource: Int? = null

    fun startRecording(directionTag: String): File? {
        stopRecording()
        unmuteMicrophone()

        val prefs = context.getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        val outDir = File(context.getExternalFilesDir(null), "Recordings").apply {
            if (!exists()) mkdirs()
        }
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val targetFile = File(outDir, "${directionTag}_$timestamp.m4a")

        val candidateSources = listOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.DEFAULT
        )

        for (source in candidateSources) {
            if (tryStartWithSource(targetFile, source)) {
                outputFile = targetFile
                activeSource = source
                prefs.edit()
                    .putString("last_rec_status", "Recording ($directionTag, src=$source): ${targetFile.name}")
                    .apply()
                return targetFile
            }
        }

        prefs.edit()
            .putString("last_rec_status", "Audio capture could not start for $directionTag")
            .apply()
        return null
    }

    private fun tryStartWithSource(outFile: File, source: Int): Boolean {
        return try {
            unmuteMicrophone()
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }

            mr.apply {
                setAudioSource(source)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioChannels(1)
                setAudioSamplingRate(44100)
                setAudioEncodingBitRate(128000)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
                runCatching { maxAmplitude }
            }

            recorder = mr
            true
        } catch (_: Exception) {
            runCatching {
                recorder?.reset()
                recorder?.release()
            }
            recorder = null
            runCatching {
                if (outFile.exists() && outFile.length() == 0L) {
                    outFile.delete()
                }
            }
            false
        }
    }

    fun stopRecording(): File? {
        val prefs = context.getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        val file = outputFile
        val srcUsed = activeSource

        try {
            recorder?.apply {
                runCatching { maxAmplitude }
                stop()
                release()
            }
        } catch (_: Exception) {
            runCatching { recorder?.release() }
        } finally {
            recorder = null
            outputFile = null
            activeSource = null
            unmuteMicrophone()
        }

        if (file != null && file.exists()) {
            val kb = maxOf(1L, file.length() / 1024L)
            prefs.edit()
                .putString("last_rec_status", "Saved: ${file.name} ($kb KB, src=$srcUsed)")
                .apply()
            return file
        }
        return null
    }

    private fun unmuteMicrophone() {
        runCatching {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (audioManager.isMicrophoneMute) {
                audioManager.isMicrophoneMute = false
            }
        }
    }
}
