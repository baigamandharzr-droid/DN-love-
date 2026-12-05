package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.CompositionPlayer
import androidx.media3.ui.PlayerView
import coil.compose.rememberAsyncImagePainter
import com.example.ai.EditingTimelinePlan
import com.example.ai.ExportResolution
import com.example.ai.MusicMood
import com.example.ai.SoundEffectType
import com.example.ai.SubtitleStyle
import com.example.ai.TransitionType
import com.example.data.VideoProject
import com.example.media.DeviceExportCapabilities
import com.example.ui.ExportUiState
import com.example.ui.theme.AmberSpark
import com.example.ui.theme.CyanTeal
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.HairlineOutline
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateCard
import com.example.ui.theme.SlateElevated
import kotlinx.coroutines.delay
import java.io.File

@OptIn(UnstableApi::class)
@Composable
fun PreviewEditorScreen(
    project: VideoProject?,
    capabilities: DeviceExportCapabilities,
    exportState: ExportUiState,
    regeneratingCueId: String?,
    buildPreviewComposition: suspend (VideoProject) -> androidx.media3.transformer.Composition?,
    onUpdateTimeline: (String, (EditingTimelinePlan) -> EditingTimelinePlan) -> Unit,
    onRegenerateBrollAi: (String, String) -> Unit,
    onReRunAiEdit: (String) -> Unit,
    onExportMp4: (VideoProject) -> Unit,
    onCancelExport: () -> Unit,
    onDismissExport: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    if (project == null || project.timelinePlan == null) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(color = CyanTeal)
                Text("Loading Studio Timeline...")
                OutlinedButton(onClick = onBack) { Text("Back") }
            }
        }
        return
    }

    val plan = project.timelinePlan
    val context = LocalContext.current

    var selectedTab by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(true) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var previewError by remember { mutableStateOf<String?>(null) }

    // Rebuild CompositionPlayer whenever timeline settings affecting media/overlays change
    val compositionKey = remember(
        project.id,
        plan.removeSilencesEnabled,
        plan.subtitlesEnabled,
        plan.subtitleStyle,
        plan.musicMood,
        plan.musicVolumeFraction,
        plan.brollCues
    ) {
        "${project.id}_${plan.removeSilencesEnabled}_${plan.subtitlesEnabled}_${plan.subtitleStyle}_${plan.musicMood}_${plan.musicVolumeFraction}_${plan.brollCues.hashCode()}"
    }

    val compositionPlayer = remember(project.id) {
        CompositionPlayer.Builder(context).build()
    }

    DisposableEffect(project.id) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                previewError = error.localizedMessage ?: "Preview playback error."
            }
        }
        compositionPlayer.addListener(listener)
        onDispose {
            compositionPlayer.removeListener(listener)
            compositionPlayer.release()
        }
    }

    LaunchedEffect(compositionKey) {
        previewError = null
        runCatching {
            val comp = buildPreviewComposition(project)
            if (comp != null) {
                compositionPlayer.setComposition(comp)
                compositionPlayer.repeatMode = Player.REPEAT_MODE_ALL
                compositionPlayer.prepare()
                compositionPlayer.playWhenReady = true
            }
        }.onFailure {
            previewError = it.localizedMessage ?: "Could not prepare composition preview."
        }
    }

    LaunchedEffect(compositionPlayer) {
        while (true) {
            currentPosMs = compositionPlayer.currentPosition.coerceAtLeast(0L)
            delay(120L)
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 820.dp)
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("preview_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Column {
                        Text(
                            text = project.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${plan.detectedLanguage.uppercase()} · ${plan.transcriptionEngine}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanTeal
                        )
                    }
                }

                Button(
                    onClick = { onExportMp4(project) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("export_mp4_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanTeal,
                        contentColor = ObsidianBg
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export MP4", fontWeight = FontWeight.Bold)
                }
            }

            // Video Preview Surface
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(ObsidianBg)
            ) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            player = compositionPlayer
                        }
                    },
                    update = { view ->
                        if (view.player != compositionPlayer) {
                            view.player = compositionPlayer
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Play / Pause pill overlay bottom-left
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = ObsidianBg.copy(alpha = 0.78f),
                    border = BorderStroke(1.dp, HairlineOutline),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                        .clickable {
                            if (compositionPlayer.isPlaying) compositionPlayer.pause() else compositionPlayer.play()
                        }
                        .testTag("preview_play_pause_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause preview" else "Play preview",
                            tint = CyanTeal,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "${formatDurationMs(currentPosMs)} / ${formatDurationMs(plan.editedDurationMs)}",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                if (previewError != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(8.dp),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = previewError.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = ObsidianBg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Timeline Waveform & Scrubber
            TimelineStrip(
                plan = plan,
                currentPosMs = currentPosMs,
                onSeekMs = { pos -> compositionPlayer.seekTo(pos) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )

            if (!project.warningMessage.isNullOrBlank()) {
                Surface(
                    color = AmberSpark.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, AmberSpark.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = project.warningMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberSpark,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // Studio Controls Tabs
            val tabs = listOf("Cuts", "Subtitles", "B-Roll & 3D", "Audio & Export")
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = CyanTeal
            ) {
                tabs.forEachIndexed { idx, title ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }

            // Tab Content
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (selectedTab) {
                    0 -> item {
                        CutsAndTimelineTab(
                            plan = plan,
                            onToggleSilenceRemoval = { enabled ->
                                onUpdateTimeline(project.id) { it.copy(removeSilencesEnabled = enabled) }
                            },
                            onReRunAi = { onReRunAiEdit(project.id) }
                        )
                    }
                    1 -> item {
                        SubtitlesTab(
                            plan = plan,
                            onToggleSubtitles = { enabled ->
                                onUpdateTimeline(project.id) { it.copy(subtitlesEnabled = enabled) }
                            },
                            onSelectStyle = { style ->
                                onUpdateTimeline(project.id) { it.copy(subtitleStyle = style) }
                            },
                            onJumpToMs = { ms -> compositionPlayer.seekTo(ms) }
                        )
                    }
                    2 -> item {
                        BrollAndTransitionsTab(
                            plan = plan,
                            regeneratingCueId = regeneratingCueId,
                            onUpdateCueTransition = { cueId, trans ->
                                onUpdateTimeline(project.id) { p ->
                                    p.copy(brollCues = p.brollCues.map { if (it.id == cueId) it.copy(transitionType = trans) else it })
                                }
                            },
                            onUpdateCueSfx = { cueId, sfx ->
                                onUpdateTimeline(project.id) { p ->
                                    p.copy(brollCues = p.brollCues.map { if (it.id == cueId) it.copy(sfxType = sfx) else it })
                                }
                            },
                            onRegenerateAi = { cueId -> onRegenerateBrollAi(project.id, cueId) },
                            onJumpToMs = { ms -> compositionPlayer.seekTo(ms) }
                        )
                    }
                    3 -> item {
                        AudioAndExportTab(
                            plan = plan,
                            capabilities = capabilities,
                            onSelectMood = { mood ->
                                onUpdateTimeline(project.id) { it.copy(musicMood = mood) }
                            },
                            onVolumeChange = { vol ->
                                onUpdateTimeline(project.id) { it.copy(musicVolumeFraction = vol) }
                            },
                            onSelectResolution = { res ->
                                onUpdateTimeline(project.id) { it.copy(targetResolution = res) }
                            },
                            onExportClick = { onExportMp4(project) }
                        )
                    }
                }
            }
        }
    }

    // Export Progress & Result Dialog
    if (exportState !is ExportUiState.Idle) {
        AlertDialog(
            onDismissRequest = {
                if (exportState is ExportUiState.Success || exportState is ExportUiState.Error) {
                    onDismissExport()
                }
            },
            containerColor = SlateCard,
            title = {
                Text(
                    when (exportState) {
                        is ExportUiState.Preparing -> "Preparing Render..."
                        is ExportUiState.Exporting -> "Exporting ${exportState.resolution.label} MP4"
                        is ExportUiState.Success -> "Exported & Saved to Gallery"
                        is ExportUiState.Error -> "Export Failed"
                        ExportUiState.Idle -> ""
                    }
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (exportState) {
                        is ExportUiState.Preparing -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CyanTeal)
                            Text("Building Media3 Composition & mixing audio tracks...")
                        }
                        is ExportUiState.Exporting -> {
                            LinearProgressIndicator(
                                progress = { exportState.percent / 100f },
                                modifier = Modifier.fillMaxWidth(),
                                color = CyanTeal
                            )
                            Text("Rendering video frames, subtitles & 3D effects: ${exportState.percent}%")
                        }
                        is ExportUiState.Success -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = EmeraldSuccess)
                                Text(
                                    text = "Saved ${exportState.resolution.label} MP4 to Movies/CutFlow in your Android Gallery.",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                        is ExportUiState.Error -> {
                            Text(exportState.message, color = MaterialTheme.colorScheme.error)
                        }
                        ExportUiState.Idle -> Unit
                    }
                }
            },
            confirmButton = {
                if (exportState is ExportUiState.Success || exportState is ExportUiState.Error) {
                    Button(
                        onClick = onDismissExport,
                        colors = ButtonDefaults.buttonColors(containerColor = CyanTeal, contentColor = ObsidianBg)
                    ) {
                        Text("Done")
                    }
                }
            },
            dismissButton = {
                if (exportState is ExportUiState.Preparing || exportState is ExportUiState.Exporting) {
                    TextButton(onClick = onCancelExport) { Text("Cancel") }
                }
            }
        )
    }
}

@Composable
private fun TimelineStrip(
    plan: EditingTimelinePlan,
    currentPosMs: Long,
    onSeekMs: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val totalMs = plan.editedDurationMs.coerceAtLeast(1L)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Slider(
            value = (currentPosMs.toFloat() / totalMs).coerceIn(0f, 1f),
            onValueChange = { frac -> onSeekMs((frac * totalMs).toLong()) },
            modifier = Modifier.fillMaxWidth()
        )
        // Waveform + B-roll markers canvas
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SlateCard)
        ) {
            val bars = plan.waveformSamples
            if (bars.isNotEmpty()) {
                val barW = size.width / bars.size
                bars.forEachIndexed { i, amp ->
                    val h = (amp * size.height * 0.78f).coerceAtLeast(4f)
                    val x = i * barW
                    val y = (size.height - h) / 2f
                    val progress = x / size.width
                    val playFrac = currentPosMs.toFloat() / totalMs
                    drawRoundRect(
                        color = if (progress <= playFrac) CyanTeal else HairlineOutline,
                        topLeft = Offset(x + 1f, y),
                        size = Size((barW - 2f).coerceAtLeast(2f), h),
                        cornerRadius = CornerRadius(2f, 2f)
                    )
                }
            }
            // B-roll cue highlights at top edge
            plan.brollCues.forEach { cue ->
                val sx = (cue.editedStartMs.toFloat() / totalMs) * size.width
                val ex = (cue.editedEndMs.toFloat() / totalMs) * size.width
                drawRect(
                    color = ElectricViolet,
                    topLeft = Offset(sx, 0f),
                    size = Size((ex - sx).coerceAtLeast(6f), 5.dp.toPx())
                )
            }
        }
    }
}

