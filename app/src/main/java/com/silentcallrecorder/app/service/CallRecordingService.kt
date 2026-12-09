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
import android.os.IBinder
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

    @Volatile
    private var isRecording = false
    private var recordingThread: Thread? = null
    private var currentWavFile: File? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_RECORDING -> {
                val directionTag = intent.getStringExtra(EXTRA_CALL_DIRECTION) ?: "CALL"
                startAsForeground("Auto-recording $directionTag...")
                startPcmRecording(directionTag)
            }
            ACTION_STOP_RECORDING -> {
                stopPcmRecording()
            }
        }
        return START_STICKY
    }

    private fun unmuteMicIfNeeded() {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (am.isMicrophoneMute) {
                am.isMicrophoneMute = false
            }
        }
    }

    private fun startPcmRecording(directionTag: String) {
        if (isRecording) return
        unmuteMicIfNeeded()

        val prefs = getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        val outDir = File(getExternalFilesDir(null), "Recordings").apply {
            if (!exists()) mkdirs()
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val wavFile = File(outDir, "${directionTag}_$stamp.wav")
        currentWavFile = wavFile

        val sampleRate = 16000
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
        if (minBuf <= 0) {
            prefs.edit().putString("last_rec_status", "AudioRecord buffer unavailable").apply()
            removeForegroundNotification()
            return
        }

        val sources = listOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.CAMCORDER,
            MediaRecorder.AudioSource.DEFAULT
        )

        var recorder: AudioRecord? = null
        for (src in sources) {
            runCatching {
                unmuteMicIfNeeded()
                val ar = AudioRecord(
                    src,
                    sampleRate,
                    channelConfig,
                    audioFormat,
                    minBuf * 2
                )
                if (ar.state == AudioRecord.STATE_INITIALIZED) {
                    recorder = ar
                    return@runCatching
                } else {
                    ar.release()
                }
            }
        }

        val activeRecord = recorder
        if (activeRecord == null) {
            prefs.edit().putString("last_rec_status", "Mic stream busy during call").apply()
            removeForegroundNotification()
            return
        }

        isRecording = true
        prefs.edit().putString("last_rec_status", "Auto-recording: ${wavFile.name}").apply()

        recordingThread = thread(start = true, name = "CallPcmRecorder") {
            var fos: FileOutputStream? = null
            var totalAudioBytes = 0L
            try {
                fos = FileOutputStream(wavFile)
                // Reserve 44 bytes for WAV header
                fos.write(ByteArray(44))

                activeRecord.startRecording()
                val buffer = ByteArray(minBuf)

                while (isRecording) {
                    unmuteMicIfNeeded()
                    val readBytes = activeRecord.read(buffer, 0, buffer.size)
                    if (readBytes > 0) {
                        fos.write(buffer, 0, readBytes)
                        totalAudioBytes += readBytes
                    }
                }
            } catch (_: Exception) {
                // Handled on cleanup
            } finally {
                runCatching {
                    if (activeRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        activeRecord.stop()
                    }
                }
                runCatching { activeRecord.release() }
                runCatching { fos?.flush() }
                runCatching { fos?.close() }

                if (totalAudioBytes > 440L && wavFile.exists()) {
                    writeWavHeader(wavFile, totalAudioBytes, sampleRate, 1, 16)
                    prefs.edit()
                        .putString("last_rec_status", "Saved: ${wavFile.name} (${wavFile.length() / 1024} KB)")
                        .apply()
                } else {
                    runCatching { wavFile.delete() }
                    prefs.edit().putString("last_rec_status", "No voice frames captured").apply()
                }
            }
        }
    }

    private fun stopPcmRecording() {
        isRecording = false
        runCatching {
            recordingThread?.join(1500L)
        }
        recordingThread = null
        currentWavFile = null
        unmuteMicIfNeeded()
        removeForegroundNotification()
    }

    private fun writeWavHeader(
        file: File,
        audioDataLength: Long,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ) {
        runCatching {
            val byteRate = sampleRate * channels * bitsPerSample / 8
            val totalDataLen = audioDataLength + 36L
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(totalDataLen.toInt())
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16)
                putShort(1.toShort()) // PCM
                putShort(channels.toShort())
                putInt(sampleRate)
                putInt(byteRate)
                putShort((channels * bitsPerSample / 8).toShort())
                putShort(bitsPerSample.toShort())
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(audioDataLength.toInt())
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
        stopPcmRecording()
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
