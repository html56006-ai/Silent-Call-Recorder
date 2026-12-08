package com.silentcallrecorder.app

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.silentcallrecorder.app.data.RecorderSettings
import com.silentcallrecorder.app.data.RecordingRepository
import com.silentcallrecorder.app.model.CallRecording
import com.silentcallrecorder.app.security.VaultSecurityManager
import com.silentcallrecorder.app.service.CallRecordingService
import com.silentcallrecorder.app.ui.PatternLockView

class MainActivity : AppCompatActivity() {

    private lateinit var securityManager: VaultSecurityManager
    private lateinit var settings: RecorderSettings
    private val repository = RecordingRepository()

    private var isUnlocked = false
    private var currentFilter = "ALL"
    private var currentSearchQuery = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        securityManager = VaultSecurityManager(this)
        settings = RecorderSettings(this)

        renderScreen()
    }

    override fun onStop() {
        super.onStop()
        if (securityManager.isLockEnabled()) {
            isUnlocked = false
        }
    }

    private fun renderScreen() {
        if (!securityManager.isLockEnabled()) {
            showSetupLockScreen()
        } else if (!isUnlocked) {
            showUnlockScreen()
        } else {
            showDashboardScreen()
        }
    }

    private fun showSetupLockScreen() {
        val bgColor = ContextCompat.getColor(this, R.color.bg_mid_slate)
        val cardColor = ContextCompat.getColor(this, R.color.surface_card_mid)
        val accentColor = ContextCompat.getColor(this, R.color.accent_soft_teal)
        val textColor = ContextCompat.getColor(this, R.color.text_soft_ivory)
        val mutedColor = ContextCompat.getColor(this, R.color.text_muted_silver)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            setPadding(40, 48, 40, 48)
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val title = TextView(this).apply {
            text = "Silent Call Recorder Vault"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textColor)
        }

        val subtitle = TextView(this).apply {
            text = "Set a PIN (4+ digits) or draw a Pattern (4+ dots) to protect recordings"
            textSize = 13f
            setTextColor(mutedColor)
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 24)
        }

        val pinInput = EditText(this).apply {
            hint = "Enter 4+ digit PIN"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setBackgroundColor(cardColor)
            setTextColor(textColor)
            setHintTextColor(mutedColor)
            setPadding(28, 22, 28, 22)
        }

        val savePinBtn = Button(this).apply {
            text = "Save PIN Lock"
            setBackgroundColor(accentColor)
            setTextColor(textColor)
            setOnClickListener {
                val pin = pinInput.text.toString().trim()
                if (securityManager.setPin(pin)) {
                    isUnlocked = true
                    Toast.makeText(this@MainActivity, "PIN lock enabled", Toast.LENGTH_SHORT).show()
                    renderScreen()
                } else {
                    Toast.makeText(this@MainActivity, "PIN must be at least 4 digits", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val patternLabel = TextView(this).apply {
            text = "OR Draw Pattern Lock"
            textSize = 14f
            setTextColor(mutedColor)
            setPadding(0, 28, 0, 12)
        }

        val patternView = PatternLockView(this).apply {
            onPatternComplete = { sequence ->
                if (securityManager.setPattern(sequence)) {
                    isUnlocked = true
                    Toast.makeText(this@MainActivity, "Pattern lock enabled", Toast.LENGTH_SHORT).show()
                    renderScreen()
                } else {
                    Toast.makeText(this@MainActivity, "Connect at least 4 dots", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val skipBtn = Button(this).apply {
            text = "Continue Without Lock"
            setBackgroundColor(cardColor)
            setTextColor(mutedColor)
            setOnClickListener {
                isUnlocked = true
                renderScreen()
            }
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(pinInput)
        val pinParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 16 }
        root.addView(savePinBtn, pinParams)
        root.addView(patternLabel)
        root.addView(patternView)
        val skipParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 20 }
        root.addView(skipBtn, skipParams)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(bgColor)
            addView(root)
        })
    }

    private fun showUnlockScreen() {
        val bgColor = ContextCompat.getColor(this, R.color.bg_mid_slate)
        val cardColor = ContextCompat.getColor(this, R.color.surface_card_mid)
        val accentColor = ContextCompat.getColor(this, R.color.accent_soft_teal)
        val textColor = ContextCompat.getColor(this, R.color.text_soft_ivory)
        val mutedColor = ContextCompat.getColor(this, R.color.text_muted_silver)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            setPadding(40, 64, 40, 48)
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val title = TextView(this).apply {
            text = "Unlock Vault"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textColor)
        }

        val lockType = securityManager.getLockType()
        val hintText = TextView(this).apply {
            text = if (lockType == VaultSecurityManager.LockType.PATTERN) {
                "Draw your saved pattern to unlock"
            } else {
                "Enter your saved PIN to unlock"
            }
            textSize = 14f
            setTextColor(mutedColor)
            setPadding(0, 10, 0, 24)
        }

        root.addView(title)
        root.addView(hintText)

        if (lockType == VaultSecurityManager.LockType.PATTERN) {
            val patternView = PatternLockView(this).apply {
                onPatternComplete = { sequence ->
                    if (securityManager.verifySecret(sequence)) {
                        isUnlocked = true
                        renderScreen()
                    } else {
                        Toast.makeText(this@MainActivity, "Wrong pattern", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            root.addView(patternView)
        } else {
            val pinInput = EditText(this).apply {
                hint = "Enter PIN"
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                setBackgroundColor(cardColor)
                setTextColor(textColor)
                setHintTextColor(mutedColor)
                setPadding(28, 22, 28, 22)
            }
            val unlockBtn = Button(this).apply {
                text = "Unlock"
                setBackgroundColor(accentColor)
                setTextColor(textColor)
                setOnClickListener {
                    val code = pinInput.text.toString().trim()
                    if (securityManager.verifySecret(code)) {
                        isUnlocked = true
                        renderScreen()
                    } else {
                        Toast.makeText(this@MainActivity, "Invalid PIN", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            root.addView(pinInput)
            val btnParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 16 }
            root.addView(unlockBtn, btnParams)
        }

        val resetBtn = Button(this).apply {
            text = "Reset Lock"
            setBackgroundColor(cardColor)
            setTextColor(mutedColor)
            setOnClickListener {
                securityManager.disableLock()
                renderScreen()
            }
        }
        val resetParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 28 }
        root.addView(resetBtn, resetParams)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(bgColor)
            addView(root)
        })
    }

    private fun showDashboardScreen() {
        val bgColor = ContextCompat.getColor(this, R.color.bg_mid_slate)
        val cardColor = ContextCompat.getColor(this, R.color.surface_card_mid)
        val elevatedColor = ContextCompat.getColor(this, R.color.surface_elevated_mid)
        val accentColor = ContextCompat.getColor(this, R.color.accent_soft_teal)
        val textColor = ContextCompat.getColor(this, R.color.text_soft_ivory)
        val mutedColor = ContextCompat.getColor(this, R.color.text_muted_silver)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            setPadding(28, 32, 28, 40)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val headerTitle = TextView(this).apply {
            text = "Silent Call Recorder"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textColor)
        }

        val lockBtn = Button(this).apply {
            text = "Lock"
            setBackgroundColor(cardColor)
            setTextColor(accentColor)
            setOnClickListener {
                if (!securityManager.isLockEnabled()) {
                    renderScreen()
                } else {
                    isUnlocked = false
                    renderScreen()
                }
            }
        }

        val titleParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        topBar.addView(headerTitle, titleParams)
        topBar.addView(lockBtn)

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cardColor)
            setPadding(24, 20, 24, 20)
        }

        val recorderToggle = Button(this).apply {
            text = if (settings.isRecorderEnabled) "Recorder: ENABLED (Tap to Disable)" else "Recorder: DISABLED (Tap to Enable)"
            setBackgroundColor(if (settings.isRecorderEnabled) accentColor else elevatedColor)
            setTextColor(textColor)
            setOnClickListener {
                settings.isRecorderEnabled = !settings.isRecorderEnabled
                if (!settings.isRecorderEnabled) {
                    stopService(Intent(this@MainActivity, CallRecordingService::class.java).apply {
                        action = CallRecordingService.ACTION_STOP_RECORDING
                    })
                }
                showDashboardScreen()
            }
        }

        val sourceInfo = TextView(this).apply {
            text = "Sources: SIM Calls | WhatsApp Audio | WhatsApp Video (Audio Only)"
            textSize = 12f
            setTextColor(mutedColor)
            setPadding(0, 12, 0, 0)
        }

        statusCard.addView(recorderToggle)
        statusCard.addView(sourceInfo)

        val searchInput = EditText(this).apply {
            hint = "Search by name or number..."
            setText(currentSearchQuery)
            setBackgroundColor(cardColor)
            setTextColor(textColor)
            setHintTextColor(mutedColor)
            setPadding(24, 18, 24, 18)
        }

        val searchBtn = Button(this).apply {
            text = "Search"
            setBackgroundColor(elevatedColor)
            setTextColor(textColor)
            setOnClickListener {
                currentSearchQuery = searchInput.text.toString()
                showDashboardScreen()
            }
        }

        val filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val filters = listOf("ALL", "INCOMING", "OUTGOING", "FAVORITE")
        for (filterName in filters) {
            val btn = Button(this).apply {
                text = filterName
                textSize = 11f
                setBackgroundColor(if (currentFilter == filterName) accentColor else cardColor)
                setTextColor(textColor)
                setOnClickListener {
                    currentFilter = filterName
                    showDashboardScreen()
                }
            }
            val fParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 6
            }
            filterRow.addView(btn, fParams)
        }

        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cardColor)
            setPadding(24, 20, 24, 20)
        }

        val items = getFilteredRecordings()
        if (items.isEmpty()) {
            val emptyView = TextView(this).apply {
                text = "No call recordings yet.\nIncoming, outgoing, SIM, and WhatsApp audio recordings will appear here."
                textSize = 13f
                setTextColor(mutedColor)
                gravity = Gravity.CENTER
                setPadding(16, 24, 16, 24)
            }
            listContainer.addView(emptyView)
        } else {
            for (rec in items) {
                val row = TextView(this).apply {
                    text = "${rec.title} (${rec.phoneNumber}) • ${rec.callType.name} • ${rec.durationSeconds}s"
                    textSize = 14f
                    setTextColor(textColor)
                    setPadding(0, 10, 0, 10)
                    visibility = View.VISIBLE
                }
                listContainer.addView(row)
            }
        }

        root.addView(topBar)
        val cardParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 20 }
        root.addView(statusCard, cardParams)
        root.addView(searchInput, cardParams)
        val smallTop = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 10 }
        root.addView(searchBtn, smallTop)
        root.addView(filterRow, smallTop)
        root.addView(listContainer, cardParams)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(bgColor)
            addView(root)
        })
    }

    private fun getFilteredRecordings(): List<CallRecording> {
        val baseList = when (currentFilter) {
            "INCOMING" -> repository.getByCallType(CallRecording.CallType.INCOMING)
            "OUTGOING" -> repository.getByCallType(CallRecording.CallType.OUTGOING)
            "FAVORITE" -> repository.getFavorites()
            else -> repository.getAllRecordings()
        }
        val q = currentSearchQuery.trim().lowercase()
        if (q.isEmpty()) return baseList
        return baseList.filter {
            it.title.lowercase().contains(q) || it.phoneNumber.lowercase().contains(q)
        }
    }
}
