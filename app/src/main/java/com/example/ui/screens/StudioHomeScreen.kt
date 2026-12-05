package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.BrollMode
import com.example.ai.LanguageMode
import com.example.ai.MusicMood
import com.example.ai.SubtitleStyle
import com.example.data.ProjectStatus
import com.example.data.VideoProject
import com.example.ui.StudioDashboardState
import com.example.ui.theme.CyanTeal
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.HairlineOutline
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateCard
import com.example.ui.theme.SlateElevated
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioHomeScreen(
    dashboard: StudioDashboardState,
    draftProject: VideoProject?,
    isImporting: Boolean,
    bannerMessage: String?,
    onDismissBanner: () -> Unit,
    onVideoPicked: (Uri) -> Unit,
    onOneClickAutoEdit: (String) -> Unit,
    onOpenProjectPreview: (String) -> Unit,
    onLanguageChange: (LanguageMode) -> Unit,
    onBrollModeChange: (BrollMode) -> Unit,
    onSubtitleStyleChange: (SubtitleStyle) -> Unit,
    onMusicMoodChange: (MusicMood) -> Unit,
    onToggleAutoSilence: (Boolean) -> Unit,
    onOpenApiGuide: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Zero-permission Android Photo Picker (Google Play compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onVideoPicked(uri)
    }

    // Fallback SAF Document picker for devices/emulators with files outside Gallery
    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onVideoPicked(uri)
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "CutFlow Studio",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "One-Click AI Automatic Video Editor",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = SlateElevated,
                        border = BorderStroke(1.dp, HairlineOutline),
                        modifier = Modifier
                            .clickable(onClick = onOpenApiGuide)
                            .testTag("api_status_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(EmeraldSuccess)
                            )
                            Text(
                                text = "AI Ready",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // Error / Info banner
            if (!bannerMessage.isNullOrBlank()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = bannerMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(onClick = onDismissBanner) {
                                Text("Dismiss")
                            }
                        }
                    }
                }
            }

            // Hero Upload & One-Click Edit Card
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = SlateCard),
                    border = BorderStroke(1.dp, HairlineOutline)
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(168.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_studio_hero),
                                contentDescription = "CutFlow AI video timeline artwork",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                ObsidianBg.copy(alpha = 0.15f),
                                                SlateCard.copy(alpha = 0.96f)
                                            )
                                        )
                                    )
                            )
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(18.dp)
                            ) {
                                Surface(
                                    color = ElectricViolet.copy(alpha = 0.25f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "HINDI + ENGLISH AI PIPELINE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CyanTeal,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Upload once. Let AI cut, B-roll, caption & mix.",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Upload Video CTA
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                        )
                                    },
                                    enabled = !isImporting,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 52.dp)
                                        .testTag("upload_video_button"),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ElectricViolet
                                    ),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    if (isImporting) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Importing...")
                                    } else {
                                        Icon(Icons.Rounded.UploadFile, contentDescription = null)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Upload Video")
                                    }
                                }

                                OutlinedButton(
                                    onClick = { documentPickerLauncher.launch(arrayOf("video/*")) },
                                    enabled = !isImporting,
                                    modifier = Modifier
                                        .heightIn(min = 52.dp)
                                        .testTag("browse_files_button"),
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, HairlineOutline)
                                ) {
                                    Icon(Icons.Rounded.VideoLibrary, contentDescription = "Browse device files")
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Files")
                                }
                            }

                            // Active imported video card + One-Click Auto Edit button
                            AnimatedVisibility(visible = draftProject != null) {
                                draftProject?.let { draft ->
                                    Surface(
                                        color = SlateElevated,
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(1.dp, CyanTeal.copy(alpha = 0.4f))
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CheckCircle,
                                                    contentDescription = null,
                                                    tint = CyanTeal
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = draft.title,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "Source: ${formatDurationMs(draft.sourceDurationMs)} · Ready for AI editing",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }

                                            Button(
                                                onClick = { onOneClickAutoEdit(draft.id) },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 54.dp)
                                                    .testTag("auto_edit_button"),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = CyanTeal,
                                                    contentColor = ObsidianBg
                                                ),
                                                shape = RoundedCornerShape(14.dp)
                                            ) {
                                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = "One-Click Auto Edit with AI",
                                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // One-Click Pipeline Presets
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = SlateCard),
                    border = BorderStroke(1.dp, HairlineOutline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = "AI Pipeline Presets",
                            style = MaterialTheme.typography.titleMedium
                        )

                        // Silence Removal Toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = CyanTeal)
                                Column {
                                    Text("Auto-Remove Silence & Pauses", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Preserves voice while trimming pauses > 0.65s",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = dashboard.settings.autoRemoveSilences,
                                onCheckedChange = onToggleAutoSilence,
                                modifier = Modifier.testTag("silence_removal_switch")
                            )
                        }

                        // Speech Recognition Language
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Speech Recognition Language", style = MaterialTheme.typography.titleSmall)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LanguageMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = dashboard.settings.defaultLanguage == mode,
                                        onClick = { onLanguageChange(mode) },
                                        label = { Text(mode.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = ElectricViolet.copy(alpha = 0.25f),
                                            selectedLabelColor = CyanTeal
                                        )
                                    )
                                }
                            }
                        }

                        // B-Roll Source Mode
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.MovieCreation, contentDescription = null, tint = ElectricViolet, modifier = Modifier.size(18.dp))
                                Text("Automatic B-Roll & Visuals", style = MaterialTheme.typography.titleSmall)
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                BrollMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = dashboard.settings.defaultBrollMode == mode,
                                        onClick = { onBrollModeChange(mode) },
                                        label = { Text(mode.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = ElectricViolet.copy(alpha = 0.25f),
                                            selectedLabelColor = CyanTeal
                                        )
                                    )
                                }
                            }
                        }

                        // Subtitle Style
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.Subtitles, contentDescription = null, tint = CyanTeal, modifier = Modifier.size(18.dp))
                                Text("Word-Synced Subtitle Style", style = MaterialTheme.typography.titleSmall)
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SubtitleStyle.entries.forEach { style ->
                                    FilterChip(
                                        selected = dashboard.settings.defaultSubtitleStyle == style,
                                        onClick = { onSubtitleStyleChange(style) },
                                        label = { Text(style.label) }
                                    )
                                }
                            }
                        }

                        // Background Music
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = ElectricViolet, modifier = Modifier.size(18.dp))
                                Text("Royalty-Free Background Audio", style = MaterialTheme.typography.titleSmall)
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MusicMood.entries.forEach { mood ->
                                    FilterChip(
                                        selected = dashboard.settings.defaultMusicMood == mood,
                                        onClick = { onMusicMoodChange(mood) },
                                        label = { Text(mood.label) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Recent Studio Projects quick jump
            val recentEdited = dashboard.projects.filter { it.status != ProjectStatus.IMPORTED }.take(3)
            if (recentEdited.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Recent AI Edits",
                            style = MaterialTheme.typography.titleMedium
                        )
                        recentEdited.forEach { project ->
                            Card(
                                onClick = { onOpenProjectPreview(project.id) },
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = SlateCard),
                                border = BorderStroke(1.dp, HairlineOutline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("recent_project_${project.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = project.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${formatDurationMs(project.editedDurationMs)} · Saved ${formatDurationMs(project.silenceSavedMs)} silence",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = CyanTeal
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                        contentDescription = "Open preview"
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format("%d:%02d", mins, secs)
}
