package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.ai.configureAppCheck
import com.example.ai.ensureFirebaseInitialized
import com.example.ui.CutFlowApp
import com.example.ui.theme.CutFlowTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Initialize FirebaseApp safely and configure App Check before UI or ViewModels start
        ensureFirebaseInitialized(applicationContext)
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            CutFlowTheme {
                CutFlowApp()
            }
        }
    }
}
