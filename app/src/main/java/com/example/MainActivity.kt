package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.ai.configureAppCheck
import com.example.ui.CutFlowApp
import com.example.ui.theme.CutFlowTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check before Compose UI or ViewModels initialize
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            CutFlowTheme {
                CutFlowApp()
            }
        }
    }
}
