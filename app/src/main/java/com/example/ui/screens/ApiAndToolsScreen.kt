package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.ui.StudioDashboardState
import com.example.ui.theme.AmberSpark
import com.example.ui.theme.CyanTeal
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.HairlineOutline
import com.example.ui.theme.SlateCard
import com.example.ui.theme.SlateElevated

@Composable
fun ApiAndToolsScreen(
    dashboard: StudioDashboardState,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column {
                    Text("APIs, Open-Source Stack & Costs", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = "Transparent architecture using free on-device tools first and secure external APIs.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                ApiToolCard(
                    title = "On-Device Media3 + PCM Audio Engine",
                    status = "Active · Free & Open Source",
                    isActive = true,
                    cost = "$0 (Apache 2.0 / Android SDK)",
                    description = "Handles MP4 decoding, RMS dBFS silence & pause detection, 3D MatrixTransformation transitions, word-synced BitmapOverlay subtitles, DSP background music/SFX synthesis, and hardware-accelerated 720p/1080p/4K Gallery export."
                )
            }

            item {
                ApiToolCard(
                    title = "Firebase AI Logic (Gemini 4 Hydrogen + Nano Banana)",
                    status = if (dashboard.isFirebaseReady) "Active · Keyless App Check" else "Not Initialized (Standalone APK)",
                    isActive = dashboard.isFirebaseReady,
                    cost = "Free Tier (Text/Audio) · Blaze Pay-As-You-Go for Nano Banana Images",
                    description = "Provides multilingual Hindi & English audio transcription with timestamps, semantic B-roll cue planning, and runtime AI B-roll visual generation when google-services.json is present."
                )
            }

            item {
                ApiToolCard(
                    title = "Direct Gemini API Fallback (GEMINI_API_KEY)",
                    status = if (dashboard.isGeminiKeyConfigured) "Configured · Ready" else if (dashboard.isFirebaseReady) "Standby (Using Firebase)" else "Not Set (.env / Secrets)",
                    isActive = dashboard.isGeminiKeyConfigured || dashboard.isFirebaseReady,
                    cost = "Gemini Developer API Free Tier / Pay-as-you-go",
                    description = "Automatically takes over transcription, B-roll planning, and AI visual generation if google-services.json is missing or Firebase fails to initialize in standalone builds."
                )
            }

            item {
                ApiToolCard(
                    title = "Wikimedia Commons Media API",
                    status = "Active · Zero API Key",
                    isActive = true,
                    cost = "$0 (CC0 / CC-BY Open License)",
                    description = "Primary licensed stock B-roll media search with automatic creator & license attribution stored on every project cue."
                )
            }

            item {
                ApiToolCard(
                    title = "OpenAI Whisper API (whisper-1)",
                    status = if (dashboard.isWhisperConfigured) "Configured via Secrets" else "Optional · Using Gemini Fallback",
                    isActive = dashboard.isWhisperConfigured,
                    cost = "$0.006 / minute of audio (Set OPENAI_API_KEY in AI Studio Secrets)",
                    description = "Optional dedicated Whisper verbose_json word-timestamp transcription for Hindi & English audio when OPENAI_API_KEY is configured in the AI Studio Secrets panel."
                )
            }

            item {
                ApiToolCard(
                    title = "Pexels Stock Video API",
                    status = if (dashboard.isPexelsConfigured) "Configured via Secrets" else "Optional · Using Wikimedia Fallback",
                    isActive = dashboard.isPexelsConfigured,
                    cost = "$0 Free Tier up to 200 req/hour (Set PEXELS_API_KEY in AI Studio Secrets)",
                    description = "Optional HD MP4 stock video B-roll search when PEXELS_API_KEY is configured in the AI Studio Secrets panel."
                )
            }

            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = SlateCard),
                    border = BorderStroke(1.dp, HairlineOutline)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Device Hardware Export Capabilities", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = buildString {
                                append("720p HD: Supported  ·  ")
                                append("1080p Full HD: ${if (dashboard.capabilities.supports1080p) "Supported" else "Limited"}  ·  ")
                                append("4K UHD: ${if (dashboard.capabilities.supports4K) "Supported" else "Not supported by device encoder"}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = CyanTeal
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ApiToolCard(
    title: String,
    status: String,
    isActive: Boolean,
    cost: String,
    description: String
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.dp, HairlineOutline)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isActive) EmeraldSuccess.copy(alpha = 0.16f) else SlateElevated
                ) {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isActive) EmeraldSuccess else AmberSpark,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Text(
                text = "Cost: $cost",
                style = MaterialTheme.typography.labelMedium,
                color = CyanTeal
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
