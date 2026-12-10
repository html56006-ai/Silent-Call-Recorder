package com.silentcallrecorder.app

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class CallAudioCaptureHelper(private val context: Context) {

    private var mediaRecorder: MediaRecorder? = null
    private var audioRecord: AudioRecord? = null
    private var outputFile: File? = null
    private var activeSource: Int? = null
    private var isPcmRecording = false
    private var pcmThread: Thread? = null

    fun startRecording(directionTag: String): File? {
        stopRecording()
        unmuteMicrophone()

        val prefs = context.getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        val outDir = File(context.getExternalFilesDir(null), "Recordings").apply {
            if (!exists()) mkdirs()
        }
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

        val candidateSources = listOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.DEFAULT
        )

        // 1) Try MP4 / AAC via MediaRecorder first
        val mp4File = File(outDir, "${directionTag}_$timestamp.m4a")
        for (source in candidateSources) {
            if (tryStartMp4Recorder(mp4File, source)) {
                outputFile = mp4File
                activeSource = source
                isPcmRecording = false
                prefs.edit()
                    .putString("last_rec_status", "Recording MP4 ($directionTag, src=$source): ${mp4File.name}")
                    .apply()
                return mp4File
            }
        }

        // 2) Try PCM / WAV via AudioRecord as alternative capture mode
        val wavFile = File(outDir, "${directionTag}_$timestamp.wav")
        for (source in candidateSources) {
            if (tryStartPcmWavRecorder(wavFile, directionTag, source)) {
                return wavFile
            }
        }

        prefs.edit()
            .putString("last_rec_status", "Both MP4 & PCM capture could not start")
            .apply()
        return null
    }

    private fun tryStartMp4Recorder(outFile: File, source: Int): Boolean {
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
                setAudioSamplingRate(16000)
                setAudioEncodingBitRate(32000)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }

            mediaRecorder = mr
            true
        } catch (_: Exception) {
            runCatching {
                mediaRecorder?.reset()
                mediaRecorder?.release()
            }
            mediaRecorder = null
            runCatching {
                if (outFile.exists() && outFile.length() == 0L) {
                    outFile.delete()
                }
            }
            false
        }
    }

    private fun tryStartPcmWavRecorder(wavFile: File, directionTag: String, source: Int): Boolean {
        val sampleRate = 16000
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, encoding)
        if (minBuf <= 0) return false

        val ar = runCatching {
            unmuteMicrophone()
            AudioRecord(source, sampleRate, channelConfig, encoding, minBuf * 2)
        }.getOrNull() ?: return false

        if (ar.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { ar.release() }
            return false
        }

        audioRecord = ar
        outputFile = wavFile
        activeSource = source
        isPcmRecording = true

        val prefs = context.getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("last_rec_status", "Recording PCM/WAV ($directionTag, src=$source): ${wavFile.name}")
            .apply()

        pcmThread = thread(start = true, name = "ScrPcmCaptureThread") {
            var fos: FileOutputStream? = null
            var totalBytes = 0L
            try {
                fos = FileOutputStream(wavFile)
                fos.write(ByteArray(44))
                ar.startRecording()
                val buf = ByteArray(minBuf)

                while (isPcmRecording) {
                    unmuteMicrophone()
                    val read = ar.read(buf, 0, buf.size)
                    if (read > 0) {
                        fos.write(buf, 0, read)
                        totalBytes += read
                    }
                }
            } catch (_: Exception) {
                // Handled in finally
            } finally {
                runCatching {
                    if (ar.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        ar.stop()
                    }
                }
                runCatching { ar.release() }
                runCatching { fos?.flush() }
                runCatching { fos?.close() }

                if (wavFile.exists()) {
                    writeWavHeader(wavFile, totalBytes, sampleRate, 1, 16)
                    val kb = maxOf(1L, wavFile.length() / 1024L)
                    prefs.edit()
                        .putString("last_rec_status", "Saved WAV: ${wavFile.name} ($kb KB, src=$source)")
                        .apply()
                }
            }
        }
        return true
    }

    fun stopRecording(): File? {
        val prefs = context.getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        val file = outputFile
        val srcUsed = activeSource

        if (isPcmRecording) {
            isPcmRecording = false
            runCatching { pcmThread?.join(2000L) }
            pcmThread = null
            audioRecord = null
            outputFile = null
            activeSource = null
            unmuteMicrophone()
            return file
        }

        try {
            mediaRecorder?.apply {
                stop()
                release()
            }
        } catch (_: Exception) {
            runCatching { mediaRecorder?.release() }
        } finally {
            mediaRecorder = null
            outputFile = null
            activeSource = null
            unmuteMicrophone()
        }

        if (file != null && file.exists()) {
            val kb = maxOf(1L, file.length() / 1024L)
            prefs.edit()
                .putString("last_rec_status", "Saved MP4: ${file.name} ($kb KB, src=$srcUsed)")
                .apply()
            return file
        }
        return null
    }

    private fun writeWavHeader(
        file: File,
        pcmDataBytes: Long,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ) {
        runCatching {
            val byteRate = sampleRate * channels * bitsPerSample / 8
            val riffSize = (pcmDataBytes + 36L).toInt()
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(riffSize)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16)
                putShort(1.toShort())
                putShort(channels.toShort())
                putInt(sampleRate)
                putInt(byteRate)
                putShort((channels * bitsPerSample / 8).toShort())
                putShort(bitsPerSample.toShort())
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(pcmDataBytes.toInt())
            }.array()

            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(0L)
                raf.write(header)
            }
        }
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
