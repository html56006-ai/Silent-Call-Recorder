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
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private enum class ScreenMode {
        UNLOCK,
        MAIN_RECORDINGS,
        SECURITY_SETTINGS
    }

    private val prefs by lazy {
        getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
    }

    private lateinit var rootContainer: LinearLayout
    private var recordingEnabled = true
    private var mediaPlayer: MediaPlayer? = null
    private var sessionUnlocked = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val audioOk = grants[Manifest.permission.RECORD_AUDIO] == true
        val phoneOk = grants[Manifest.permission.READ_PHONE_STATE] == true
        if (audioOk && phoneOk) {
            recordingEnabled = true
            prefs.edit().putBoolean("recording_enabled", true).apply()
            sendServiceAction(CallRecordingService.ACTION_START_RECORDING)
            Toast.makeText(this, "Permissions granted. Ready.", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Allow Microphone and Phone permissions.", Toast.LENGTH_SHORT).show()
        }
        renderScreen(ScreenMode.MAIN_RECORDINGS)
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

        if (hasAnyLockConfigured() && !sessionUnlocked) {
            renderScreen(ScreenMode.UNLOCK)
        } else {
            sessionUnlocked = true
            renderScreen(ScreenMode.MAIN_RECORDINGS)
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

    private fun hasAnyLockConfigured(): Boolean {
        val pat = prefs.getString("lock_pattern", null)
        val pin = prefs.getString("lock_pin", null)
        return !pat.isNullOrEmpty() || !pin.isNullOrEmpty()
    }

    private fun renderScreen(mode: ScreenMode) {
        when (mode) {
            ScreenMode.UNLOCK -> showUnlockScreen()
            ScreenMode.MAIN_RECORDINGS -> showMainRecordingsScreen()
            ScreenMode.SECURITY_SETTINGS -> showSecurityPage()
        }
    }

    private fun showUnlockScreen() {
        if (!hasAnyLockConfigured()) {
            sessionUnlocked = true
            showMainRecordingsScreen()
            return
        }

        rootContainer.removeAllViews()
        val scroll = ScrollView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(32), dp(22), dp(28))
        }

        val title = TextView(this).apply {
            text = "App Locked"
            textSize = 23f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(getColor(R.color.text_dark))
        }

        val subtitle = TextView(this).apply {
            text = "Unlock to view Incoming, Outgoing & Saved Recordings"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.text_muted))
            setPadding(0, dp(6), 0, dp(16))
        }

        val feedback = TextView(this).apply {
            text = ""
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(getColor(R.color.accent_yellow))
            setPadding(0, dp(8), 0, dp(8))
        }

        box.addView(title)
        box.addView(subtitle)

        val savedPattern = prefs.getString("lock_pattern", null)
        if (!savedPattern.isNullOrEmpty()) {
            val patCard = cardLayout()
            patCard.addView(sectionTitle("Draw Pattern Lock"))
            val patternView = SkyPatternView(this) { drawn ->
                if (drawn == savedPattern) {
                    sessionUnlocked = true
                    Toast.makeText(this, "Unlocked! Opening recordings.", Toast.LENGTH_SHORT).show()
                    showMainRecordingsScreen()
                } else {
                    feedback.text = "Incorrect pattern. Try again."
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(dp(240), dp(240)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = dp(8)
                }
            }
            patCard.addView(patternView)
            box.addView(patCard)
        }

        val savedPin = prefs.getString("lock_pin", null)
        if (!savedPin.isNullOrEmpty()) {
            val pinCard = cardLayout().apply {
                (layoutParams as LinearLayout.LayoutParams).topMargin = dp(12)
            }
            pinCard.addView(sectionTitle("Enter PIN Lock"))
            val pinInput = EditText(this).apply {
                hint = "Enter PIN (e.g. 1234)"
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                setTextColor(getColor(R.color.text_dark))
                setHintTextColor(getColor(R.color.text_muted))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            val unlockPinBtn = Button(this).apply {
                text = "Unlock with PIN"
                setTextColor(getColor(R.color.white))
                background = pillDrawable(getColor(R.color.sky_primary_dark), getColor(R.color.sky_primary_dark))
                setPadding(dp(16), dp(10), dp(16), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
                setOnClickListener {
                    if (pinInput.text.toString().trim() == savedPin) {
                        sessionUnlocked = true
                        Toast.makeText(this@MainActivity, "Unlocked! Opening recordings.", Toast.LENGTH_SHORT).show()
                        showMainRecordingsScreen()
                    } else {
                        feedback.text = "Wrong PIN. Try again."
                    }
                }
            }
            pinCard.addView(pinInput)
            pinCard.addView(unlockPinBtn)
            box.addView(pinCard)
        }

        box.addView(feedback)

        val forgotBtn = Button(this).apply {
            text = "Forgot Pattern / PIN? Reset Lock"
            setTextColor(getColor(R.color.text_dark))
            background = pillDrawable(getColor(R.color.accent_yellow_soft), getColor(R.color.accent_yellow))
            setPadding(dp(16), dp(10), dp(16), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnClickListener {
                prefs.edit().remove("lock_pattern").remove("lock_pin").apply()
                sessionUnlocked = true
                Toast.makeText(
                    this@MainActivity,
                    "Lock reset! Opening Security settings to set a new lock.",
                    Toast.LENGTH_LONG
                ).show()
                showSecurityPage()
            }
        }
        box.addView(forgotBtn)

        scroll.addView(box)
        rootContainer.addView(scroll)
    }

    private fun showMainRecordingsScreen() {
        sessionUnlocked = true
        rootContainer.removeAllViews()

        val scroll = ScrollView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(28))
        }

        val topCard = cardLayout()
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val appTitle = TextView(this).apply {
            text = "Call Recordings"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(getColor(R.color.text_dark))
        }

        val badge = TextView(this).apply {
            text = if (recordingEnabled) "STATUS: READY" else "STATUS: PAUSED"
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(getColor(R.color.text_dark))
            background = pillDrawable(getColor(R.color.accent_yellow), getColor(R.color.accent_yellow))
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }

        titleCol.addView(appTitle)
        titleCol.addView(badge)

        val securityBtn = Button(this).apply {
            text = "Security & Lock"
            textSize = 12f
            setTextColor(getColor(R.color.text_dark))
            background = pillDrawable(getColor(R.color.accent_yellow_soft), getColor(R.color.accent_yellow))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener {
                showSecurityPage()
            }
        }

        headerRow.addView(titleCol)
        headerRow.addView(securityBtn)
        topCard.addView(headerRow)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }

        val permOrPauseBtn = Button(this).apply {
            text = if (recordingEnabled) "Pause Monitor" else "Enable & Allow"
            textSize = 12f
            setTextColor(getColor(R.color.white))
            background = pillDrawable(getColor(R.color.sky_primary_dark), getColor(R.color.sky_primary_dark))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(6)
            }
            setOnClickListener {
                if (recordingEnabled) {
                    recordingEnabled = false
                    prefs.edit().putBoolean("recording_enabled", false).apply()
                    stopRecordingServiceSafe()
                    showMainRecordingsScreen()
                } else {
                    requestNeededPermissions()
                }
            }
        }

        val isTestRunning = prefs.getBoolean("test_clip_running", false)
        val testClipBtn = Button(this).apply {
            text = if (isTestRunning) "Stop & Save Clip" else "Test Record"
            textSize = 12f
            setTextColor(getColor(R.color.text_dark))
            background = pillDrawable(getColor(R.color.accent_yellow), getColor(R.color.accent_yellow))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(6)
            }
            setOnClickListener {
                val hasMic = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasMic) {
                    requestNeededPermissions()
                    return@setOnClickListener
                }
                val running = prefs.getBoolean("test_clip_running", false)
                if (!running) {
                    prefs.edit().putBoolean("test_clip_running", true).apply()
                    sendServiceAction(CallRecordingService.ACTION_START_RECORDING)
                    Toast.makeText(this@MainActivity, "Recording started... speak now.", Toast.LENGTH_SHORT).show()
                    showMainRecordingsScreen()
                } else {
                    prefs.edit().putBoolean("test_clip_running", false).apply()
                    sendServiceAction(CallRecordingService.ACTION_STOP_RECORDING)
                    Toast.makeText(this@MainActivity, "Recording saved to list.", Toast.LENGTH_SHORT).show()
                    showMainRecordingsScreen()
                }
            }
        }

        btnRow.addView(permOrPauseBtn)
        btnRow.addView(testClipBtn)
        topCard.addView(btnRow)
        content.addView(topCard)

        val listCard = cardLayout().apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(14)
        }
        listCard.addView(sectionTitle("Incoming, Outgoing & Saved Recordings"))

        val pathInfo = TextView(this).apply {
            text = "Saved in: Android/data/com.silentcallrecorder.app/files/Recordings"
            textSize = 11f
            setTextColor(getColor(R.color.text_muted))
            setPadding(0, dp(4), 0, dp(8))
        }
        listCard.addView(pathInfo)

        val recordingsDir = File(getExternalFilesDir(null), "Recordings")
        val files = recordingsDir.listFiles()
            ?.filter { it.isFile && it.length() > 0L }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

        if (files.isEmpty()) {
            val emptyMsg = TextView(this).apply {
                text = "No recordings found yet. Tap 'Test Record', speak for a few seconds, and tap 'Stop & Save Clip' to see and play your file here."
                textSize = 13f
                setTextColor(getColor(R.color.text_muted))
                setPadding(0, dp(8), 0, dp(4))
            }
            listCard.addView(emptyMsg)
        } else {
            files.forEach { file ->
                val dateStr = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
                    .format(Date(file.lastModified()))
                val kb = maxOf(1L, file.length() / 1024L)

                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = pillDrawable(getColor(R.color.sky_card_alt), getColor(R.color.border_sky))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                }

                val meta = TextView(this).apply {
                    text = "${file.name}\n$dateStr • $kb KB"
                    textSize = 12f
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

                row.addView(meta)
                row.addView(playBtn)
                listCard.addView(row)
            }
        }

        content.addView(listCard)
        scroll.addView(content)
        rootContainer.addView(scroll)
    }

    private fun showSecurityPage() {
        rootContainer.removeAllViews()
        val scroll = ScrollView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(28))
        }

        val topCard = cardLayout()
        topCard.addView(sectionTitle("Security & Lock Settings"))
        val desc = TextView(this).apply {
            text = "Optional protection for your recordings. When enabled, lock appears before the recordings list on next open."
            textSize = 13f
            setTextColor(getColor(R.color.text_muted))
            setPadding(0, dp(6), 0, dp(10))
        }
        val backBtn = Button(this).apply {
            text = "Back to Recordings List"
            setTextColor(getColor(R.color.text_dark))
            background = pillDrawable(getColor(R.color.sky_card_alt), getColor(R.color.sky_primary_dark))
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener {
                showMainRecordingsScreen()
            }
        }
        topCard.addView(desc)
        topCard.addView(backBtn)
        content.addView(topCard)

        val patCard = cardLayout().apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(14)
        }
        val patStatus = if (!prefs.getString("lock_pattern", null).isNullOrEmpty()) {
            "Pattern Lock: Active"
        } else {
            "Set Pattern Lock (Optional, 4+ dots)"
        }
        patCard.addView(sectionTitle(patStatus))

        val patView = SkyPatternView(this) { drawn ->
            if (drawn.length >= 4) {
                prefs.edit().putString("lock_pattern", drawn).apply()
                Toast.makeText(this, "Pattern saved! Next open will ask for lock first.", Toast.LENGTH_LONG).show()
                showSecurityPage()
            } else {
                Toast.makeText(this, "Connect at least 4 dots.", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(230), dp(230)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(8)
            }
        }
        patCard.addView(patView)
        content.addView(patCard)

        val pinCard = cardLayout().apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(14)
        }
        val pinStatus = if (!prefs.getString("lock_pin", null).isNullOrEmpty()) {
            "PIN Lock: Active"
        } else {
            "Set Numeric PIN Lock (Optional, 4+ digits)"
        }
        pinCard.addView(sectionTitle(pinStatus))

        val pinField = EditText(this).apply {
            hint = "Enter 4 or more digits (e.g. 1234)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setTextColor(getColor(R.color.text_dark))
            setHintTextColor(getColor(R.color.text_muted))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

        val savePinBtn = Button(this).apply {
            text = "Save PIN Lock"
            setTextColor(getColor(R.color.white))
            background = pillDrawable(getColor(R.color.sky_primary_dark), getColor(R.color.sky_primary_dark))
            setPadding(dp(16), dp(10), dp(16), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnClickListener {
                val code = pinField.text.toString().trim()
                if (code.length >= 4) {
                    prefs.edit().putString("lock_pin", code).apply()
                    Toast.makeText(this@MainActivity, "PIN lock saved!", Toast.LENGTH_SHORT).show()
                    showSecurityPage()
                } else {
                    Toast.makeText(this@MainActivity, "Enter at least 4 digits.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        pinCard.addView(pinField)
        pinCard.addView(savePinBtn)
        content.addView(pinCard)

        val recoverCard = cardLayout().apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(14)
        }
        recoverCard.addView(sectionTitle("Forgot Pattern or PIN? Easy Recovery"))
        val recSteps = TextView(this).apply {
            text = "1. Tap 'Clear Existing Lock' below.\n2. Draw a new 4+ dot pattern or enter a new 4+ digit PIN above.\n3. Tap 'Back to Recordings List' anytime."
            textSize = 13f
            setTextColor(getColor(R.color.text_muted))
            setPadding(0, dp(6), 0, dp(10))
        }
        val clearAllBtn = Button(this).apply {
            text = "Clear Existing Lock (Reset)"
            setTextColor(getColor(R.color.text_dark))
            background = pillDrawable(getColor(R.color.accent_yellow_soft), getColor(R.color.accent_yellow))
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener {
                prefs.edit().remove("lock_pattern").remove("lock_pin").apply()
                Toast.makeText(this@MainActivity, "All locks cleared. You can set a new one now.", Toast.LENGTH_SHORT).show()
                showSecurityPage()
            }
        }
        recoverCard.addView(recSteps)
        recoverCard.addView(clearAllBtn)
        content.addView(recoverCard)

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
            Toast.makeText(this, "Unable to play audio file.", Toast.LENGTH_SHORT).show()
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
            sendServiceAction(CallRecordingService.ACTION_START_RECORDING)
            showMainRecordingsScreen()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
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
