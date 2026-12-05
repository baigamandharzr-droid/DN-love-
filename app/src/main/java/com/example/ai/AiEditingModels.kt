package com.example.ai

import com.squareup.moshi.JsonClass

enum class LanguageMode(val label: String, val code: String) {
    AUTO("Auto (Hindi + English)", "auto"),
    HINDI("Hindi (हिन्दी)", "hi"),
    ENGLISH("English", "en")
}

enum class BrollMode(val label: String, val description: String) {
    HYBRID("Hybrid (Stock + AI)", "Mixes licensed stock media with custom AI visuals"),
    STOCK_ONLY("Licensed Stock Only", "Wikimedia Commons & Pexels CC/royalty-free media"),
    AI_VISUALS("AI Visuals (Nano Banana)", "Custom Gemini-generated B-roll scenes"),
    A_ROLL_ONLY("A-Roll Cut Only", "Fast silence removal & subtitles without B-roll")
}

enum class SubtitleStyle(val label: String, val previewSample: String) {
    KINETIC_POP("Kinetic Pop", "BOLD WORD POP"),
    CINEMA_CLEAN("Cinema Clean", "Clean Bottom Serif"),
    CREATOR_BOX("Creator Pill", "Highlight Pill Box"),
    SAFFRON_TEAL("Desi Neon", "Hindi + EN Glow")
}

enum class MusicMood(val label: String, val bpm: Int) {
    NONE("No Music", 0),
    LOFI_CHILL("Lo-Fi Chill Pad", 82),
    CINEMATIC_PULSE("Cinematic Pulse", 96),
    UPBEAT_CREATOR("Upbeat Creator", 112),
    CORPORATE_MINIMAL("Clean Tech Minimal", 100)
}

enum class ExportResolution(val label: String, val heightPx: Int, val bitrateBps: Int) {
    RES_720P("720p HD", 720, 5_000_000),
    RES_1080P("1080p Full HD", 1080, 10_000_000),
    RES_4K("4K Ultra HD", 2160, 28_000_000)
}

enum class TransitionType(val label: String) {
    SMOOTH_CUT("Smooth Cut"),
    ZOOM_3D_PUSH("3D Zoom Push"),
    PERSPECTIVE_TILT("3D Tilt Glide"),
    SLIDE_GLIDE("Slide Wipe"),
    CROSS_FLASH("Cinema Flash")
}

enum class VisualEffectType(val label: String) {
    NONE("Natural"),
    CINEMATIC_GLOW("Cinema Glow"),
    HIGH_CONTRAST("Punchy Contrast"),
    FILM_VIGNETTE("Studio Vignette"),
    MOTION_CALLOUT("Kinetic Callout")
}

enum class SoundEffectType(val label: String) {
    NONE("None"),
    WHOOSH("Whoosh"),
    POP_SPARK("Pop Spark"),
    RISER_HIT("Cinema Riser")
}

enum class BrollSourceType {
    STOCK_VIDEO,
    STOCK_IMAGE,
    AI_GENERATED
}

@JsonClass(generateAdapter = true)
data class SpeechSegment(
    val sourceStartMs: Long,
    val sourceEndMs: Long,
    val editedStartMs: Long,
    val editedEndMs: Long
)

@JsonClass(generateAdapter = true)
data class SubtitleWord(
    val text: String,
    val startMs: Long,
    val endMs: Long
)

@JsonClass(generateAdapter = true)
data class TranscriptSegment(
    val id: String,
    val text: String,
    val language: String,
    val sourceStartMs: Long,
    val sourceEndMs: Long,
    val editedStartMs: Long,
    val editedEndMs: Long,
    val words: List<SubtitleWord>,
    val sentiment: String = "neutral",
    val emphasisPhrase: String = ""
)

@JsonClass(generateAdapter = true)
data class BrollCue(
    val id: String,
    val editedStartMs: Long,
    val editedEndMs: Long,
    val searchQuery: String,
    val aiImagePrompt: String,
    val transitionType: TransitionType = TransitionType.ZOOM_3D_PUSH,
    val effectType: VisualEffectType = VisualEffectType.CINEMATIC_GLOW,
    val sfxType: SoundEffectType = SoundEffectType.WHOOSH,
    val sourceType: BrollSourceType = BrollSourceType.STOCK_IMAGE,
    val localMediaPath: String? = null,
    val attribution: String? = null,
    val calloutText: String? = null
)

@JsonClass(generateAdapter = true)
data class EditingTimelinePlan(
    val sourceDurationMs: Long,
    val editedDurationMs: Long,
    val silenceSavedMs: Long,
    val videoWidth: Int,
    val videoHeight: Int,
    val detectedLanguage: String,
    val transcriptionEngine: String,
    val speechSegments: List<SpeechSegment>,
    val transcriptSegments: List<TranscriptSegment>,
    val brollCues: List<BrollCue>,
    val waveformSamples: List<Float>,
    val removeSilencesEnabled: Boolean = true,
    val subtitlesEnabled: Boolean = true,
    val subtitleStyle: SubtitleStyle = SubtitleStyle.KINETIC_POP,
    val musicMood: MusicMood = MusicMood.LOFI_CHILL,
    val musicVolumeFraction: Float = 0.18f,
    val brollMode: BrollMode = BrollMode.HYBRID,
    val targetResolution: ExportResolution = ExportResolution.RES_1080P
)

sealed interface PipelineProgressState {
    data object Idle : PipelineProgressState
    data class Running(
        val stageIndex: Int,
        val totalStages: Int,
        val stageTitle: String,
        val stageDetail: String,
        val fraction: Float
    ) : PipelineProgressState
    data class Completed(val projectId: String) : PipelineProgressState
    data class Failed(val message: String, val stageTitle: String) : PipelineProgressState
}
