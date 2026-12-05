package com.example

import com.example.ai.BrollCue
import com.example.ai.MusicMood
import com.example.ai.SoundEffectType
import com.example.ai.SpeechSegment
import com.example.ai.TranscriptionAndPlannerService
import com.example.media.SynthesizedAudioLibrary
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExampleUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun sourceTimestampMapsAccuratelyAcrossSilenceCuts() {
        val segments = listOf(
            SpeechSegment(sourceStartMs = 1000L, sourceEndMs = 4000L, editedStartMs = 0L, editedEndMs = 3000L),
            SpeechSegment(sourceStartMs = 6000L, sourceEndMs = 9000L, editedStartMs = 3000L, editedEndMs = 6000L)
        )

        assertEquals(0L, TranscriptionAndPlannerService.mapSourceMsToEditedMs(500L, segments))
        assertEquals(1500L, TranscriptionAndPlannerService.mapSourceMsToEditedMs(2500L, segments))
        assertEquals(3000L, TranscriptionAndPlannerService.mapSourceMsToEditedMs(5000L, segments))
        assertEquals(4200L, TranscriptionAndPlannerService.mapSourceMsToEditedMs(7200L, segments))
    }

    @Test
    fun synthesizedBackgroundAudioGeneratesValidWavFile() = runTest {
        val outFile = tempFolder.newFile("test_bgm.wav")
        val result = SynthesizedAudioLibrary.buildMixedBackgroundTrack(
            outFile = outFile,
            totalDurationMs = 2000L,
            mood = MusicMood.LOFI_CHILL,
            musicVolume = 0.18f,
            brollCues = listOf(
                BrollCue(
                    id = "c1",
                    editedStartMs = 500L,
                    editedEndMs = 1500L,
                    searchQuery = "city",
                    aiImagePrompt = "city skyline",
                    sfxType = SoundEffectType.WHOOSH
                )
            ),
            speechSegments = listOf(
                SpeechSegment(0L, 2000L, 0L, 2000L)
            )
        )

        assertTrue(result != null && result.exists())
        // 44-byte WAV header + 2 seconds * 44100 Hz * 2 bytes
        assertEquals(44L + 2L * 44100L * 2L, result!!.length())
    }
}
