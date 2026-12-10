package com.silentcallrecorder.app

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CallAudioCaptureHelper(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null
    private var isStarted = false

    fun startRecording(direction: String): File? {
        if (isStarted) {
            return currentFile
        }

        val dir = File(context.getExternalFilesDir(null), "Recordings").apply {
            if (!exists()) mkdirs()
        }

        val cleanDir = direction.uppercase(Locale.US).replace(Regex("[^A-Z0-9_]"), "_")
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val targetFile = File(dir, "${cleanDir}_$stamp.m4a")

        val rec = createMediaRecorder()
        val preparedOk = runCatching {
            rec.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(128000)
                setAudioSamplingRate(44100)
                setOutputFile(targetFile.absolutePath)
                prepare()
                start()
            }
        }.isSuccess

        return if (preparedOk) {
            recorder = rec
            currentFile = targetFile
            isStarted = true
            targetFile
        } else {
            runCatching {
                rec.reset()
                rec.release()
            }
            if (targetFile.exists()) {
                runCatching { targetFile.delete() }
            }
            currentFile = null
            isStarted = false
            null
        }
    }

    fun stopRecording(): File? {
        val file = currentFile
        val rec = recorder
        recorder = null
        currentFile = null
        val wasStarted = isStarted
        isStarted = false

        if (rec != null) {
            if (wasStarted) {
                runCatching { rec.stop() }
            }
            runCatching {
                rec.reset()
                rec.release()
            }
        }

        if (file == null || !file.exists() || file.length() < 2048L || !isFilePlayable(file)) {
            if (file != null && file.exists()) {
                runCatching { file.delete() }
            }
            return null
        }

        return file
    }

    private fun isFilePlayable(file: File): Boolean {
        val mp = MediaPlayer()
        return try {
            mp.setDataSource(file.absolutePath)
            mp.prepare()
            mp.duration > 0
        } catch (_: Exception) {
            false
        } finally {
            runCatching {
                mp.reset()
                mp.release()
            }
        }
    }

    private fun createMediaRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
    }
}
