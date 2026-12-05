package com.example.media

import com.example.ai.BrollCue
import com.example.ai.MusicMood
import com.example.ai.SoundEffectType
import com.example.ai.SpeechSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Generates 100% royalty-free, copyright-safe background music & SFX locally via DSP synthesis.
 * Mixes ducked background music and transition sound effects aligned to the edited timeline.
 */
object SynthesizedAudioLibrary {

    private const val SAMPLE_RATE = 44100

    suspend fun buildMixedBackgroundTrack(
        outFile: File,
        totalDurationMs: Long,
        mood: MusicMood,
        musicVolume: Float,
        brollCues: List<BrollCue>,
        speechSegments: List<SpeechSegment>
    ): File? = withContext(Dispatchers.IO) {
        if (totalDurationMs <= 0L) return@withContext null
        val hasAnySfx = brollCues.any { it.sfxType != SoundEffectType.NONE }
        if (mood == MusicMood.NONE && !hasAnySfx) return@withContext null

        val totalSamples = ((totalDurationMs * SAMPLE_RATE) / 1000L).toInt().coerceAtLeast(1)
        val mixBuffer = FloatArray(totalSamples)

        if (mood != MusicMood.NONE) {
            synthesizeMusicTrackInto(
                buffer = mixBuffer,
                mood = mood,
                baseGain = musicVolume.coerceIn(0f, 0.8f),
                speechSegments = speechSegments,
                brollCues = brollCues
            )
        }

        // Overlay transition sound effects at exact B-roll cue start timestamps
        for (cue in brollCues) {
            if (cue.sfxType != SoundEffectType.NONE) {
                val startSample = ((cue.editedStartMs * SAMPLE_RATE) / 1000L).toInt()
                mixSfxInto(mixBuffer, startSample, cue.sfxType)
            }
        }

        writeMonoWav(outFile, mixBuffer)
        outFile
    }

    private fun synthesizeMusicTrackInto(
        buffer: FloatArray,
        mood: MusicMood,
        baseGain: Float,
        speechSegments: List<SpeechSegment>,
        brollCues: List<BrollCue>
    ) {
        val chords: List<FloatArray> = when (mood) {
            MusicMood.LOFI_CHILL -> listOf(
                floatArrayOf(174.61f, 220.00f, 261.63f, 329.63f), // Fmaj7
                floatArrayOf(164.81f, 196.00f, 246.94f, 293.66f), // Em7
                floatArrayOf(146.83f, 174.61f, 220.00f, 261.63f), // Dm7
                floatArrayOf(130.81f, 164.81f, 196.00f, 246.94f)  // Cmaj7
            )
            MusicMood.CINEMATIC_PULSE -> listOf(
                floatArrayOf(110.00f, 164.81f, 220.00f, 329.63f), // Am
                floatArrayOf(87.31f, 130.81f, 174.61f, 261.63f),  // F
                floatArrayOf(130.81f, 196.00f, 261.63f, 392.00f), // C
                floatArrayOf(98.00f, 146.83f, 196.00f, 293.66f)   // G
            )
            MusicMood.UPBEAT_CREATOR -> listOf(
                floatArrayOf(261.63f, 329.63f, 392.00f, 493.88f), // Cmaj7
                floatArrayOf(220.00f, 261.63f, 329.63f, 392.00f), // Am7
                floatArrayOf(174.61f, 220.00f, 261.63f, 349.23f), // Fmaj7
                floatArrayOf(196.00f, 246.94f, 293.66f, 392.00f)  // G
            )
            MusicMood.CORPORATE_MINIMAL -> listOf(
                floatArrayOf(196.00f, 293.66f, 392.00f, 493.88f),
                floatArrayOf(164.81f, 246.94f, 329.63f, 440.00f),
                floatArrayOf(174.61f, 261.63f, 349.23f, 440.00f),
                floatArrayOf(196.00f, 293.66f, 392.00f, 493.88f)
            )
            MusicMood.NONE -> return
        }

        val barDurationSec = if (mood.bpm > 0) (60.0 / mood.bpm) * 4.0 else 2.5
        val barSamples = (barDurationSec * SAMPLE_RATE).toInt().coerceAtLeast(SAMPLE_RATE)
        val beatSamples = (barSamples / 4).coerceAtLeast(1)

        // Precompute B-roll lift windows where music can subtly swell (+35% gain)
        val brollRanges = brollCues.map { it.editedStartMs..it.editedEndMs }
        val hasSpeech = speechSegments.isNotEmpty()

        for (i in buffer.indices) {
            val chordIdx = (i / barSamples) % chords.size
            val barPos = (i % barSamples).toFloat() / barSamples
            val beatPos = (i % beatSamples).toFloat() / beatSamples
            val t = i.toDouble() / SAMPLE_RATE

            // Soft pad envelope across each bar
            val barEnv = sin(PI * barPos).toFloat().coerceIn(0.15f, 1f)
            val notes = chords[chordIdx]
            var sampleVal = 0f

            for (nIdx in notes.indices) {
                val freq = notes[nIdx].toDouble()
                val harmonic = sin(2.0 * PI * freq * t) * 0.65 + sin(4.0 * PI * freq * t) * 0.15
                sampleVal += harmonic.toFloat()
            }
            sampleVal /= notes.size

            // Gentle rhythmic pulse for upbeat/cinematic moods
            val pulse = when (mood) {
                MusicMood.UPBEAT_CREATOR -> {
                    val pluckEnv = exp(-beatPos * 6.5)
                    val arpeggioFreq = notes[((i / beatSamples) % notes.size)].toDouble() * 2.0
                    (sin(2.0 * PI * arpeggioFreq * t) * pluckEnv * 0.35).toFloat()
                }
                MusicMood.CINEMATIC_PULSE -> {
                    val subEnv = exp(-beatPos * 4.0)
                    (sin(2.0 * PI * (notes[0] * 0.5) * t) * subEnv * 0.4).toFloat()
                }
                else -> 0f
            }

            // Auto-ducking: keep music gentle under speech, swell slightly during B-roll showcase
            val ms = (i * 1000L) / SAMPLE_RATE
            val inBroll = brollRanges.any { ms in it }
            val duckFactor = when {
                inBroll -> 1.25f
                hasSpeech -> 0.72f
                else -> 1.0f
            }

            // Fade in & fade out over 600ms
            val fadeSamples = (SAMPLE_RATE * 0.6f).toInt()
            val edgeFade = when {
                i < fadeSamples -> i.toFloat() / fadeSamples
                i > buffer.size - fadeSamples -> (buffer.size - i).toFloat() / fadeSamples
                else -> 1f
            }.coerceIn(0f, 1f)

            buffer[i] += (sampleVal * barEnv + pulse) * baseGain * duckFactor * edgeFade
        }
    }

