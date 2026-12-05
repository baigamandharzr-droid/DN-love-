package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.ai.AudioAnalyzer
import com.example.ai.BrollCue
import com.example.ai.BrollMediaService
import com.example.ai.BrollMode
import com.example.ai.EditingTimelinePlan
import com.example.ai.ExportResolution
import com.example.ai.LanguageMode
import com.example.ai.MusicMood
import com.example.ai.PipelineProgressState
import com.example.ai.SubtitleStyle
import com.example.ai.TranscriptionAndPlannerService
import com.example.ai.ensureFirebaseInitialized
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class ProjectRepository(private val context: Context) {

    private val dao = CutFlowDatabase.getInstance(context).projectDao()
    private val audioAnalyzer = AudioAnalyzer(context)
    private val plannerService = TranscriptionAndPlannerService(context)
    private val brollService = BrollMediaService(context)

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()
    private val timelineAdapter = moshi.adapter(EditingTimelinePlan::class.java)

    val allProjects: Flow<List<VideoProject>> = dao.observeAllProjects().map { list ->
        list.map { it.toDomain() }
    }

    val folders: Flow<List<FolderEntity>> = dao.observeFolders()

    fun observeProject(projectId: String): Flow<VideoProject?> =
        dao.observeProjectById(projectId).map { it?.toDomain() }

    suspend fun ensureDefaultFolders() {
        val defaults = listOf(
            FolderEntity("reels", "Reels & Shorts", 1L),
            FolderEntity("vlogs", "Hindi & EN Vlogs", 2L),
            FolderEntity("explainers", "Explainers", 3L)
        )
        defaults.forEach { dao.insertFolder(it) }
    }

    suspend fun createFolder(name: String) {
        val clean = name.trim()
        if (clean.isBlank()) return
        dao.insertFolder(FolderEntity(id = UUID.randomUUID().toString(), name = clean))
    }

    suspend fun importVideoToProject(
        videoUri: Uri,
        folderId: String = "reels"
    ): VideoProject = withContext(Dispatchers.IO) {
        ensureDefaultFolders()
        val projectId = UUID.randomUUID().toString().take(12)
        val projectDir = File(context.filesDir, "projects/$projectId").apply { mkdirs() }
        val localSourceFile = File(projectDir, "source.mp4")

        context.contentResolver.openInputStream(videoUri)?.use { input ->
            FileOutputStream(localSourceFile).use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Could not read selected video file.")

        val displayTitle = queryDisplayName(videoUri)
            ?.substringBeforeLast('.')
            ?.takeIf { it.isNotBlank() }
            ?: "Studio Edit ${projectId.take(4).uppercase()}"

        val thumbFile = File(projectDir, "thumb.jpg")
        var durationMs = 0L
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(localSourceFile.absolutePath)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val frame = retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (frame != null) {
                FileOutputStream(thumbFile).use { out ->
                    frame.compress(Bitmap.CompressFormat.JPEG, 85, out)
                }
            }
        } finally {
            runCatching { retriever.release() }
        }

        val entity = ProjectEntity(
            id = projectId,
            title = displayTitle,
            folderId = folderId,
            sourceVideoPath = localSourceFile.absolutePath,
            thumbnailPath = if (thumbFile.exists()) thumbFile.absolutePath else null,
            status = ProjectStatus.IMPORTED.name,
            sourceDurationMs = durationMs,
            editedDurationMs = durationMs
        )
        dao.insertProject(entity)
        entity.toDomain()
    }

    fun runAutoEditPipeline(
        projectId: String,
        languageMode: LanguageMode,
        brollMode: BrollMode,
        subtitleStyle: SubtitleStyle,
        musicMood: MusicMood,
        removeSilences: Boolean,
        targetResolution: ExportResolution
    ): Flow<PipelineProgressState> = flow {
        val existing = dao.getProjectById(projectId)
            ?: throw IllegalStateException("Project not found.")
        val sourceFile = File(existing.sourceVideoPath)
        if (!sourceFile.exists()) {
            throw IllegalStateException("Source video file is missing from project storage.")
        }
        val projectDir = sourceFile.parentFile ?: File(context.filesDir, "projects/$projectId")
        val wavFile = File(projectDir, "extracted_audio.wav")

        // Stage 1: Audio extraction & Silence/Pause detection
        emit(
            PipelineProgressState.Running(
                stageIndex = 1,
                totalStages = 5,
                stageTitle = "Analyzing Voice & Pauses",
                stageDetail = "Decoding PCM audio and trimming long silences while keeping speech intact...",
                fraction = 0.16f
            )
        )
        val audioResult = audioAnalyzer.analyzeAndExtractAudio(
            videoUri = Uri.fromFile(sourceFile),
            outputWavFile = wavFile
        )

        // Stage 2: Hindi / English Speech Transcription & Scene Planning
        emit(
            PipelineProgressState.Running(
                stageIndex = 2,
                totalStages = 5,
                stageTitle = "Transcribing & Understanding",
                stageDetail = if (plannerService.isWhisperConfigured()) {
                    "Running OpenAI Whisper + Gemini semantic scene analysis..."
                } else {
                    "Transcribing Hindi/English speech and planning B-roll with Gemini..."
                },
                fraction = 0.42f
            )
        )
        val aiPlan = plannerService.transcribeAndPlan(
            wavFile = audioResult.wavFile,
            sourceDurationMs = audioResult.sourceDurationMs,
            speechSegments = audioResult.speechSegments,
            languageMode = languageMode,
            removeSilences = removeSilences,
            brollMode = brollMode
        )

        // Stage 3: Licensed Stock B-Roll & AI Visual Generation
        emit(
            PipelineProgressState.Running(
                stageIndex = 3,
                totalStages = 5,
                stageTitle = "Sourcing B-Roll & AI Visuals",
                stageDetail = when (brollMode) {
                    BrollMode.A_ROLL_ONLY -> "Skipping B-roll per A-roll-only setting..."
                    BrollMode.AI_VISUALS -> "Generating custom Nano Banana B-roll scenes..."
                    BrollMode.STOCK_ONLY -> "Fetching licensed CC0/Pexels stock media..."
                    BrollMode.HYBRID -> "Fetching stock B-roll and generating AI visuals..."
                },
                fraction = 0.68f
            )
        )
        val isPortrait = audioResult.videoHeight >= audioResult.videoWidth
        val (resolvedCues, warningNote) = brollService.populateBrollAssets(
            cues = aiPlan.brollCues,
            mode = brollMode,
            projectBrollDir = File(projectDir, "broll"),
            isPortraitVideo = isPortrait
        )

        // Stage 4: Timeline, 3D Transitions & Audio Ducking
        emit(
            PipelineProgressState.Running(
                stageIndex = 4,
                totalStages = 5,
                stageTitle = "Building 3D Timeline & Audio Mix",
                stageDetail = "Syncing subtitles, 3D transitions, SFX, and ducked background music...",
                fraction = 0.88f
            )
        )
        val editedDurationMs = if (removeSilences && audioResult.speechSegments.isNotEmpty()) {
            audioResult.speechSegments.last().editedEndMs
        } else {
            audioResult.sourceDurationMs
        }
        val effectiveSilenceSaved = if (removeSilences) audioResult.silenceSavedMs else 0L
        val chosenMood = if (musicMood == MusicMood.NONE) MusicMood.NONE else aiPlan.recommendedMusicMood

        val timelinePlan = EditingTimelinePlan(
            sourceDurationMs = audioResult.sourceDurationMs,
            editedDurationMs = editedDurationMs,
            silenceSavedMs = effectiveSilenceSaved,
            videoWidth = audioResult.videoWidth,
            videoHeight = audioResult.videoHeight,
            detectedLanguage = aiPlan.detectedLanguage,
            transcriptionEngine = aiPlan.transcriptionEngine,
            speechSegments = audioResult.speechSegments,
            transcriptSegments = aiPlan.transcriptSegments,
            brollCues = resolvedCues,
            waveformSamples = audioResult.waveformSamples,
            removeSilencesEnabled = removeSilences,
            subtitlesEnabled = true,
            subtitleStyle = subtitleStyle,
            musicMood = chosenMood,
            musicVolumeFraction = 0.18f,
            brollMode = brollMode,
            targetResolution = targetResolution
        )

        // Stage 5: Save Project
        emit(
            PipelineProgressState.Running(
                stageIndex = 5,
                totalStages = 5,
                stageTitle = "Finalizing Studio Timeline",
                stageDetail = "Saving project edits to CutFlow library...",
                fraction = 0.96f
            )
        )
        val updatedEntity = existing.copy(
            status = ProjectStatus.AI_EDITED.name,
            sourceDurationMs = audioResult.sourceDurationMs,
            editedDurationMs = editedDurationMs,
            silenceSavedMs = effectiveSilenceSaved,
            detectedLanguage = aiPlan.detectedLanguage,
            transcriptionEngine = aiPlan.transcriptionEngine,
            timelineJson = timelineAdapter.toJson(timelinePlan),
            warningMessage = warningNote,
            updatedAtMs = System.currentTimeMillis()
        )
        dao.updateProject(updatedEntity)
        emit(PipelineProgressState.Completed(projectId))
    }

    suspend fun updateTimelinePlan(projectId: String, updatedPlan: EditingTimelinePlan) {
        val existing = dao.getProjectById(projectId) ?: return
        val editedDuration = if (updatedPlan.removeSilencesEnabled && updatedPlan.speechSegments.isNotEmpty()) {
            updatedPlan.speechSegments.last().editedEndMs
        } else {
            updatedPlan.sourceDurationMs
        }
        val silenceSaved = if (updatedPlan.removeSilencesEnabled) updatedPlan.silenceSavedMs else 0L
        val normalizedPlan = updatedPlan.copy(editedDurationMs = editedDuration)
        dao.updateProject(
            existing.copy(
                editedDurationMs = editedDuration,
                silenceSavedMs = silenceSaved,
                timelineJson = timelineAdapter.toJson(normalizedPlan),
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun regenerateAiVisualForCue(projectId: String, cueId: String): VideoProject? {
        val existing = dao.getProjectById(projectId)?.toDomain() ?: return null
        val plan = existing.timelinePlan ?: return existing
        val cue = plan.brollCues.firstOrNull { it.id == cueId } ?: return existing
        val projectDir = File(existing.sourceVideoPath).parentFile ?: File(context.filesDir, "projects/$projectId")
        val updatedCue: BrollCue = brollService.generateSingleAiVisualForCue(
            cue = cue,
            projectBrollDir = File(projectDir, "broll"),
            isPortraitVideo = plan.videoHeight >= plan.videoWidth
        )
        val updatedPlan = plan.copy(
            brollCues = plan.brollCues.map { if (it.id == cueId) updatedCue else it }
        )
        updateTimelinePlan(projectId, updatedPlan)
        return dao.getProjectById(projectId)?.toDomain()
    }

    suspend fun markExported(projectId: String, exportedPath: String, galleryUri: Uri?) {
        val existing = dao.getProjectById(projectId) ?: return
        dao.updateProject(
            existing.copy(
                exportedVideoPath = exportedPath,
                galleryUriString = galleryUri?.toString(),
                status = ProjectStatus.EXPORTED.name,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun renameProject(projectId: String, newTitle: String) {
        val existing = dao.getProjectById(projectId) ?: return
        if (newTitle.isBlank()) return
        dao.updateProject(
            existing.copy(title = newTitle.trim(), updatedAtMs = System.currentTimeMillis())
        )
    }

    suspend fun moveProjectToFolder(projectId: String, folderId: String) {
        val existing = dao.getProjectById(projectId) ?: return
        dao.updateProject(
            existing.copy(folderId = folderId, updatedAtMs = System.currentTimeMillis())
        )
    }

    suspend fun toggleFavorite(projectId: String) {
        val existing = dao.getProjectById(projectId) ?: return
        dao.updateProject(
            existing.copy(isFavorite = !existing.isFavorite, updatedAtMs = System.currentTimeMillis())
        )
    }

    suspend fun deleteProject(projectId: String) = withContext(Dispatchers.IO) {
        val existing = dao.getProjectById(projectId)
        dao.deleteProjectById(projectId)
        if (existing != null) {
            File(context.filesDir, "projects/$projectId").deleteRecursively()
        }
    }

    fun isFirebaseReady(): Boolean = ensureFirebaseInitialized(context)
    fun isGeminiKeyConfigured(): Boolean = plannerService.isGeminiApiKeyConfigured()
    fun isWhisperConfigured(): Boolean = plannerService.isWhisperConfigured()
    fun isPexelsConfigured(): Boolean = brollService.isPexelsConfigured()

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    private fun ProjectEntity.toDomain(): VideoProject {
        val parsedPlan = timelineJson?.let { json ->
            runCatching { timelineAdapter.fromJson(json) }.getOrNull()
        }
        return VideoProject(
            id = id,
            title = title,
            folderId = folderId,
            sourceVideoPath = sourceVideoPath,
            exportedVideoPath = exportedVideoPath,
            galleryUriString = galleryUriString,
            thumbnailPath = thumbnailPath,
            status = ProjectStatus.entries.firstOrNull { it.name == status } ?: ProjectStatus.IMPORTED,
            sourceDurationMs = sourceDurationMs,
            editedDurationMs = editedDurationMs,
            silenceSavedMs = silenceSavedMs,
            detectedLanguage = detectedLanguage,
            transcriptionEngine = transcriptionEngine,
            isFavorite = isFavorite,
            timelinePlan = parsedPlan,
            warningMessage = warningMessage,
            createdAtMs = createdAtMs,
            updatedAtMs = updatedAtMs
        )
    }
}