@Composable
private fun CutsAndTimelineTab(
    plan: EditingTimelinePlan,
    onToggleSilenceRemoval: (Boolean) -> Unit,
    onReRunAi: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateCard),
            border = BorderStroke(1.dp, HairlineOutline)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = CyanTeal)
                        Column {
                            Text("Automatic Silence Removal", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Saved ${formatDurationMs(plan.silenceSavedMs)} across ${plan.speechSegments.size} speech cuts",
                                style = MaterialTheme.typography.bodySmall,
                                color = CyanTeal
                            )
                        }
                    }
                    Switch(
                        checked = plan.removeSilencesEnabled,
                        onCheckedChange = onToggleSilenceRemoval,
                        modifier = Modifier.testTag("preview_silence_switch")
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatPill("Original", formatDurationMs(plan.sourceDurationMs), Modifier.weight(1f))
                    StatPill("Edited", formatDurationMs(plan.editedDurationMs), Modifier.weight(1f))
                    StatPill("B-Roll Clips", "${plan.brollCues.size}", Modifier.weight(1f))
                }

                OutlinedButton(
                    onClick = onReRunAi,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Re-Run Full AI Pipeline")
                }
            }
        }
    }
}

@Composable
private fun StatPill(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = SlateElevated,
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleMedium, color = CyanTeal)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitlesTab(
    plan: EditingTimelinePlan,
    onToggleSubtitles: (Boolean) -> Unit,
    onSelectStyle: (SubtitleStyle) -> Unit,
    onJumpToMs: (Long) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateCard),
            border = BorderStroke(1.dp, HairlineOutline)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Subtitles, contentDescription = null, tint = CyanTeal)
                        Text("Burn-In Word-Synced Subtitles", style = MaterialTheme.typography.titleSmall)
                    }
                    Switch(checked = plan.subtitlesEnabled, onCheckedChange = onToggleSubtitles)
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SubtitleStyle.entries.forEach { style ->
                        FilterChip(
                            selected = plan.subtitleStyle == style,
                            onClick = { onSelectStyle(style) },
                            label = { Text(style.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricViolet.copy(alpha = 0.28f),
                                selectedLabelColor = CyanTeal
                            )
                        )
                    }
                }
            }
        }

        if (plan.transcriptSegments.isEmpty()) {
            Text(
                text = "No spoken dialogue lines detected in transcript.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            plan.transcriptSegments.forEach { seg ->
                Card(
                    onClick = { onJumpToMs(seg.editedStartMs) },
                    colors = CardDefaults.cardColors(containerColor = SlateCard),
                    border = BorderStroke(1.dp, HairlineOutline)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${formatDurationMs(seg.editedStartMs)} - ${formatDurationMs(seg.editedEndMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanTeal
                            )
                            Text(
                                text = seg.language.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(seg.text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrollAndTransitionsTab(
    plan: EditingTimelinePlan,
    regeneratingCueId: String?,
    onUpdateCueTransition: (String, TransitionType) -> Unit,
    onUpdateCueSfx: (String, SoundEffectType) -> Unit,
    onRegenerateAi: (String) -> Unit,
    onJumpToMs: (Long) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (plan.brollCues.isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = SlateCard)) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("No B-Roll Cues Active", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Switch B-Roll mode to Hybrid, Licensed Stock, or AI Visuals in Studio Presets and re-run AI Edit.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            plan.brollCues.forEach { cue ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateCard),
                    border = BorderStroke(1.dp, HairlineOutline)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onJumpToMs(cue.editedStartMs) },
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!cue.localMediaPath.isNullOrBlank() && File(cue.localMediaPath).exists()) {
                                Image(
                                    painter = rememberAsyncImagePainter(File(cue.localMediaPath)),
                                    contentDescription = cue.searchQuery,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(SlateElevated),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.MovieCreation, contentDescription = null, tint = CyanTeal)
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${formatDurationMs(cue.editedStartMs)} - ${formatDurationMs(cue.editedEndMs)} · ${cue.searchQuery}",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = cue.attribution ?: cue.aiImagePrompt,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Text("3D Transition", style = MaterialTheme.typography.labelMedium, color = CyanTeal)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            TransitionType.entries.forEach { trans ->
                                FilterChip(
                                    selected = cue.transitionType == trans,
                                    onClick = { onUpdateCueTransition(cue.id, trans) },
                                    label = { Text(trans.label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }

                        Text("Transition Sound Effect", style = MaterialTheme.typography.labelMedium, color = ElectricViolet)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SoundEffectType.entries.forEach { sfx ->
                                FilterChip(
                                    selected = cue.sfxType == sfx,
                                    onClick = { onUpdateCueSfx(cue.id, sfx) },
                                    label = { Text(sfx.label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = { onRegenerateAi(cue.id) },
                            enabled = regeneratingCueId != cue.id,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            if (regeneratingCueId == cue.id) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Generating AI Visual...")
                            } else {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = CyanTeal)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Generate Custom AI Visual (Nano Banana)")
                            }
                        }
                    }
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudioAndExportTab(
    plan: EditingTimelinePlan,
    capabilities: DeviceExportCapabilities,
    onSelectMood: (MusicMood) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onSelectResolution: (ExportResolution) -> Unit,
    onExportClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateCard),
            border = BorderStroke(1.dp, HairlineOutline)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = CyanTeal)
                    Text("Royalty-Free Background Music", style = MaterialTheme.typography.titleSmall)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MusicMood.entries.forEach { mood ->
                        FilterChip(
                            selected = plan.musicMood == mood,
                            onClick = { onSelectMood(mood) },
                            label = { Text(mood.label) }
                        )
                    }
                }
                Text(
                    text = "Music Volume (Auto-Ducked under speech): ${(plan.musicVolumeFraction * 100).toInt()}%",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = plan.musicVolumeFraction,
                    onValueChange = onVolumeChange,
                    valueRange = 0f..0.45f
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = SlateCard),
            border = BorderStroke(1.dp, HairlineOutline)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("MP4 Export Resolution", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportResolution.entries.forEach { res ->
                        val supported = when (res) {
                            ExportResolution.RES_720P -> capabilities.supports720p
                            ExportResolution.RES_1080P -> capabilities.supports1080p
                            ExportResolution.RES_4K -> capabilities.supports4K
                        }
                        FilterChip(
                            selected = plan.targetResolution == res,
                            enabled = supported,
                            onClick = { onSelectResolution(res) },
                            label = {
                                Text(if (supported) res.label else "${res.label} (Unsupported)")
                            }
                        )
                    }
                }
                Button(
                    onClick = onExportClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("export_tab_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanTeal, contentColor = ObsidianBg)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Export MP4 & Save to Gallery", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