    private fun mixSfxInto(buffer: FloatArray, startSample: Int, sfxType: SoundEffectType) {
        val rand = Random(42)
        val durationSamples = when (sfxType) {
            SoundEffectType.WHOOSH -> (SAMPLE_RATE * 0.42f).toInt()
            SoundEffectType.POP_SPARK -> (SAMPLE_RATE * 0.22f).toInt()
            SoundEffectType.RISER_HIT -> (SAMPLE_RATE * 0.55f).toInt()
            SoundEffectType.NONE -> return
        }

        for (offset in 0 until durationSamples) {
            val idx = startSample + offset
            if (idx !in buffer.indices) break
            val progress = offset.toFloat() / durationSamples
            val t = offset.toDouble() / SAMPLE_RATE

            val sfxSample = when (sfxType) {
                SoundEffectType.WHOOSH -> {
                    val env = sin(PI * progress).toFloat()
                    val noise = (rand.nextFloat() * 2f - 1f) * 0.32f
                    val sweepFreq = 160.0 + 620.0 * sin(PI * progress)
                    val tone = sin(2.0 * PI * sweepFreq * t).toFloat() * 0.12f
                    (noise + tone) * env * 0.55f
                }
                SoundEffectType.POP_SPARK -> {
                    val env = exp(-progress * 14.0).toFloat()
                    val freq = 880.0 - 460.0 * progress
                    sin(2.0 * PI * freq * t).toFloat() * env * 0.45f
                }
                SoundEffectType.RISER_HIT -> {
                    val env = if (progress < 0.75f) progress / 0.75f else exp(-(progress - 0.75f) * 16f)
                    val freq = 110.0 + 440.0 * progress * progress
                    (sin(2.0 * PI * freq * t).toFloat() * 0.4f) * env.toFloat()
                }
                SoundEffectType.NONE -> 0f
            }

            buffer[idx] = (buffer[idx] + sfxSample).coerceIn(-0.95f, 0.95f)
        }
    }

    private fun writeMonoWav(outFile: File, floatSamples: FloatArray) {
        outFile.parentFile?.mkdirs()
        val dataLen = floatSamples.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(dataLen + 36)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(SAMPLE_RATE)
            putInt(SAMPLE_RATE * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataLen)
        }.array()

        val pcmBytes = ByteArray(dataLen)
        for (i in floatSamples.indices) {
            val clamped = max(-1f, min(1f, floatSamples[i]))
            val s = (clamped * 32767f).toInt().toShort()
            pcmBytes[i * 2] = (s.toInt() and 0xFF).toByte()
            pcmBytes[i * 2 + 1] = ((s.toInt() shr 8) and 0xFF).toByte()
        }

        FileOutputStream(outFile).use { fos ->
            fos.write(header)
            fos.write(pcmBytes)
        }
    }
}
