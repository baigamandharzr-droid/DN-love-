package com.example.ai

import android.util.Log
import com.example.BuildConfig
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

private const val TAG = "TranscriptionPlanner"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class AiPlanOutput(
    val detectedLanguage: String,
    val transcriptionEngine: String,
    val recommendedMusicMood: MusicMood,
    val transcriptSegments: List<TranscriptSegment>,
    val brollCues: List<BrollCue>
)

class TranscriptionAndPlannerService {

    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    private val aiPlanSchema = Schema.obj(
        properties = mapOf(
            "detectedLanguage" to Schema.string(
                description = "Primary spoken language code: 'en', 'hi', or 'hi-en'"
            ),
            "recommendedMusicMood" to Schema.enumeration(
                values = listOf("LOFI_CHILL", "CINEMATIC_PULSE", "UPBEAT_CREATOR", "CORPORATE_MINIMAL"),
                description = "Best background music mood matching speech tone"
            ),
            "segments" to Schema.array(
                description = "Chronological spoken sentences with word timings",
                items = Schema.obj(
                    properties = mapOf(
                        "startMs" to Schema.integer(description = "Sentence start timestamp in source audio milliseconds"),
                        "endMs" to Schema.integer(description = "Sentence end timestamp in source audio milliseconds"),
                        "text" to Schema.string(description = "Accurate transcript in Hindi Devanagari or English"),
                        "language" to Schema.string(description = "'hi' or 'en'"),
                        "sentiment" to Schema.string(description = "Tone such as 'energetic', 'calm', 'informative', 'dramatic'"),
                        "emphasisPhrase" to Schema.string(description = "Short 1-3 word callout highlight"),
                        "words" to Schema.array(
                            description = "Word-level timestamps within the sentence",
                            items = Schema.obj(
                                properties = mapOf(
                                    "word" to Schema.string(),
                                    "startMs" to Schema.integer(),
                                    "endMs" to Schema.integer()
                                )
                            )
                        )
                    ),
                    optionalProperties = listOf("emphasisPhrase")
                )
            ),
            "brollCues" to Schema.array(
                description = "2 to 6 context-aware B-roll insertion cues aligned to key sentences",
                items = Schema.obj(
                    properties = mapOf(
                        "startMs" to Schema.integer(description = "Cue start timestamp in source audio milliseconds"),
                        "endMs" to Schema.integer(description = "Cue end timestamp in source audio milliseconds (2000-4500ms duration)"),
                        "searchQuery" to Schema.string(description = "2-4 English keywords for licensed stock media search"),
                        "aiImagePrompt" to Schema.string(description = "Cinematic visual description for AI B-roll image generation"),
                        "transitionType" to Schema.enumeration(
                            values = listOf("SMOOTH_CUT", "ZOOM_3D_PUSH", "PERSPECTIVE_TILT", "SLIDE_GLIDE", "CROSS_FLASH")
                        ),
                        "effectType" to Schema.enumeration(
                            values = listOf("NONE", "CINEMATIC_GLOW", "HIGH_CONTRAST", "FILM_VIGNETTE", "MOTION_CALLOUT")
                        ),
                        "sfxType" to Schema.enumeration(
                            values = listOf("NONE", "WHOOSH", "POP_SPARK", "RISER_HIT")
                        ),
                        "calloutText" to Schema.string(description = "Optional short 2-4 word animated motion graphic badge")
                    ),
                    optionalProperties = listOf("calloutText")
                )
            )
        )
    )

