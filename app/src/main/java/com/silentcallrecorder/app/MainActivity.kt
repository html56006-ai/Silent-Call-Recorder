package com.silentcallrecorder.app

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val welcomeText = TextView(this).apply {
            text = "Silent Call Recorder\nLightweight Kotlin Foundation Ready"
            textSize = 18f
            setPadding(32, 32, 32, 32)
        }

        setContentView(welcomeText)
    }
}
