package com.example

import android.app.Application
import com.example.ai.ensureFirebaseInitialized

class CutFlowApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Initialize FirebaseApp early and safely; if google-services.json is absent in a
        // standalone build, this returns false without crashing so the Gemini API key fallback activates.
        ensureFirebaseInitialized(this)
    }
}
