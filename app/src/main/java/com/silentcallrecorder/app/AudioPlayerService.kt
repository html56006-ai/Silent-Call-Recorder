package com.silentcallrecorder.app

import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.IBinder
import java.io.File

class AudioPlayerService : Service() {

    private var mediaPlayer: MediaPlayer? = null
    private var queuePaths: ArrayList<String> = arrayListOf()
    private var currentIndex: Int = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_QUEUE -> {
                val paths = intent.getStringArrayListExtra(EXTRA_PATHS) ?: arrayListOf()
                val startIdx = intent.getIntExtra(EXTRA_START_INDEX, 0)
                queuePaths = paths
                playAt(startIdx)
            }
            ACTION_STOP -> {
                stopPlayback()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun playAt(index: Int) {
        if (index !in queuePaths.indices) {
            stopPlayback()
            stopSelf()
            return
        }
        val path = queuePaths[index]
        val file = File(path)
        if (!file.exists() || file.length() <= 0L) {
            playAt(index + 1)
            return
        }

        releasePlayerOnly()

        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(path)
                setOnPreparedListener { mp ->
                    currentIndex = index
                    getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
                        .edit()
                        .putString("playing_file", file.name)
                        .apply()
                    mp.start()
                }
                setOnCompletionListener {
                    playAt(index + 1)
                }
                setOnErrorListener { _, _, _ ->
                    playAt(index + 1)
                    true
                }
                prepareAsync()
            }
            mediaPlayer = player
        } catch (_: Exception) {
            playAt(index + 1)
        }
    }

    private fun releasePlayerOnly() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
    }

    private fun stopPlayback() {
        releasePlayerOnly()
        currentIndex = -1
        getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
            .edit()
            .remove("playing_file")
            .apply()
    }

    override fun onDestroy() {
        stopPlayback()
        super.onDestroy()
    }

    companion object {
        const val ACTION_PLAY_QUEUE = "com.silentcallrecorder.app.PLAY_QUEUE"
        const val ACTION_STOP = "com.silentcallrecorder.app.STOP_PLAYER"
        const val EXTRA_PATHS = "extra_paths"
        const val EXTRA_START_INDEX = "extra_start_index"
    }
}
