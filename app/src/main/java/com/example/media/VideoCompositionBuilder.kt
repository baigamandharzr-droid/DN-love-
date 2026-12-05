package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Matrix
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.ai.BrollCue
import com.example.ai.BrollSourceType
import com.example.ai.EditingTimelinePlan
import com.example.ai.ExportResolution
import com.example.ai.SpeechSegment
import com.example.ai.TransitionType
import com.example.ai.VisualEffectType
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.io.File
import java.io.FileInputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val TAG = "VideoCompositionBuilder"

data class DeviceExportCapabilities(
    val supports720p: Boolean = true,
    val supports1080p: Boolean = true,
    val supports4K: Boolean = false
)

sealed interface ExportProgressEvent {
    data class Running(val percent: Int) : ExportProgressEvent
    data class Completed(val localMp4Path: String, val galleryUri: Uri?) : ExportProgressEvent
    data class Failed(val errorMessage: String) : ExportProgressEvent
}

@UnstableApi
class VideoCompositionBuilder(private val context: Context) {

    fun queryDeviceExportCapabilities(): DeviceExportCapabilities {
        return try {
            val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            var maxW = 1920
            var maxH = 1080
            for (info in codecs) {
                if (!info.isEncoder) continue
                val types = info.supportedTypes
                if (types.any { it.equals(MimeTypes.VIDEO_H264, ignoreCase = true) || it.equals(MimeTypes.VIDEO_H265, ignoreCase = true) }) {
                    val caps = runCatching { info.getCapabilitiesForType(MimeTypes.VIDEO_H264) }.getOrNull()
                        ?: runCatching { info.getCapabilitiesForType(MimeTypes.VIDEO_H265) }.getOrNull()
                    val vCaps = caps?.videoCapabilities ?: continue
                    maxW = max(maxW, vCaps.supportedWidths.upper)
                    maxH = max(maxH, vCaps.supportedHeights.upper)
                }
            }
            val supports4K = (maxW >= 3840 && maxH >= 2160) || (maxW >= 2160 && maxH >= 3840)
            DeviceExportCapabilities(
                supports720p = true,
                supports1080p = maxW >= 1920 || maxH >= 1920,
                supports4K = supports4K
            )
        } catch (e: Exception) {
            Log.w(TAG, "Codec capability probe failed, defaulting to 1080p", e)
            DeviceExportCapabilities(supports720p = true, supports1080p = true, supports4K = false)
        }
    }

