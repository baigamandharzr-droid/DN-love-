package com.example.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.example.ai.BrollMode
import com.example.ai.EditingTimelinePlan
import com.example.ai.ExportResolution
import com.example.ai.LanguageMode
import com.example.ai.MusicMood
import com.example.ai.PipelineProgressState
import com.example.ai.SubtitleStyle
import com.example.data.FolderEntity
import com.example.data.ProjectRepository
import com.example.data.StudioPreferences
import com.example.data.StudioSettings
import com.example.data.VideoProject
import com.example.media.DeviceExportCapabilities
import com.example.media.ExportProgressEvent
import com.example.media.VideoCompositionBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

private const val TAG = "StudioViewModel"

sealed interface ExportUiState {
    data object Idle : ExportUiState
    data class Preparing(val resolution: ExportResolution) : ExportUiState
    data class Exporting(val percent: Int, val resolution: ExportResolution) : ExportUiState
    data class Success(val localPath: String, val galleryUri: Uri?, val resolution: ExportResolution) : ExportUiState
    data class Error(val message: String) : ExportUiState
}

data class StudioDashboardState(
    val projects: List<VideoProject> = emptyList(),
    val folders: List<FolderEntity> = emptyList(),
    val settings: StudioSettings = StudioSettings(),
    val capabilities: DeviceExportCapabilities = DeviceExportCapabilities(),
    val isFirebaseReady: Boolean = false,
    val isGeminiKeyConfigured: Boolean = false,
    val isWhisperConfigured: Boolean = false,
    val isPexelsConfigured: Boolean = false
)