    private fun buildPlanConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = aiPlanSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryPlanModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildPlanConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackPlanModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildPlanConfig(ThinkingLevel.MINIMAL)
        )
    }

    fun isWhisperConfigured(): Boolean {
        val key = BuildConfig.OPENAI_API_KEY
        return key.isNotBlank() && !key.startsWith("MY_")
    }

    suspend fun transcribeAndPlan(
        wavFile: File?,
        sourceDurationMs: Long,
        speechSegments: List<SpeechSegment>,
        languageMode: LanguageMode,
        removeSilences: Boolean,
        brollMode: BrollMode
    ): AiPlanOutput = withContext(Dispatchers.IO) {
        if (wavFile == null || !wavFile.exists() || wavFile.length() <= 44L) {
            throw IllegalStateException(
                "No audible speech track found in the selected video. Please choose a video with spoken audio."
            )
        }

        // Optional OpenAI Whisper transcription when OPENAI_API_KEY is set via AI Studio Secrets
        var whisperJson: JSONObject? = null
        if (isWhisperConfigured()) {
            whisperJson = runCatching {
                callOpenAiWhisper(wavFile, languageMode)
            }.onFailure {
                Log.w(TAG, "OpenAI Whisper call failed, falling back to Firebase AI Logic audio transcription", it)
            }.getOrNull()
        }

        val audioBytes = wavFile.readBytes()
        val languageInstruction = when (languageMode) {
            LanguageMode.AUTO -> "Detect Hindi (Devanagari), English, or Hinglish automatically and preserve authentic words."
            LanguageMode.HINDI -> "Transcribe spoken speech accurately in Hindi (Devanagari script) or Hinglish where English terms are spoken."
            LanguageMode.ENGLISH -> "Transcribe spoken speech accurately in English."
        }
        val brollHint = if (brollMode == BrollMode.A_ROLL_ONLY) {
            "Return an empty brollCues array since B-roll is disabled."
        } else {
            "Generate 2 to 6 meaningful B-roll cues positioned over illustrative sentences (each 2200ms to 4200ms long) without overlapping."
        }

        val promptText = buildString {
            appendLine("You are an expert AI film editor analyzing a ${sourceDurationMs}ms spoken video.")
            appendLine(languageInstruction)
            appendLine(brollHint)
            appendLine("Keep timestamps strictly within 0..$sourceDurationMs milliseconds.")
            appendLine("Provide accurate word-level startMs/endMs timestamps inside every segment.")
            if (whisperJson != null) {
                appendLine("Use this Whisper transcript & word timestamps as the authoritative transcription, and enrich with semantic brollCues, transitions, effects, and music mood:")
                appendLine(whisperJson.toString().take(12_000))
            }
        }

        val jsonText = runWithFallback(primaryPlanModel, fallbackPlanModel) { model ->
            val requestContent = if (whisperJson != null) {
                content { text(promptText) }
            } else {
                content {
                    inlineData(audioBytes, "audio/wav")
                    text(promptText)
                }
            }
            val buffer = StringBuilder()
            model.generateContentStream(requestContent).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (jsonText.isBlank()) {
            throw IllegalStateException("AI returned an empty editing plan.")
        }

        val root = JSONObject(jsonText)
        val detectedLanguage = root.optString("detectedLanguage", languageMode.code)
        val moodStr = root.optString("recommendedMusicMood", "LOFI_CHILL")
        val mood = MusicMood.entries.firstOrNull { it.name == moodStr } ?: MusicMood.LOFI_CHILL

        val effectiveSegments = if (removeSilences && speechSegments.isNotEmpty()) {
            speechSegments
        } else {
            listOf(SpeechSegment(0L, sourceDurationMs, 0L, sourceDurationMs))
        }

        val parsedTranscripts = parseTranscriptSegments(
            array = root.optJSONArray("segments") ?: JSONArray(),
            sourceDurationMs = sourceDurationMs,
            effectiveSegments = effectiveSegments,
            defaultLanguage = detectedLanguage
        )

        val parsedCues = if (brollMode == BrollMode.A_ROLL_ONLY) {
            emptyList()
        } else {
            parseBrollCues(
                array = root.optJSONArray("brollCues") ?: JSONArray(),
                sourceDurationMs = sourceDurationMs,
                effectiveSegments = effectiveSegments
            )
        }

        AiPlanOutput(
            detectedLanguage = detectedLanguage,
            transcriptionEngine = if (whisperJson != null) "OpenAI Whisper + Gemini 4" else "Firebase AI (Gemini)",
            recommendedMusicMood = mood,
            transcriptSegments = parsedTranscripts,
            brollCues = parsedCues
        )
    }

    private fun callOpenAiWhisper(wavFile: File, languageMode: LanguageMode): JSONObject {
        val bodyBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                wavFile.name,
                wavFile.asRequestBody("audio/wav".toMediaType())
            )
            .addFormDataPart("model", "whisper-1")
            .addFormDataPart("response_format", "verbose_json")
            .addFormDataPart("timestamp_granularities[]", "word")
            .addFormDataPart("timestamp_granularities[]", "segment")

        if (languageMode != LanguageMode.AUTO) {
            bodyBuilder.addFormDataPart("language", languageMode.code)
        }

        val request = Request.Builder()
            .url("https://api.openai.com/v1/audio/transcriptions")
            .header("Authorization", "Bearer ${BuildConfig.OPENAI_API_KEY}")
            .post(bodyBuilder.build())
            .build()

        okHttp.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("Whisper HTTP ${response.code}: $raw")
            }
            return JSONObject(raw)
        }
    }

    private fun parseTranscriptSegments(
        array: JSONArray,
        sourceDurationMs: Long,
        effectiveSegments: List<SpeechSegment>,
        defaultLanguage: String
    ): List<TranscriptSegment> {
        val results = mutableListOf<TranscriptSegment>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val text = obj.optString("text").trim()
            if (text.isBlank()) continue
            val rawStart = obj.optLong("startMs", 0L).coerceIn(0L, sourceDurationMs)
            val rawEnd = obj.optLong("endMs", rawStart + 1500L).coerceIn(rawStart + 100L, sourceDurationMs)
            val editedStart = mapSourceMsToEditedMs(rawStart, effectiveSegments)
            val editedEnd = max(editedStart + 200L, mapSourceMsToEditedMs(rawEnd, effectiveSegments))

            val wordsJson = obj.optJSONArray("words") ?: JSONArray()
            val words = mutableListOf<SubtitleWord>()
            for (w in 0 until wordsJson.length()) {
                val wObj = wordsJson.optJSONObject(w) ?: continue
                val wordText = wObj.optString("word").trim()
                if (wordText.isBlank()) continue
                val ws = mapSourceMsToEditedMs(wObj.optLong("startMs", rawStart), effectiveSegments)
                val we = max(ws + 80L, mapSourceMsToEditedMs(wObj.optLong("endMs", ws + 250L), effectiveSegments))
                words.add(SubtitleWord(wordText, ws, we))
            }

            // If model omitted individual words, interpolate evenly across spoken tokens
            val finalWords = if (words.isNotEmpty()) {
                words
            } else {
                val tokens = text.split(Regex("\\s+")).filter { it.isNotBlank() }
                val span = max(200L, editedEnd - editedStart)
                val step = span / max(1, tokens.size)
                tokens.mapIndexed { idx, tok ->
                    SubtitleWord(
                        text = tok,
                        startMs = editedStart + idx * step,
                        endMs = editedStart + (idx + 1) * step
                    )
                }
            }

            results.add(
                TranscriptSegment(
                    id = "seg_$i",
                    text = text,
                    language = obj.optString("language", defaultLanguage),
                    sourceStartMs = rawStart,
                    sourceEndMs = rawEnd,
                    editedStartMs = editedStart,
                    editedEndMs = editedEnd,
                    words = finalWords,
                    sentiment = obj.optString("sentiment", "informative"),
                    emphasisPhrase = obj.optString("emphasisPhrase", "")
                )
            )
        }
        return results
    }

    private fun parseBrollCues(
        array: JSONArray,
        sourceDurationMs: Long,
        effectiveSegments: List<SpeechSegment>
    ): List<BrollCue> {
        val editedTotal = effectiveSegments.lastOrNull()?.editedEndMs ?: sourceDurationMs
        val cues = mutableListOf<BrollCue>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val rawStart = obj.optLong("startMs", 0L).coerceIn(0L, sourceDurationMs)
            val rawEnd = obj.optLong("endMs", rawStart + 2800L).coerceIn(rawStart + 800L, sourceDurationMs)
            val eStart = mapSourceMsToEditedMs(rawStart, effectiveSegments)
            val eEnd = min(editedTotal, max(eStart + 1800L, mapSourceMsToEditedMs(rawEnd, effectiveSegments)))
            if (eEnd - eStart < 1200L || eStart >= editedTotal - 500L) continue
            // Ensure cues do not overlap with previous cue
            if (cues.isNotEmpty() && eStart < cues.last().editedEndMs + 400L) continue

            val trans = TransitionType.entries.firstOrNull {
                it.name == obj.optString("transitionType")
            } ?: TransitionType.ZOOM_3D_PUSH
            val effect = VisualEffectType.entries.firstOrNull {
                it.name == obj.optString("effectType")
            } ?: VisualEffectType.CINEMATIC_GLOW
            val sfx = SoundEffectType.entries.firstOrNull {
                it.name == obj.optString("sfxType")
            } ?: SoundEffectType.WHOOSH

            cues.add(
                BrollCue(
                    id = "cue_$i",
                    editedStartMs = eStart,
                    editedEndMs = eEnd,
                    searchQuery = obj.optString("searchQuery", "cinematic background").ifBlank { "technology workspace" },
                    aiImagePrompt = obj.optString("aiImagePrompt", "Cinematic ultra-detailed editorial visual"),
                    transitionType = trans,
                    effectType = effect,
                    sfxType = sfx,
                    calloutText = obj.optString("calloutText").takeIf { it.isNotBlank() }
                )
            )
        }
        return cues
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    companion object {
        fun mapSourceMsToEditedMs(sourceMs: Long, segments: List<SpeechSegment>): Long {
            if (segments.isEmpty()) return sourceMs
            for (seg in segments) {
                if (sourceMs <= seg.sourceStartMs) {
                    return seg.editedStartMs
                }
                if (sourceMs in seg.sourceStartMs..seg.sourceEndMs) {
                    return seg.editedStartMs + (sourceMs - seg.sourceStartMs)
                }
            }
            return segments.last().editedEndMs
        }
    }
}