    suspend fun buildComposition(
        sourceVideoUri: Uri,
        plan: EditingTimelinePlan,
        projectAudioCacheFile: File,
        isPreview: Boolean = false
    ): Composition {
        val activeSpeechSegments: List<SpeechSegment> = if (plan.removeSilencesEnabled && plan.speechSegments.isNotEmpty()) {
            plan.speechSegments
        } else {
            listOf(SpeechSegment(0L, plan.sourceDurationMs, 0L, plan.sourceDurationMs))
        }

        val totalEditedMs = activeSpeechSegments.lastOrNull()?.editedEndMs ?: plan.sourceDurationMs

        // 1. Continuous A-roll Audio Sequence (preserves original voice across silence cuts)
        val audioItems = activeSpeechSegments.map { seg ->
            val mediaItem = MediaItem.Builder()
                .setUri(sourceVideoUri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(seg.sourceStartMs)
                        .setEndPositionMs(seg.sourceEndMs)
                        .build()
                )
                .build()
            EditedMediaItem.Builder(mediaItem)
                .setRemoveVideo(true)
                .setDurationUs((seg.sourceEndMs - seg.sourceStartMs) * 1000L)
                .build()
        }
        val voiceSequence = EditedMediaItemSequence.withAudioFrom(audioItems)

        // 2. Visual Track Sequence (interleaves A-roll video + B-roll stock/AI visuals with 3D transitions)
        val visualItems = buildVisualTrackItems(
            sourceVideoUri = sourceVideoUri,
            speechSegments = activeSpeechSegments,
            brollCues = plan.brollCues.filter { !it.localMediaPath.isNullOrBlank() && File(it.localMediaPath!!).exists() },
            totalEditedMs = totalEditedMs
        )
        val videoSequence = EditedMediaItemSequence.withVideoFrom(visualItems)

        // 3. Synthesized Royalty-Free Music + SFX Track (auto-ducked)
        val bgmFile = SynthesizedAudioLibrary.buildMixedBackgroundTrack(
            outFile = projectAudioCacheFile,
            totalDurationMs = totalEditedMs,
            mood = plan.musicMood,
            musicVolume = plan.musicVolumeFraction,
            brollCues = plan.brollCues,
            speechSegments = activeSpeechSegments
        )

        val sequences = mutableListOf(voiceSequence, videoSequence)
        if (bgmFile != null && bgmFile.exists()) {
            val bgmItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(bgmFile)))
                .setDurationUs(totalEditedMs * 1000L)
                .build()
            sequences.add(EditedMediaItemSequence.withAudioFrom(listOf(bgmItem)))
        }

        // Global Overlay + Target Resolution Presentation
        val isPortrait = plan.videoHeight >= plan.videoWidth
        val targetShortEdge = if (isPreview) 720 else plan.targetResolution.heightPx
        val outW: Int
        val outH: Int
        if (isPortrait) {
            outW = targetShortEdge
            outH = ((targetShortEdge * plan.videoHeight.toFloat()) / max(1, plan.videoWidth)).toInt()
                .let { if (it % 2 != 0) it + 1 else it }
        } else {
            outH = targetShortEdge
            outW = ((targetShortEdge * plan.videoWidth.toFloat()) / max(1, plan.videoHeight)).toInt()
                .let { if (it % 2 != 0) it + 1 else it }
        }

        val globalEffects = mutableListOf<Effect>(
            Presentation.createForWidthAndHeight(outW, outH, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
        )

        if (plan.subtitlesEnabled || plan.brollCues.any { !it.calloutText.isNullOrBlank() }) {
            val overlay = SubtitleAndGraphicsOverlay(
                overlayWidth = outW.coerceIn(480, 1920),
                overlayHeight = outH.coerceIn(480, 1920),
                transcripts = plan.transcriptSegments,
                brollCues = plan.brollCues,
                subtitleStyle = plan.subtitleStyle,
                subtitlesEnabled = plan.subtitlesEnabled
            )
            globalEffects.add(OverlayEffect(listOf(overlay)))
        }

        return Composition.Builder(sequences)
            .setEffects(androidx.media3.transformer.Effects(emptyList(), globalEffects))
            .build()
    }

    private fun buildVisualTrackItems(
        sourceVideoUri: Uri,
        speechSegments: List<SpeechSegment>,
        brollCues: List<BrollCue>,
        totalEditedMs: Long
    ): List<EditedMediaItem> {
        // Split each speech segment whenever a B-roll cue overlaps it
        val items = mutableListOf<EditedMediaItem>()

        // Build clean sorted non-overlapping slices over [0, totalEditedMs]
        var cursorMs = 0L
        val sortedCues = brollCues.sortedBy { it.editedStartMs }

        for (cue in sortedCues) {
            val cueStart = cue.editedStartMs.coerceIn(cursorMs, totalEditedMs)
            val cueEnd = cue.editedEndMs.coerceIn(cueStart, totalEditedMs)
            if (cueStart > cursorMs) {
                items.addAll(sliceArollVideo(sourceVideoUri, speechSegments, cursorMs, cueStart, TransitionType.SMOOTH_CUT))
            }
            if (cueEnd - cueStart >= 300L && !cue.localMediaPath.isNullOrBlank()) {
                items.add(createBrollItem(cue, cueEnd - cueStart))
                cursorMs = cueEnd
            }
        }
        if (cursorMs < totalEditedMs) {
            items.addAll(sliceArollVideo(sourceVideoUri, speechSegments, cursorMs, totalEditedMs, TransitionType.SMOOTH_CUT))
        }

        return items
    }

    private fun sliceArollVideo(
        sourceVideoUri: Uri,
        speechSegments: List<SpeechSegment>,
        editedFromMs: Long,
        editedToMs: Long,
        entryTransition: TransitionType
    ): List<EditedMediaItem> {
        val result = mutableListOf<EditedMediaItem>()
        for (seg in speechSegments) {
            val overlapStart = max(editedFromMs, seg.editedStartMs)
            val overlapEnd = min(editedToMs, seg.editedEndMs)
            if (overlapEnd - overlapStart < 80L) continue

            val srcStart = seg.sourceStartMs + (overlapStart - seg.editedStartMs)
            val srcEnd = seg.sourceStartMs + (overlapEnd - seg.editedStartMs)

            val mediaItem = MediaItem.Builder()
                .setUri(sourceVideoUri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(srcStart)
                        .setEndPositionMs(srcEnd)
                        .build()
                )
                .build()

            val effects = buildClipEffects(entryTransition, VisualEffectType.NONE, isStillImage = false)
            result.add(
                EditedMediaItem.Builder(mediaItem)
                    .setRemoveAudio(true)
                    .setDurationUs((srcEnd - srcStart) * 1000L)
                    .setEffects(androidx.media3.transformer.Effects(emptyList(), effects))
                    .build()
            )
        }
        return result
    }

    private fun createBrollItem(cue: BrollCue, durationMs: Long): EditedMediaItem {
        val fileUri = Uri.fromFile(File(cue.localMediaPath!!))
        val isVideo = cue.sourceType == BrollSourceType.STOCK_VIDEO
        val effects = buildClipEffects(cue.transitionType, cue.effectType, isStillImage = !isVideo)

        return if (isVideo) {
            val mediaItem = MediaItem.Builder()
                .setUri(fileUri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(0L)
                        .setEndPositionMs(durationMs)
                        .build()
                )
                .build()
            EditedMediaItem.Builder(mediaItem)
                .setRemoveAudio(true)
                .setDurationUs(durationMs * 1000L)
                .setEffects(androidx.media3.transformer.Effects(emptyList(), effects))
                .build()
        } else {
            val mediaItem = MediaItem.Builder()
                .setUri(fileUri)
                .setImageDurationMs(durationMs)
                .build()
            EditedMediaItem.Builder(mediaItem)
                .setFrameRate(30)
                .setEffects(androidx.media3.transformer.Effects(emptyList(), effects))
                .build()
        }
    }

    private fun buildClipEffects(
        transition: TransitionType,
        visualEffect: VisualEffectType,
        isStillImage: Boolean
    ): List<Effect> {
        val effects = mutableListOf<Effect>()

        // 3D-style geometric transitions + Ken Burns motion on still AI/stock visuals
        val matrixEffect = MatrixTransformation { presentationTimeUs ->
            val tSec = presentationTimeUs / 1_000_000f
            val matrix = Matrix()
            when (transition) {
                TransitionType.ZOOM_3D_PUSH -> {
                    val anim = min(1f, tSec / 0.45f)
                    val eased = 1f - (1f - anim) * (1f - anim)
                    val scale = 1.24f - 0.18f * eased + (if (isStillImage) tSec * 0.025f else 0f)
                    matrix.postScale(scale, scale)
                }
                TransitionType.PERSPECTIVE_TILT -> {
                    val anim = min(1f, tSec / 0.50f)
                    val eased = 1f - (1f - anim) * (1f - anim)
                    val scale = 1.18f - 0.10f * eased + (if (isStillImage) tSec * 0.02f else 0f)
                    val angle = (1f - eased) * 5.5f
                    matrix.postScale(scale, scale)
                    matrix.postRotate(angle)
                }
                TransitionType.SLIDE_GLIDE -> {
                    val anim = min(1f, tSec / 0.38f)
                    val eased = 1f - (1f - anim) * (1f - anim)
                    val tx = (1f - eased) * 0.28f
                    matrix.postScale(1.10f, 1.10f)
                    matrix.postTranslate(tx, 0f)
                }
                TransitionType.CROSS_FLASH -> {
                    val pulse = 1.0f + 0.08f * sin(min(1f, tSec / 0.35f) * Math.PI).toFloat()
                    matrix.postScale(pulse, pulse)
                }
                TransitionType.SMOOTH_CUT -> {
                    if (isStillImage) {
                        val kenBurns = 1.02f + min(0.10f, tSec * 0.025f)
                        matrix.postScale(kenBurns, kenBurns)
                    }
                }
            }
            matrix
        }
        effects.add(matrixEffect)

        when (visualEffect) {
            VisualEffectType.HIGH_CONTRAST -> effects.add(Contrast(0.22f))
            VisualEffectType.CINEMATIC_GLOW -> {
                effects.add(
                    HslAdjustment.Builder()
                        .adjustSaturation(14f)
                        .adjustLightness(4f)
                        .build()
                )
            }
            else -> Unit
        }

        return effects
    }

    fun exportToMp4AndGallery(
        composition: Composition,
        outputLocalFile: File,
        title: String,
        resolution: ExportResolution
    ): Flow<ExportProgressEvent> = callbackFlow {
        val mainHandler = Handler(Looper.getMainLooper())
        outputLocalFile.parentFile?.mkdirs()
        if (outputLocalFile.exists()) outputLocalFile.delete()

        var transformerRef: Transformer? = null
        var stopped = false

        val listener = object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                stopped = true
                val galleryUri = runCatching {
                    saveMp4ToAndroidGallery(outputLocalFile, title)
                }.onFailure {
                    Log.e(TAG, "Failed saving MP4 to MediaStore Gallery", it)
                }.getOrNull()
                trySend(ExportProgressEvent.Completed(outputLocalFile.absolutePath, galleryUri))
                close()
            }

            override fun onError(
                composition: Composition,
                exportResult: ExportResult,
                exportException: ExportException
            ) {
                stopped = true
                Log.e(TAG, "Media3 Transformer export failed", exportException)
                trySend(
                    ExportProgressEvent.Failed(
                        exportException.localizedMessage ?: "Video export failed (${exportException.errorCodeName})."
                    )
                )
                close()
            }
        }

        mainHandler.post {
            try {
                val transformer = Transformer.Builder(context)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(listener)
                    .build()
                transformerRef = transformer
                transformer.start(composition, outputLocalFile.absolutePath)

                val progressHolder = ProgressHolder()
                val poller = object : Runnable {
                    override fun run() {
                        if (stopped) return
                        val state = transformer.getProgress(progressHolder)
                        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                            trySend(ExportProgressEvent.Running(progressHolder.progress.coerceIn(0, 99)))
                        }
                        if (state != Transformer.PROGRESS_STATE_NOT_STARTED && !stopped) {
                            mainHandler.postDelayed(this, 300L)
                        }
                    }
                }
                mainHandler.postDelayed(poller, 300L)
            } catch (e: Exception) {
                stopped = true
                trySend(ExportProgressEvent.Failed(e.localizedMessage ?: "Failed to start video exporter."))
                close()
            }
        }

        awaitClose {
            stopped = true
            mainHandler.post {
                runCatching { transformerRef?.cancel() }
            }
        }
    }

    fun saveMp4ToAndroidGallery(mp4File: File, displayTitle: String): Uri? {
        if (!mp4File.exists()) return null
        val sanitized = displayTitle.replace(Regex("[^a-zA-Z0-9_\\- ]"), "_").ifBlank { "CutFlow_Edit" }
        val fileName = "${sanitized}_${System.currentTimeMillis()}.mp4"
        val resolver = context.contentResolver

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CutFlow")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        resolver.openOutputStream(uri)?.use { out ->
            FileInputStream(mp4File).use { input ->
                input.copyTo(out)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val doneValues = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            resolver.update(uri, doneValues, null, null)
        }
        return uri
    }
}
