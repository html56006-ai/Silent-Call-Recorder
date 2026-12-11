package com.silentcallrecorder.app

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private val prefs by lazy {
        getSharedPreferences("scr_prefs", Context.MODE_PRIVATE)
    }

    private val bgColor = Color.parseColor("#EAF4FC")
    private val surfaceColor = Color.parseColor("#FFFFFF")
    private val cardAltColor = Color.parseColor("#F3F9FE")
    private val borderColor = Color.parseColor("#B8D8F2")
    private val primaryDarkColor = Color.parseColor("#1565C0")
    private val accentYellowColor = Color.parseColor("#FBC02D")
    private val accentYellowSoftColor = Color.parseColor("#FFF8E1")
    private val textDarkColor = Color.parseColor("#111827")
    private val textMutedColor = Color.parseColor("#4B5563")

    private lateinit var rootContainer: LinearLayout
    private var recordingEnabled = false
    private var sessionUnlocked = false
    private var playlist: List<File> = emptyList()
    private var currentTrackIndex: Int = -1
    private var mediaPlayer: MediaPlayer? = null
    private var testRecorder: MediaRecorder? = null
    private val uiHandler = Handler(Looper.getMainLooper())

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val audioOk = grants[Manifest.permission.RECORD_AUDIO] == true
        val phoneOk = grants[Manifest.permission.READ_PHONE_STATE] == true
        if (audioOk && phoneOk) {
            recordingEnabled = true
            prefs.edit().putBoolean("recording_enabled", true).apply()
            Toast.makeText(this, "Core permissions allowed.", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Allow Microphone & Phone permissions.", Toast.LENGTH_SHORT).show()
        }
        showMainRecordingsScreen()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        recordingEnabled = runCatching { prefs.getBoolean("recording_enabled", false) }.getOrDefault(false)

        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        setContentView(rootContainer)

        if (hasAnyLockConfigured() && !sessionUnlocked) {
            showUnlockScreen()
        } else {
            sessionUnlocked = true
            showMainRecordingsScreen()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!hasAnyLockConfigured() || sessionUnlocked) {
            showMainRecordingsScreen()
        }
    }

    override fun onDestroy() {
        uiHandler.removeCallbacksAndMessages(null)
        stopTestRecorderSafe()
        stopPlayerCompletely()
        super.onDestroy()
    }

    private fun stopPlayerCompletely() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        currentTrackIndex = -1
    }

    private fun stopTestRecorderSafe() {
        runCatching {
            testRecorder?.stop()
            testRecorder?.release()
        }
        testRecorder = null
    }

    private fun isAudioFilePlayable(file: File): Boolean {
        if (!file.exists() || file.length() < 2048L) return false
        val mp = MediaPlayer()
        return try {
            mp.setDataSource(file.absolutePath)
            mp.prepare()
            mp.duration > 300
        } catch (_: Exception) {
            false
        } finally {
            runCatching {
                mp.reset()
                mp.release()
            }
        }
    }

    private fun runQuickVoiceTest() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestNeededPermissions()
            return
        }
        stopTestRecorderSafe()
        val outDir = File(getExternalFilesDir(null), "Recordings").apply {
            if (!exists()) mkdirs()
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(outDir, "TEST_VOICE_$stamp.m4a")

        try {
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(64000)
                setAudioSamplingRate(32000)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            testRecorder = rec
            Toast.makeText(this, "Speak now... recording 5s voice test", Toast.LENGTH_SHORT).show()

            uiHandler.postDelayed({
                stopTestRecorderSafe()
                showMainRecordingsScreen()
                if (isAudioFilePlayable(outFile)) {
                    val idx = playlist.indexOfFirst { it.absolutePath == outFile.absolutePath }
                    if (idx >= 0) {
                        playTrackAt(idx)
                    }
                }
            }, 5000L)
        } catch (e: Exception) {
            Toast.makeText(this, "Voice test error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleShizukuButtonClick() {
        val status = ShizukuBridgeHelper.getStatusSummary(this)
        Toast.makeText(this, status, Toast.LENGTH_SHORT).show()

        if (!ShizukuBridgeHelper.isShizukuInstalled(this)) {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/")))
            }
            return
        }

        if (!ShizukuBridgeHelper.isShizukuServiceRunning(this)) {
            ShizukuBridgeHelper.getLaunchIntent(this)?.let { launch ->
                runCatching { startActivity(launch) }
            }
            return
        }

        if (!ShizukuBridgeHelper.hasShizukuPermission(this)) {
            runCatching {
                requestPermissions(
                    arrayOf(ShizukuBridgeHelper.PERMISSION_API_V23),
                    ShizukuBridgeHelper.REQUEST_CODE_SHIZUKU
                )
            }
        }
    }

    private fun hasAnyLockConfigured(): Boolean {
        val pat = prefs.getString("lock_pattern", null)
        val pin = prefs.getString("lock_pin", null)
        return !pat.isNullOrEmpty() || !pin.isNullOrEmpty()
    }

    private fun isOverlayAllowed(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(this)
        } else {
            true
        }
    }

    private fun isBatteryUnrestricted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(packageName) == true
        } else {
            true
        }
    }

    private fun areCorePermissionsGranted(): Boolean {
        val mic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val phone = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        return mic && phone
    }

    private fun isAccessibilityConnectorEnabled(): Boolean {
        return runCatching {
            val am = getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return false
            val enabledServices = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            enabledServices.any { info ->
                info.resolveInfo?.serviceInfo?.packageName == packageName &&
                    info.resolveInfo?.serviceInfo?.name?.contains("CallMonitorAccessibilityService") == true
            }
        }.getOrDefault(false)
    }

    private fun detectDirectionLabel(fileName: String): String {
        return when {
            fileName.startsWith("IN_", ignoreCase = true) -> "Incoming"
            fileName.startsWith("OUT_", ignoreCase = true) -> "Outgoing"
            fileName.startsWith("TEST_VOICE_", ignoreCase = true) -> "Voice Test"
            else -> "Call"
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
            setTextColor(textDarkColor)
        }

        val subtitle = TextView(this).apply {
            text = "Unlock to view recordings list"
            textSize = 13f
            setTextColor(textMutedColor)
            setPadding(0, dp(6), 0, dp(16))
        }

        val feedback = TextView(this).apply {
            text = ""
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(accentYellowColor)
            setPadding(0, dp(8), 0, dp(8))
        }

        box.addView(title)
        box.addView(subtitle)

        val savedPattern = prefs.getString("lock_pattern", null)
        if (!savedPattern.isNullOrEmpty()) {
            val patCard = cardLayout()
            patCard.addView(sectionTitle("Draw Pattern"))
            val patternView = SkyPatternView(this, primaryDarkColor, accentYellowColor) { drawn ->
                if (drawn == savedPattern) {
                    sessionUnlocked = true
                    showMainRecordingsScreen()
                } else {
                    feedback.text = "Wrong pattern. Try again."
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
            pinCard.addView(sectionTitle("Enter PIN"))
            val pinInput = EditText(this).apply {
                hint = "Enter PIN"
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                setTextColor(textDarkColor)
                setHintTextColor(textMutedColor)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            val unlockPinBtn = Button(this).apply {
                text = "Unlock"
                setTextColor(Color.WHITE)
                background = pillDrawable(primaryDarkColor, primaryDarkColor)
                setPadding(dp(16), dp(10), dp(16), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
                setOnClickListener {
                    if (pinInput.text.toString().trim() == savedPin) {
                        sessionUnlocked = true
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
            text = "Forgot Pattern / PIN? Reset"
            setTextColor(textDarkColor)
            background = pillDrawable(accentYellowSoftColor, accentYellowColor)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnClickListener {
                prefs.edit().remove("lock_pattern").remove("lock_pin").apply()
                sessionUnlocked = true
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

        val coreOk = areCorePermissionsGranted()
        val overlayOk = isOverlayAllowed()
        val battOk = isBatteryUnrestricted()
        val accOk = isAccessibilityConnectorEnabled()
        val allSetupComplete = coreOk && overlayOk && battOk && accOk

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
            setTextColor(textDarkColor)
        }

        val badge = TextView(this).apply {
            text = when {
                !allSetupComplete -> "SETUP REQUIRED"
                recordingEnabled -> "RECORDING: ENABLED"
                else -> "RECORDING: DISABLED"
            }
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textDarkColor)
            background = pillDrawable(accentYellowColor, accentYellowColor)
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
            setTextColor(textDarkColor)
            background = pillDrawable(accentYellowSoftColor, accentYellowColor)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener {
                showSecurityPage()
            }
        }

        headerRow.addView(titleCol)
        headerRow.addView(securityBtn)
        topCard.addView(headerRow)

        val enableDisableBtn = Button(this).apply {
            text = if (recordingEnabled) "Disable Recording" else "Enable Recording"
            textSize = 14f
            setTextColor(Color.WHITE)
            background = pillDrawable(primaryDarkColor, primaryDarkColor)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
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
        topCard.addView(enableDisableBtn)

        val voiceTestBtn = Button(this).apply {
            text = "Test Voice Rec (5s)"
            textSize = 12f
            setTextColor(textDarkColor)
            background = pillDrawable(accentYellowSoftColor, accentYellowColor)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            setOnClickListener {
                runQuickVoiceTest()
            }
        }
        topCard.addView(voiceTestBtn)

        val shizukuBtn = Button(this).apply {
            text = ShizukuBridgeHelper.getStatusSummary(this@MainActivity)
            textSize = 12f
            setTextColor(textDarkColor)
            background = pillDrawable(cardAltColor, primaryDarkColor)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            setOnClickListener {
                handleShizukuButtonClick()
            }
        }
        topCard.addView(shizukuBtn)

        content.addView(topCard)

        if (!allSetupComplete) {
            val setupCard = cardLayout().apply {
                (layoutParams as LinearLayout.LayoutParams).topMargin = dp(14)
            }
            setupCard.addView(sectionTitle("Setup & Permissions (Turn All ON)"))
            setupCard.addView(
                permissionRow("1. Mic, Phone & Notification", coreOk) {
                    requestNeededPermissions()
                }
            )
            setupCard.addView(
                permissionRow("2. Display Over Other Apps", overlayOk) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        runCatching {
                            startActivity(
                                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                            )
                        }
                    }
                }
            )
            setupCard.addView(
                permissionRow("3. Battery Unrestricted", battOk) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        runCatching {
                            startActivity(
                                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                            )
                        }
                    }
                }
            )
            setupCard.addView(
                permissionRow("4. Call Connector (Accessibility)", accOk) {
                    runCatching {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                }
            )
            content.addView(setupCard)
        }

        val listCard = cardLayout().apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(14)
        }
        listCard.addView(sectionTitle("Saved Recordings"))

        val recordingsDir = File(getExternalFilesDir(null), "Recordings")
        val allFiles = recordingsDir.listFiles()?.filter { it.isFile } ?: emptyList()
        val validFiles = mutableListOf<File>()
        allFiles.forEach { file ->
            if (isAudioFilePlayable(file)) {
                validFiles.add(file)
            } else if (System.currentTimeMillis() - file.lastModified() > 8000L) {
                runCatching { file.delete() }
            }
        }
        playlist = validFiles.sortedByDescending { it.lastModified() }

        if (playlist.isEmpty()) {
            val emptyMsg = TextView(this).apply {
                text = "No recordings yet. Enable recording above or tap Test Voice Rec (5s)."
                textSize = 13f
                setTextColor(textMutedColor)
                setPadding(0, dp(8), 0, dp(4))
            }
            listCard.addView(emptyMsg)
        } else {
            playlist.forEachIndexed { index, file ->
                val dateStr = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
                    .format(Date(file.lastModified()))
                val kb = maxOf(1L, file.length() / 1024L)
                val callType = detectDirectionLabel(file.name)

                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = pillDrawable(cardAltColor, borderColor)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                }

                val meta = TextView(this).apply {
                    text = "[$callType] ${file.name}\n$dateStr • $kb KB"
                    textSize = 12f
                    setTextColor(textDarkColor)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }

                val playBtn = Button(this).apply {
                    text = "PLAY"
                    textSize = 12f
                    setTextColor(Color.WHITE)
                    background = pillDrawable(primaryDarkColor, primaryDarkColor)
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    setOnClickListener {
                        playTrackAt(index)
                    }
                }

                val moreBtn = Button(this).apply {
                    text = "⋮"
                    textSize = 16f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(textDarkColor)
                    background = pillDrawable(accentYellowSoftColor, accentYellowColor)
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { leftMargin = dp(6) }
                    setOnClickListener { anchor ->
                        showRecordingMenu(anchor, file, index)
                    }
                }

                row.addView(meta)
                row.addView(playBtn)
                row.addView(moreBtn)
                listCard.addView(row)
            }
        }

        content.addView(listCard)
        scroll.addView(content)
        rootContainer.addView(scroll)
    }

    private fun playTrackAt(index: Int) {
        if (index !in playlist.indices) {
            stopPlayerCompletely()
            return
        }
        val file = playlist[index]
        stopPlayerCompletely()

        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    playNextTrack()
                }
                setOnErrorListener { _, _, _ ->
                    stopPlayerCompletely()
                    Toast.makeText(this@MainActivity, "Recording has no playable audio track.", Toast.LENGTH_SHORT).show()
                    true
                }
                prepare()
                start()
            }
            mediaPlayer = mp
            currentTrackIndex = index
            Toast.makeText(this, "Playing ${file.name}", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            stopPlayerCompletely()
            Toast.makeText(this, "Recording has no playable audio track.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun playNextTrack() {
        if (playlist.isEmpty()) {
            stopPlayerCompletely()
            return
        }
        val nextIdx = if (currentTrackIndex >= 0) currentTrackIndex + 1 else 0
        if (nextIdx in playlist.indices) {
            playTrackAt(nextIdx)
        } else {
            stopPlayerCompletely()
        }
    }

    private fun showRecordingMenu(anchor: View, file: File, index: Int) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add(0, 1, 0, "Play Audio")
        popup.menu.add(0, 2, 1, "Share Recording")
        popup.menu.add(0, 3, 2, "Open with Player")
        popup.menu.add(0, 4, 3, "Delete Recording")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> playTrackAt(index)
                2 -> shareAudioFile(file)
                3 -> openInExternalPlayer(file)
                4 -> deleteAudioFile(file)
            }
            true
        }
        popup.show()
    }

    private fun deleteAudioFile(file: File) {
        stopPlayerCompletely()
        val deleted = runCatching { file.delete() }.getOrDefault(false)
        if (deleted) {
            Toast.makeText(this, "Deleted ${file.name}", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Could not delete file.", Toast.LENGTH_SHORT).show()
        }
        showMainRecordingsScreen()
    }

    private fun shareAudioFile(file: File) {
        if (!isAudioFilePlayable(file)) {
            Toast.makeText(this, "Invalid or empty audio file cannot be shared.", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "audio/mp4"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "Share Recording"))
        }.onFailure {
            Toast.makeText(this, "Unable to share this file.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openInExternalPlayer(file: File) {
        if (!isAudioFilePlayable(file)) {
            Toast.makeText(this, "Invalid or empty audio file.", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "audio/mp4")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(viewIntent, "Play with Audio App"))
        }.onFailure {
            Toast.makeText(this, "Cannot play this file on device.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun permissionRow(label: String, isOn: Boolean, onAction: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = pillDrawable(cardAltColor, borderColor)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }

            val title = TextView(this@MainActivity).apply {
                text = label
                textSize = 12f
                setTextColor(textDarkColor)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val actionBtn = Button(this@MainActivity).apply {
                text = if (isOn) "ON" else "TURN ON"
                textSize = 11f
                setTextColor(textDarkColor)
                background = pillDrawable(
                    if (isOn) borderColor else accentYellowColor,
                    accentYellowColor
                )
                setPadding(dp(10), dp(4), dp(10), dp(4))
                isEnabled = !isOn
                setOnClickListener { onAction() }
            }

            addView(title)
            addView(actionBtn)
        }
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
        topCard.addView(sectionTitle("Security & Lock"))
        val desc = TextView(this).apply {
            text = "Optional lock. When set, lock screen appears first on next app open."
            textSize = 13f
            setTextColor(textMutedColor)
            setPadding(0, dp(6), 0, dp(10))
        }
        val backBtn = Button(this).apply {
            text = "Back to Recordings"
            setTextColor(textDarkColor)
            background = pillDrawable(cardAltColor, primaryDarkColor)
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
        val patTitle = if (!prefs.getString("lock_pattern", null).isNullOrEmpty()) {
            "Pattern Lock: Active"
        } else {
            "Set Pattern Lock (4+ dots)"
        }
        patCard.addView(sectionTitle(patTitle))

        val patView = SkyPatternView(this, primaryDarkColor, accentYellowColor) { drawn ->
            if (drawn.length >= 4) {
                prefs.edit().putString("lock_pattern", drawn).apply()
                Toast.makeText(this, "Pattern saved.", Toast.LENGTH_SHORT).show()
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
        val pinTitle = if (!prefs.getString("lock_pin", null).isNullOrEmpty()) {
            "PIN Lock: Active"
        } else {
            "Set PIN Lock (4+ digits)"
        }
        pinCard.addView(sectionTitle(pinTitle))

        val pinField = EditText(this).apply {
            hint = "Enter 4+ digits (e.g. 1234)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setTextColor(textDarkColor)
            setHintTextColor(textMutedColor)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

        val savePinBtn = Button(this).apply {
            text = "Save PIN"
            setTextColor(Color.WHITE)
            background = pillDrawable(primaryDarkColor, primaryDarkColor)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnClickListener {
                val code = pinField.text.toString().trim()
                if (code.length >= 4) {
                    prefs.edit().putString("lock_pin", code).apply()
                    Toast.makeText(this@MainActivity, "PIN saved.", Toast.LENGTH_SHORT).show()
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
        recoverCard.addView(sectionTitle("Forgot Pattern / PIN? Reset"))
        val clearAllBtn = Button(this).apply {
            text = "Clear Existing Lock"
            setTextColor(textDarkColor)
            background = pillDrawable(accentYellowSoftColor, accentYellowColor)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            setOnClickListener {
                prefs.edit().remove("lock_pattern").remove("lock_pin").apply()
                Toast.makeText(this@MainActivity, "Lock cleared.", Toast.LENGTH_SHORT).show()
                showSecurityPage()
            }
        }
        recoverCard.addView(clearAllBtn)
        content.addView(recoverCard)

        scroll.addView(content)
        rootContainer.addView(scroll)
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
            Toast.makeText(this, "Recording enabled.", Toast.LENGTH_SHORT).show()
            showMainRecordingsScreen()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun stopRecordingServiceSafe() {
        runCatching {
            val stopIntent = Intent(this, CallRecordingService::class.java).apply {
                action = CallRecordingService.ACTION_STOP_RECORDING
            }
            startService(stopIntent)
        }
        runCatching {
            stopService(Intent(this, CallRecordingService::class.java))
        }
        runCatching {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.cancel(CallRecordingService.NOTIFICATION_ID)
            manager?.cancelAll()
        }
    }

    private fun cardLayout(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = pillDrawable(surfaceColor, borderColor)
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
            setTextColor(textDarkColor)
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
    idleColor: Int,
    activeColor: Int,
    private val onPatternCompleted: (String) -> Unit
) : View(context) {

    private val dots = mutableListOf<PointF>()
    private val selectedIndices = mutableListOf<Int>()
    private var currentTouch = PointF()
    private var isDrawing = false

    private val dotIdlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = idleColor
        style = Paint.Style.FILL
    }

    private val dotActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = activeColor
        style = Paint.Style.FILL
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = activeColor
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
