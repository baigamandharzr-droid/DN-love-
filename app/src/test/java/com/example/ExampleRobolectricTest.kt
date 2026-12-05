package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AudioAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context matches CutFlow`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("CutFlow", appName)
    }

    @Test
    fun `silence detector trims long pauses while keeping speech intact`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val analyzer = AudioAnalyzer(context)

        // 50ms windows: 1s speech (-14dB), 1.5s silence (-60dB), 1s speech (-12dB)
        val windows = buildList {
            repeat(20) { add(-14f) }
            repeat(30) { add(-60f) }
            repeat(20) { add(-12f) }
        }

        val segments = analyzer.detectSpeechSegments(
            windowDbValues = windows,
            windowMs = 50L,
            totalDurationMs = 3500L,
            thresholdDb = -36f,
            minSilenceMs = 650L,
            paddingMs = 100L
        )

        assertEquals(2, segments.size)
        assertTrue(segments[0].sourceStartMs == 0L)
        assertTrue(segments[1].editedEndMs < 3500L)
    }

    @Test
    fun `ensureFirebaseInitialized handles missing config safely without crashing`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Should return boolean cleanly and never throw IllegalStateException
        com.example.ai.ensureFirebaseInitialized(context)
    }
}