@UnstableApi
class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ProjectRepository(application)
    private val preferences = StudioPreferences(application)
    private val compositionBuilder = VideoCompositionBuilder(application)

    private val _capabilities = MutableStateFlow(compositionBuilder.queryDeviceExportCapabilities())
    private val _pipelineState = MutableStateFlow<PipelineProgressState>(PipelineProgressState.Idle)
    val pipelineState: StateFlow<PipelineProgressState> = _pipelineState.asStateFlow()

    private val _exportState = MutableStateFlow<ExportUiState>(ExportUiState.Idle)
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    private val _importedDraftProjectId = MutableStateFlow<String?>(null)
    val importedDraftProjectId: StateFlow<String?> = _importedDraftProjectId.asStateFlow()

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _regeneratingCueId = MutableStateFlow<String?>(null)
    val regeneratingCueId: StateFlow<String?> = _regeneratingCueId.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private var activePipelineJob: Job? = null
    private var activeExportJob: Job? = null

    val dashboardState: StateFlow<StudioDashboardState> = combine(
        repository.allProjects,
        repository.folders,
        preferences.settingsFlow,
        _capabilities
    ) { projects, folders, settings, caps ->
        StudioDashboardState(
            projects = projects,
            folders = folders,
            settings = settings,
            capabilities = caps,
            isFirebaseReady = repository.isFirebaseReady(),
            isGeminiKeyConfigured = repository.isGeminiKeyConfigured(),
            isWhisperConfigured = repository.isWhisperConfigured(),
            isPexelsConfigured = repository.isPexelsConfigured()
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = StudioDashboardState(
            capabilities = _capabilities.value,
            isFirebaseReady = repository.isFirebaseReady(),
            isGeminiKeyConfigured = repository.isGeminiKeyConfigured(),
            isWhisperConfigured = repository.isWhisperConfigured(),
            isPexelsConfigured = repository.isPexelsConfigured()
        )
    )

    init {
        viewModelScope.launch {
            repository.ensureDefaultFolders()
        }
    }

    fun observeProject(projectId: String): StateFlow<VideoProject?> {
        return repository.observeProject(projectId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    }

    fun importVideo(
        videoUri: Uri,
        folderId: String = "reels",
        autoEditImmediately: Boolean = false,
        onReadyForProgress: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            _isImporting.value = true
            _statusBanner.value = null
            try {
                val project = repository.importVideoToProject(videoUri, folderId)
                _importedDraftProjectId.value = project.id
                if (autoEditImmediately) {
                    runAutoEdit(project.id)
                    onReadyForProgress(project.id)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to import video", e)
                _statusBanner.value = e.localizedMessage ?: "Failed to import selected video."
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun runAutoEdit(projectId: String) {
        activePipelineJob?.cancel()
        val settings = dashboardState.value.settings
        activePipelineJob = viewModelScope.launch {
            repository.runAutoEditPipeline(
                projectId = projectId,
                languageMode = settings.defaultLanguage,
                brollMode = settings.defaultBrollMode,
                subtitleStyle = settings.defaultSubtitleStyle,
                musicMood = settings.defaultMusicMood,
                removeSilences = settings.autoRemoveSilences,
                targetResolution = settings.defaultResolution
            )
                .catch { e ->
                    if (e is CancellationException) throw e
                    Log.e(TAG, "AI editing pipeline failed", e)
                    val currentStage = (_pipelineState.value as? PipelineProgressState.Running)?.stageTitle
                        ?: "AI Pipeline"
                    _pipelineState.value = PipelineProgressState.Failed(
                        message = e.localizedMessage ?: "AI editing failed. Check connection and try again.",
                        stageTitle = currentStage
                    )
                }
                .collect { state ->
                    _pipelineState.value = state
                }
        }
    }

    fun cancelAutoEdit() {
        activePipelineJob?.cancel()
        _pipelineState.value = PipelineProgressState.Idle
    }

    fun resetPipelineState() {
        _pipelineState.value = PipelineProgressState.Idle
    }

    fun updateTimeline(projectId: String, updater: (EditingTimelinePlan) -> EditingTimelinePlan) {
        viewModelScope.launch {
            val current = dashboardState.value.projects.firstOrNull { it.id == projectId }?.timelinePlan ?: return@launch
            repository.updateTimelinePlan(projectId, updater(current))
        }
    }

    fun regenerateBrollVisual(projectId: String, cueId: String) {
        viewModelScope.launch {
            _regeneratingCueId.value = cueId
            try {
                repository.regenerateAiVisualForCue(projectId, cueId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to regenerate AI B-roll visual", e)
                _statusBanner.value = e.localizedMessage ?: "AI visual generation failed."
            } finally {
                _regeneratingCueId.value = null
            }
        }
    }

    suspend fun buildPreviewComposition(project: VideoProject) =
        project.timelinePlan?.let { plan ->
            val audioFile = File(getApplication<Application>().cacheDir, "preview_bgm_${project.id}.wav")
            compositionBuilder.buildComposition(
                sourceVideoUri = Uri.fromFile(File(project.sourceVideoPath)),
                plan = plan,
                projectAudioCacheFile = audioFile,
                isPreview = true
            )
        }

    fun exportProject(project: VideoProject) {
        val plan = project.timelinePlan ?: return
        activeExportJob?.cancel()
        activeExportJob = viewModelScope.launch {
            _exportState.value = ExportUiState.Preparing(plan.targetResolution)
            try {
                val projectDir = File(project.sourceVideoPath).parentFile
                    ?: File(getApplication<Application>().filesDir, "projects/${project.id}")
                val bgmFile = File(projectDir, "export_bgm.wav")
                val outMp4 = File(projectDir, "cutflow_export_${plan.targetResolution.heightPx}p.mp4")

                val composition = compositionBuilder.buildComposition(
                    sourceVideoUri = Uri.fromFile(File(project.sourceVideoPath)),
                    plan = plan,
                    projectAudioCacheFile = bgmFile,
                    isPreview = false
                )

                compositionBuilder.exportToMp4AndGallery(
                    composition = composition,
                    outputLocalFile = outMp4,
                    title = project.title,
                    resolution = plan.targetResolution
                ).collect { event ->
                    when (event) {
                        is ExportProgressEvent.Running -> {
                            _exportState.value = ExportUiState.Exporting(event.percent, plan.targetResolution)
                        }
                        is ExportProgressEvent.Completed -> {
                            repository.markExported(project.id, event.localMp4Path, event.galleryUri)
                            _exportState.value = ExportUiState.Success(
                                localPath = event.localMp4Path,
                                galleryUri = event.galleryUri,
                                resolution = plan.targetResolution
                            )
                        }
                        is ExportProgressEvent.Failed -> {
                            _exportState.value = ExportUiState.Error(event.errorMessage)
                        }
                    }
                }
            } catch (e: CancellationException) {
                _exportState.value = ExportUiState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Export failed", e)
                _exportState.value = ExportUiState.Error(e.localizedMessage ?: "Export failed.")
            }
        }
    }

    fun cancelExport() {
        activeExportJob?.cancel()
        _exportState.value = ExportUiState.Idle
    }

    fun resetExportState() {
        _exportState.value = ExportUiState.Idle
    }

    fun createFolder(name: String) {
        viewModelScope.launch { repository.createFolder(name) }
    }

    fun renameProject(projectId: String, newTitle: String) {
        viewModelScope.launch { repository.renameProject(projectId, newTitle) }
    }

    fun moveProjectToFolder(projectId: String, folderId: String) {
        viewModelScope.launch { repository.moveProjectToFolder(projectId, folderId) }
    }

    fun toggleFavorite(projectId: String) {
        viewModelScope.launch { repository.toggleFavorite(projectId) }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            if (_importedDraftProjectId.value == projectId) {
                _importedDraftProjectId.value = null
            }
            repository.deleteProject(projectId)
        }
    }

    fun setLanguageMode(mode: LanguageMode) {
        viewModelScope.launch { preferences.updateLanguage(mode) }
    }

    fun setBrollMode(mode: BrollMode) {
        viewModelScope.launch { preferences.updateBrollMode(mode) }
    }

    fun setSubtitleStyle(style: SubtitleStyle) {
        viewModelScope.launch { preferences.updateSubtitleStyle(style) }
    }

    fun setMusicMood(mood: MusicMood) {
        viewModelScope.launch { preferences.updateMusicMood(mood) }
    }

    fun setDefaultResolution(res: ExportResolution) {
        viewModelScope.launch { preferences.updateResolution(res) }
    }

    fun setAutoRemoveSilences(enabled: Boolean) {
        viewModelScope.launch { preferences.updateAutoRemoveSilences(enabled) }
    }

    fun clearBanner() {
        _statusBanner.value = null
    }
}
