package com.silentcallrecorder.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File

class MainActivity : AppCompatActivity() {

    private val prefs by lazy {
        getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
    }

    private lateinit var rootContainer: LinearLayout
    private var recordingEnabled = true
    private var mediaPlayer: MediaPlayer? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val audioOk = grants[Manifest.permission.RECORD_AUDIO] == true
        val phoneOk = grants[Manifest.permission.READ_PHONE_STATE] == true
        if (audioOk && phoneOk) {
            recordingEnabled = true
            prefs.edit().putBoolean("recording_enabled", true).apply()
            startRecordingServiceSafe()
            Toast.makeText(this, "Permissions granted. Recorder ready.", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Allow Mic & Phone permissions to record calls.", Toast.LENGTH_SHORT).show()
        }
        renderCurrentScreen()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        recordingEnabled = prefs.getBoolean("recording_enabled", true)

        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.sky_bg))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        setContentView(rootContainer)

        val savedPattern = prefs.getString("lock_pattern", null)
        if (!savedPattern.isNullOrEmpty()) {
            showUnlockScreen(savedPattern)
        } else {
            showMainAppScreen()
        }
    }

    override fun onResume() {
        super.onResume()
        val savedPattern = prefs.getString("lock_pattern", null)
        if (savedPattern.isNullOrEmpty()) {
            showMainAppScreen()
        }
    }

    override fun onDestroy() {
        releasePlayer()
        super.onDestroy()
    }

    private fun releasePlayer() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
    }

    private fun renderCurrentScreen() {
        val savedPattern = prefs.getString("lock_pattern", null)
        if (!savedPattern.isNullOrEmpty() && prefs.getBoolean("session_locked", false)) {
            showUnlockScreen(savedPattern)
        } else {
            showMainAppScreen()
        }
    }

    private fun showUnlockScreen(savedPattern: String) {
        prefs.edit().putBoolean("session_locked", true).apply()
        rootContainer.removeAllViews()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(36), dp(24), dp(24))
        }

        val title = TextView(this).apply {
            text = "Unlock Pattern Required"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(getColor(R.color.text_dark))
        }

        val subtitle = TextView(this).apply {
            text = "Draw your saved pattern (4+ dots) to open the app"
            textSize = 14f
            setTextColor(getColor(R.color.text_muted))
            setPadding(0, dp(8), 0, dp(20))
        }

        val statusText = TextView(this).apply {
            text = ""
            textSize = 13f
            setTextColor(getColor(R.color.accent_yellow))
            setPadding(0, dp(10), 0, dp(10))
        }

        val patternView = SkyPatternView(this) { pattern ->
            if (pattern == savedPattern) {
                prefs.edit().putBoolean("session_locked", false).apply()
                showMainAppScreen()
            } else {
                statusText.text = "Wrong pattern. Try again."
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(270), dp(270))
        }

        val clearLockBtn = Button(this).apply {
            text = "Remove Lock (Optional)"
            setTextColor(getColor(R.color.text_dark))
            background = pillDrawable(getColor(R.color.accent_yellow_soft), getColor(R.color.accent_yellow))
            setPadding(dp(20), dp(10), dp(20), dp(10))
            setOnClickListener {
                prefs.edit().remove("lock_pattern").putBoolean("session_locked", false).apply()
                Toast.makeText(this@MainActivity, "Lock removed. App lock is optional.", Toast.LENGTH_SHORT).show()
                showMainAppScreen()
            }
        }

        box.addView(title)
        box.addView(subtitle)
        box.addView(patternView)
        box.addView(statusText)
        box.addView(clearLockBtn)
        rootContainer.addView(box)
    }

    private fun showMainAppScreen() {
        prefs.edit().putBoolean("session_locked", false).apply()
        rootContainer.removeAllViews()

        val scroll = ScrollView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(28))
        }

        // 1. Header Card
        val headerCard = cardLayout()
        val appTitle = TextView(this).apply {
            text = "Silent Call Recorder"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(getColor(R.color.text_dark))
        }
        val statusBadge = TextView(this).apply {
            text = if (recordingEnabled) "STATUS: ACTIVE READY" else "STATUS: PAUSED"
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(getColor(R.color.text_dark))
            background = pillDrawable(getColor(R.color.accent_yellow), getColor(R.color.accent_yellow))
            setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        headerCard.addView(appTitle)
        headerCard.addView(statusBadge)
        content.addView(headerCard)

        // 2. Recording Controls Card
        val controlsCard = cardLayout().apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(14)
        }
        val ctrlHeading = sectionTitle("Recording Controls")
        val toggleBtn = Button(this).apply {
            text = if (recordingEnabled) "Pause Call Recording" else "Enable & Grant Permissions"
            setTextColor(getColor(R.color.white))
            background = pillDrawable(getColor(R.color.sky_primary_dark), getColor(R.color.sky_primary_dark))
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnClickListener {
                if (recordingEnabled) {
                    recordingEnabled = false
                    prefs.edit().putBoolean("recording_enabled", false).apply()
                    stopRecordingServiceSafe()
                    showMainAppScreen()
                } else {
                    requestNeededPermissions()
                }
            }
        }

        val testTriggerBtn = Button(this).apply {
            text = "Start / Stop Test Clip"
            setTextColor(getColor(R.color.text_dark))
            background = pillDrawable(getColor(R.color.accent_yellow_soft), getColor(R.color.accent_yellow))
            setPadding(dp(16), dp(10), dp(16), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnClickListener {
                val hasMic = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasMic) {
                    requestNeededPermissions()
                    return@setOnClickListener
                }
                val isTestRunning = prefs.getBoolean("test_clip_running", false)
                if (!isTestRunning) {
                    prefs.edit().putBoolean("test_clip_running", true).apply()
                    sendServiceAction(CallRecordingService.ACTION_START_RECORDING)
                    Toast.makeText(this@MainActivity, "Test recording started. Tap again to save.", Toast.LENGTH_SHORT).show()
                } else {
                    prefs.edit().putBoolean("test_clip_running", false).apply()
                    sendServiceAction(CallRecordingService.ACTION_STOP_RECORDING)
                    Toast.makeText(this@MainActivity, "Test recording saved.", Toast.LENGTH_SHORT).show()
                    showMainAppScreen()
                }
            }
        }

        controlsCard.addView(ctrlHeading)
        controlsCard.addView(toggleBtn)
        controlsCard.addView(testTriggerBtn)
        content.addView(controlsCard)

        // 3. Saved Recordings List Card
        val listCard = cardLayout().apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(14)
        }
        val listHeading = sectionTitle("Saved Recordings")
        listCard.addView(listHeading)

        val recordingsDir = File(getExternalFilesDir(null), "Recordings")
        val files = recordingsDir.listFiles()
            ?.filter { it.isFile && it.length() > 0L }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

        if (files.isEmpty()) {
            val emptyMsg = TextView(this).apply {
                text = "No recordings saved yet. Try a test call or test clip."
                textSize = 14f
                setTextColor(getColor(R.color.text_muted))
                setPadding(0, dp(8), 0, dp(4))
            }
            listCard.addView(emptyMsg)
        } else {
            files.forEach { file ->
                val itemRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = pillDrawable(getColor(R.color.sky_card_alt), getColor(R.color.border_sky))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                }

                val nameView = TextView(this).apply {
                    text = "${file.name} (${file.length() / 1024} KB)"
                    textSize = 13f
                    setTextColor(getColor(R.color.text_dark))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }

                val playBtn = Button(this).apply {
                    text = "Play"
                    textSize = 12f
                    setTextColor(getColor(R.color.white))
                    background = pillDrawable(getColor(R.color.sky_primary_dark), getColor(R.color.sky_primary_dark))
                    setPadding(dp(14), dp(6), dp(14), dp(6))
                    setOnClickListener {
                        playAudioFile(file)
                    }
                }

                itemRow.addView(nameView)
                itemRow.addView(playBtn)
                listCard.addView(itemRow)
            }
        }
        content.addView(listCard)

        // 4. Optional Pattern Lock Setup Card
        val lockCard = cardLayout().apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(14)
        }
        val hasLock = !prefs.getString("lock_pattern", null).isNullOrEmpty()
        val lockHeading = sectionTitle(
            if (hasLock) "Pattern Lock: Enabled (Shown on Open)" else "Pattern Lock: Optional"
        )
        val lockHint = TextView(this).apply {
            text = if (hasLock) {
                "Lock is active. Next time you open the app, pattern screen will appear first."
            } else {
                "Optional: Draw 4 or more dots below only if you want a lock screen on startup."
            }
            textSize = 13f
            setTextColor(getColor(R.color.text_muted))
            setPadding(0, dp(6), 0, dp(10))
        }

        val setupPatternView = SkyPatternView(this) { drawnPattern ->
            if (drawnPattern.length >= 4) {
                prefs.edit().putString("lock_pattern", drawnPattern).apply()
                Toast.makeText(this, "Pattern saved! Next app open will ask for pattern first.", Toast.LENGTH_LONG).show()
                showMainAppScreen()
            } else {
                Toast.makeText(this, "Connect at least 4 dots.", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(240), dp(240)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }

        lockCard.addView(lockHeading)
        lockCard.addView(lockHint)
        lockCard.addView(setupPatternView)

        if (hasLock) {
            val disableLockBtn = Button(this).apply {
                text = "Turn Off Pattern Lock"
                setTextColor(getColor(R.color.text_dark))
                background = pillDrawable(getColor(R.color.accent_yellow_soft), getColor(R.color.accent_yellow))
                setPadding(dp(16), dp(10), dp(16), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(12) }
                setOnClickListener {
                    prefs.edit().remove("lock_pattern").apply()
                    Toast.makeText(this@MainActivity, "Pattern lock turned off.", Toast.LENGTH_SHORT).show()
                    showMainAppScreen()
                }
            }
            lockCard.addView(disableLockBtn)
        }

        content.addView(lockCard)
        scroll.addView(content)
        rootContainer.addView(scroll)
    }

    private fun playAudioFile(file: File) {
        releasePlayer()
        runCatching {
            mediaPlayer = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                start()
                setOnCompletionListener { releasePlayer() }
            }
            Toast.makeText(this, "Playing ${file.name}", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, "Could not play audio file.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun sendServiceAction(actionName: String) {
        runCatching {
            val intent = Intent(this, CallRecordingService::class.java).apply {
                action = actionName
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        }
    }

    private fun requestNeededPermissions() {
        val needed = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_PHONE_STATE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            recordingEnabled = true
            prefs.edit().putBoolean("recording_enabled", true).apply()
            startRecordingServiceSafe()
            showMainAppScreen()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun startRecordingServiceSafe() {
        sendServiceAction(CallRecordingService.ACTION_START_RECORDING)
    }

    private fun stopRecordingServiceSafe() {
        runCatching {
            stopService(Intent(this, CallRecordingService::class.java))
        }
    }

    private fun cardLayout(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = pillDrawable(getColor(R.color.sky_surface), getColor(R.color.border_sky))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun sectionTitle(label: String): TextView {
        return TextView(this).apply {
            text = label
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(getColor(R.color.text_dark))
        }
    }

    private fun pillDrawable(fillColor: Int, strokeColor: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14).toFloat()
            setColor(fillColor)
            setStroke(dp(1), strokeColor)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}

class SkyPatternView(
    context: Context,
    private val onPatternCompleted: (String) -> Unit
) : View(context) {

    private val dots = mutableListOf<PointF>()
    private val selectedIndices = mutableListOf<Int>()
    private var currentTouch = PointF()
    private var isDrawing = false

    private val dotIdlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.sky_primary_dark)
        style = Paint.Style.FILL
    }

    private val dotActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.accent_yellow)
        style = Paint.Style.FILL
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.accent_yellow)
        strokeWidth = 10f
        strokeCap = Paint.Cap.ROUND
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        dots.clear()
        val padX = w / 6f
        val padY = h / 6f
        val stepX = (w - 2 * padX) / 2f
        val stepY = (h - 2 * padY) / 2f
        for (row in 0..2) {
            for (col in 0..2) {
                dots.add(PointF(padX + col * stepX, padY + row * stepY))
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (selectedIndices.size > 1) {
            for (i in 0 until selectedIndices.size - 1) {
                val p1 = dots[selectedIndices[i]]
                val p2 = dots[selectedIndices[i + 1]]
                canvas.drawLine(p1.x, p1.y, p2.x, p2.y, linePaint)
            }
        }
        if (isDrawing && selectedIndices.isNotEmpty()) {
            val last = dots[selectedIndices.last()]
            canvas.drawLine(last.x, last.y, currentTouch.x, currentTouch.y, linePaint)
        }
        dots.forEachIndexed { idx, pt ->
            val paint = if (selectedIndices.contains(idx)) dotActivePaint else dotIdlePaint
            canvas.drawCircle(pt.x, pt.y, 20f, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        currentTouch = PointF(event.x, event.y)
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                selectedIndices.clear()
                isDrawing = true
                checkHit(event.x, event.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDrawing) {
                    checkHit(event.x, event.y)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDrawing) {
                    val result = selectedIndices.joinToString("-")
                    selectedIndices.clear()
                    isDrawing = false
                    invalidate()
                    if (result.isNotEmpty()) {
                        onPatternCompleted(result)
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun checkHit(x: Float, y: Float) {
        val hitRadius = 46f
        dots.forEachIndexed { index, pt ->
            val dx = x - pt.x
            val dy = y - pt.y
            if (!selectedIndices.contains(index) && (dx * dx + dy * dy) <= hitRadius * hitRadius) {
                selectedIndices.add(index)
            }
        }
    }
}
