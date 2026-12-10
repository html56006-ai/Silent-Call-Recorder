package com.silentcallrecorder.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class CallRecordingService : Service() {

    private var mediaRecorder: MediaRecorder? = null
    private var currentOutputFile: File? = null

    @Volatile
    private var isRecording = false

    @Volatile
    private var isPcmMode = false

    private var pcmThread: Thread? = null
    private var peakAmplitudeSeen = 0
    private val handler = Handler(Looper.getMainLooper())

    private val amplitudeMonitor = object : Runnable {
        override fun run() {
            if (!isRecording || isPcmMode) return
            runCatching {
                val amp = mediaRecorder?.maxAmplitude ?: 0
                if (amp > peakAmplitudeSeen) {
                    peakAmplitudeSeen = amp
                }
            }
            handler.postDelayed(this, 250L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_RECORDING -> {
                val direction = intent.getStringExtra(EXTRA_CALL_DIRECTION) ?: "CALL"
                startAsForeground("Recording $direction...")
                handler.removeCallbacks(amplitudeMonitor)
                handler.postDelayed({
                    beginRecording(direction)
                }, 250L)
            }
            ACTION_STOP_RECORDING -> {
                handler.removeCallbacks(amplitudeMonitor)
                finishRecording()
            }
        }
        return START_STICKY
    }

    private fun prepareMicForRecording() {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (am.isMicrophoneMute) {
                am.isMicrophoneMute = false
            }
        }
    }

    private fun beginRecording(direction: String) {
        if (isRecording) return
        prepareMicForRecording()
        peakAmplitudeSeen = 0

        val prefs = getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        val recDir = File(getExternalFilesDir(null), "Recordings").apply {
            if (!exists()) mkdirs()
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

        // 1) Primary: MediaRecorder (MPEG_4 + AAC) with MIC
        val m4aFile = File(recDir, "${direction}_$stamp.m4a")
        if (tryStartMediaRecorder(m4aFile, MediaRecorder.AudioSource.MIC)) {
            currentOutputFile = m4aFile
            isRecording = true
            isPcmMode = false
            prefs.edit().putString("last_rec_status", "Recording ($direction): ${m4aFile.name}").apply()
            handler.post(amplitudeMonitor)
            return
        }

        // 2) Secondary MediaRecorder with CAMCORDER / DEFAULT
        for (src in listOf(MediaRecorder.AudioSource.CAMCORDER, MediaRecorder.AudioSource.DEFAULT)) {
            if (tryStartMediaRecorder(m4aFile, src)) {
                currentOutputFile = m4aFile
                isRecording = true
                isPcmMode = false
                prefs.edit().putString("last_rec_status", "Recording ($direction): ${m4aFile.name}").apply()
                handler.post(amplitudeMonitor)
                return
            }
        }

        // 3) Fallback: AudioRecord PCM -> WAV
        val wavFile = File(recDir, "${direction}_$stamp.wav")
        if (tryStartPcmWavRecorder(wavFile, direction, prefs)) {
            return
        }

        isRecording = false
        isPcmMode = false
        currentOutputFile = null
        prefs.edit().putString("last_rec_status", "Failed to start audio stream").apply()
        removeForegroundNotification()
    }

    private fun tryStartMediaRecorder(outFile: File, audioSource: Int): Boolean {
        return try {
            prepareMicForRecording()
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder.apply {
                setAudioSource(audioSource)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(128000)
                setAudioSamplingRate(44100)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
                // Read once so maxAmplitude counter initializes cleanly
                runCatching { maxAmplitude }
            }
            mediaRecorder = recorder
            true
        } catch (_: Exception) {
            runCatching {
                mediaRecorder?.release()
            }
            mediaRecorder = null
            runCatching { outFile.delete() }
            false
        }
    }

    private fun tryStartPcmWavRecorder(
        wavFile: File,
        direction: String,
        prefs: android.content.SharedPreferences
    ): Boolean {
        val sampleRate = 44100
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, encoding)
        if (minBuf <= 0) return false

        var initializedRecord: AudioRecord? = null
        for (src in listOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.CAMCORDER,
            MediaRecorder.AudioSource.DEFAULT
        )) {
            runCatching {
                prepareMicForRecording()
                val ar = AudioRecord(src, sampleRate, channelConfig, encoding, minBuf * 2)
                if (ar.state == AudioRecord.STATE_INITIALIZED) {
                    initializedRecord = ar
                    return@runCatching
                } else {
                    ar.release()
                }
            }
        }

        val ar = initializedRecord ?: return false
        currentOutputFile = wavFile
        isRecording = true
        isPcmMode = true
        prefs.edit().putString("last_rec_status", "Recording PCM ($direction): ${wavFile.name}").apply()

        pcmThread = thread(start = true, name = "ScrPcmWorker") {
            var fos: FileOutputStream? = null
            var writtenBytes = 0L
            try {
                fos = FileOutputStream(wavFile)
                fos.write(ByteArray(44))
                ar.startRecording()
                val buf = ByteArray(minBuf)
                while (isRecording) {
                    prepareMicForRecording()
                    val count = ar.read(buf, 0, buf.size)
                    if (count > 0) {
                        fos.write(buf, 0, count)
                        writtenBytes += count
                    }
                }
            } catch (_: Exception) {
                // Cleanup handled below
            } finally {
                runCatching {
                    if (ar.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        ar.stop()
                    }
                }
                runCatching { ar.release() }
                runCatching { fos?.flush() }
                runCatching { fos?.close() }

                if (writtenBytes >= 8820L && wavFile.exists()) {
                    writeWavHeader(wavFile, writtenBytes, sampleRate, 1, 16)
                    prefs.edit()
                        .putString("last_rec_status", "Saved: ${wavFile.name} (${wavFile.length() / 1024} KB)")
                        .apply()
                } else {
                    runCatching { wavFile.delete() }
                    prefs.edit().putString("last_rec_status", "Empty audio stream discarded").apply()
                }
            }
        }
        return true
    }

    private fun finishRecording() {
        val prefs = getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        val wasPcm = isPcmMode
        isRecording = false
        isPcmMode = false

        if (wasPcm) {
            runCatching { pcmThread?.join(2000L) }
            pcmThread = null
            currentOutputFile = null
            prepareMicForRecording()
            removeForegroundNotification()
            return
        }

        val targetFile = currentOutputFile
        try {
            mediaRecorder?.apply {
                runCatching {
                    val lastAmp = maxAmplitude
                    if (lastAmp > peakAmplitudeSeen) peakAmplitudeSeen = lastAmp
                }
                stop()
                release()
            }
            if (targetFile != null && targetFile.exists() && targetFile.length() >= 1024L) {
                val kb = maxOf(1L, targetFile.length() / 1024L)
                prefs.edit()
                    .putString("last_rec_status", "Saved: ${targetFile.name} ($kb KB, peak=$peakAmplitudeSeen)")
                    .apply()
            } else {
                targetFile?.let { runCatching { it.delete() } }
            }
        } catch (_: Exception) {
            targetFile?.let { runCatching { it.delete() } }
        } finally {
            mediaRecorder = null
            currentOutputFile = null
            peakAmplitudeSeen = 0
            prepareMicForRecording()
            removeForegroundNotification()
        }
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
            val riffChunkSize = (pcmDataBytes + 36L).toInt()
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(riffChunkSize)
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

    private fun removeForegroundNotification() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(amplitudeMonitor)
        finishRecording()
        super.onDestroy()
    }

    private fun startAsForeground(msg: String) {
        val notification = buildNotification(msg)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(msg: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Silent Call Recorder")
            .setContentText(msg)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setOngoing(false)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Call Recorder",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                enableVibration(false)
                setSound(null, null)
                setShowBadge(false)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "scr_call_channel"
        const val NOTIFICATION_ID = 1001
        const val EXTRA_CALL_DIRECTION = "extra_call_direction"
        const val ACTION_START_RECORDING = "com.silentcallrecorder.app.START_RECORDING"
        const val ACTION_STOP_RECORDING = "com.silentcallrecorder.app.STOP_RECORDING"
    }
}
