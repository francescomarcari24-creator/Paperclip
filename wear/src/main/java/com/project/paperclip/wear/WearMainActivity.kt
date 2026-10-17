package com.project.paperclip.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.project.paperclip.wear.ui.PaperclipWearApp

class WearMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val phoneClient = PhoneClient(applicationContext)
        val settings = WearSettings(applicationContext)
        setContent {
            PaperclipWearApp(phoneClient, settings)
        }
    }
}
