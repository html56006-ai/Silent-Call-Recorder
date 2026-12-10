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

    private var workerThread: Thread? = null
    private var currentFile: File? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_RECORDING -> {
                val direction = intent.getStringExtra(EXTRA_CALL_DIRECTION) ?: "CALL"
                startAsForeground("Recording $direction audio...")
                startCaptureSession(direction)
            }
            ACTION_STOP_RECORDING -> {
                stopCaptureSession()
            }
        }
        return START_STICKY
    }

    private fun ensureMicUnmuted() {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (am.isMicrophoneMute) {
                am.isMicrophoneMute = false
            }
        }
    }

    private fun startCaptureSession(direction: String) {
        if (isRecording) return
        ensureMicUnmuted()

        val prefs = getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
        val outDir = File(getExternalFilesDir(null), "Recordings").apply {
            if (!exists()) mkdirs()
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val wavFile = File(outDir, "${direction}_$stamp.wav")
        currentFile = wavFile

        val sampleRate = 16000
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
        if (minBuf <= 0) {
            prefs.edit().putString("last_rec_status", "Audio buffer error on device").apply()
            removeForegroundNotification()
            return
        }

        val sources = listOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.CAMCORDER,
            MediaRecorder.AudioSource.DEFAULT
        )

        var activeRecord: AudioRecord? = null
        var chosenSource = -1

        for (src in sources) {
            runCatching {
                ensureMicUnmuted()
                val ar = AudioRecord(src, sampleRate, channelConfig, audioFormat, minBuf * 2)
                if (ar.state == AudioRecord.STATE_INITIALIZED) {
                    activeRecord = ar
                    chosenSource = src
                    return@runCatching
                } else {
                    ar.release()
                }
            }
        }

        val record = activeRecord
        if (record == null) {
            prefs.edit().putString("last_rec_status", "Mic stream locked during call").apply()
            removeForegroundNotification()
            return
        }

        isRecording = true
        prefs.edit().putString("last_rec_status", "Recording ($direction, src=$chosenSource): ${wavFile.name}").apply()

        workerThread = thread(start = true, name = "ScrVoiceCaptureThread") {
            var fos: FileOutputStream? = null
            var totalBytes = 0L
            var maxPeak = 0

            try {
                fos = FileOutputStream(wavFile)
                fos.write(ByteArray(44))

                record.startRecording()
                val buffer = ByteArray(minBuf)

                while (isRecording) {
                    ensureMicUnmuted()
                    val read = record.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        fos.write(buffer, 0, read)
                        totalBytes += read

                        var i = 0
                        while (i + 1 < read) {
                            val sample = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)).toShort()
                            val absVal = kotlin.math.abs(sample.toInt())
                            if (absVal > maxPeak) {
                                maxPeak = absVal
                            }
                            i += 2
                        }
                    }
                }
            } catch (_: Exception) {
                // Handled in finally
            } finally {
                runCatching {
                    if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        record.stop()
                    }
                }
                runCatching { record.release() }
                runCatching { fos?.flush() }
                runCatching { fos?.close() }

                if (totalBytes >= 8000L && maxPeak > 25 && wavFile.exists()) {
                    writeWavHeader(wavFile, totalBytes, sampleRate, 1, 16)
                    val kb = maxOf(1L, wavFile.length() / 1024L)
                    prefs.edit()
                        .putString("last_rec_status", "Saved voice: ${wavFile.name} ($kb KB, peak=$maxPeak)")
                        .apply()
                } else {
                    runCatching { wavFile.delete() }
                    prefs.edit()
                        .putString("last_rec_status", "Silent/empty call audio discarded (peak=$maxPeak)")
                        .apply()
                }
            }
        }
    }

    private fun stopCaptureSession() {
        isRecording = false
        runCatching {
            workerThread?.join(2000L)
        }
        workerThread = null
        currentFile = null
        ensureMicUnmuted()
        removeForegroundNotification()
    }

    private fun writeWavHeader(
        file: File,
        pcmDataLength: Long,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ) {
        runCatching {
            val byteRate = sampleRate * channels * bitsPerSample / 8
            val riffSize = (pcmDataLength + 36L).toInt()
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
                putInt(pcmDataLength.toInt())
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
        stopCaptureSession()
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
