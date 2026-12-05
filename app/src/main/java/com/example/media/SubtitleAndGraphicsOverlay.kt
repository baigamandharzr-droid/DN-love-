package com.example.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import com.example.ai.BrollCue
import com.example.ai.SubtitleStyle
import com.example.ai.SubtitleWord
import com.example.ai.TranscriptSegment
import com.example.ai.TransitionType
import com.example.ai.VisualEffectType

/**
 * Real-time per-frame Media3 BitmapOverlay rendering:
 * - Word-synchronized Hindi (Devanagari) & English subtitles with 4 customizable styles
 * - Context-based animated motion graphic callout pills
 * - Smooth transition flash & vignette VFX overlays
 */
@UnstableApi
class SubtitleAndGraphicsOverlay(
    private val overlayWidth: Int,
    private val overlayHeight: Int,
    private val transcripts: List<TranscriptSegment>,
    private val brollCues: List<BrollCue>,
    private val subtitleStyle: SubtitleStyle,
    private val subtitlesEnabled: Boolean,
    private val customTypeface: Typeface? = null
) : BitmapOverlay() {

    private val bitmapA = Bitmap.createBitmap(overlayWidth, overlayHeight, Bitmap.Config.ARGB_8888)
    private val bitmapB = Bitmap.createBitmap(overlayWidth, overlayHeight, Bitmap.Config.ARGB_8888)
    private var useA = true
    private var lastBucketKey: String? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (overlayWidth * 0.003f).coerceAtLeast(2f)
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = customTypeface ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val highlightPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = customTypeface ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val calloutPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = customTypeface ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private val settings = StaticOverlaySettings.Builder()
        .setAlphaScale(1f)
        .build()

    override fun getOverlaySettings(presentationTimeUs: Long): StaticOverlaySettings = settings

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val timeMs = presentationTimeUs / 1000L
        val activeSegment = if (subtitlesEnabled) {
            transcripts.firstOrNull { timeMs in it.editedStartMs..it.editedEndMs }
        } else null
        val activeWord = activeSegment?.words?.firstOrNull { timeMs in it.startMs..it.endMs }
        val activeCue = brollCues.firstOrNull { timeMs in it.editedStartMs..it.editedEndMs }

        // Quantize transition animation frames to ~33ms (~30fps) only during active cue animations
        val animBucket = if (activeCue != null && (timeMs - activeCue.editedStartMs) < 700L) {
            (timeMs - activeCue.editedStartMs) / 33L
        } else {
            -1L
        }
        val key = "${activeSegment?.id}_${activeWord?.text}_${activeCue?.id}_$animBucket"

        val currentBitmap = if (useA) bitmapA else bitmapB
        if (key == lastBucketKey) {
            return currentBitmap
        }
        lastBucketKey = key
        useA = !useA
        val target = if (useA) bitmapA else bitmapB
        target.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(target)

        // 1. Context VFX & Transition Flash
        if (activeCue != null) {
            drawCueEffectsAndCallout(canvas, activeCue, timeMs)
        }

        // 2. Word-synchronized Hindi & English Subtitles
        if (subtitlesEnabled && activeSegment != null) {
            drawSubtitles(canvas, activeSegment, activeWord)
        }

        return target
    }

    private fun drawCueEffectsAndCallout(canvas: Canvas, cue: BrollCue, timeMs: Long) {
        val elapsed = (timeMs - cue.editedStartMs).coerceAtLeast(0L)

        // Transition cross-flash on entry
        if (cue.transitionType == TransitionType.CROSS_FLASH && elapsed < 260L) {
            val alpha = ((1f - elapsed / 260f) * 140f).toInt().coerceIn(0, 140)
            canvas.drawColor(Color.argb(alpha, 240, 245, 255))
        }

        // Studio vignette or cinema glow framing
        if (cue.effectType == VisualEffectType.FILM_VIGNETTE || cue.effectType == VisualEffectType.CINEMATIC_GLOW) {
            val barH = overlayHeight * 0.055f
            bgPaint.color = Color.argb(170, 10, 11, 15)
            canvas.drawRect(0f, 0f, overlayWidth.toFloat(), barH, bgPaint)
            canvas.drawRect(0f, overlayHeight - barH, overlayWidth.toFloat(), overlayHeight.toFloat(), bgPaint)
        }

        // Animated top-left kinetic callout badge
        val callout = cue.calloutText
        if (!callout.isNullOrBlank()) {
            val slideProgress = (elapsed / 320f).coerceIn(0f, 1f)
            val eased = 1f - (1f - slideProgress) * (1f - slideProgress)
            val fontSize = overlayHeight * 0.030f
            calloutPaint.textSize = fontSize
            calloutPaint.color = Color.WHITE
            val textW = calloutPaint.measureText(callout.uppercase())
            val padH = fontSize * 0.7f
            val padV = fontSize * 0.45f
            val left = overlayWidth * 0.06f - (1f - eased) * (overlayWidth * 0.25f)
            val top = overlayHeight * 0.09f
            val rect = RectF(left, top, left + textW + padH * 2f, top + fontSize + padV * 2f)

            bgPaint.color = Color.argb((215 * eased).toInt(), 18, 21, 32)
            canvas.drawRoundRect(rect, padV, padV, bgPaint)
            borderPaint.color = Color.argb((240 * eased).toInt(), 0, 229, 195)
            canvas.drawRoundRect(rect, padV, padV, borderPaint)
            canvas.drawText(callout.uppercase(), left + padH, top + padV + fontSize * 0.85f, calloutPaint)
        }
    }

    private fun drawSubtitles(
        canvas: Canvas,
        segment: TranscriptSegment,
        activeWord: SubtitleWord?
    ) {
        val baseTextSize = (overlayHeight * 0.044f).coerceIn(28f, 84f)
        val maxTextWidth = (overlayWidth * 0.84f).toInt().coerceAtLeast(200)

        // Show sliding chunk of up to 7 words around the active word for crisp mobile readability
        val words = segment.words
        val displayWords: List<SubtitleWord> = if (words.size <= 7) {
            words
        } else {
            val activeIdx = activeWord?.let { words.indexOf(it) }?.takeIf { it >= 0 } ?: 0
            val chunkStart = (activeIdx / 6) * 6
            words.subList(chunkStart, minOf(words.size, chunkStart + 6))
        }

        val lineText = if (displayWords.isNotEmpty()) {
            displayWords.joinToString(" ") { it.text }
        } else {
            segment.text
        }

        when (subtitleStyle) {
            SubtitleStyle.KINETIC_POP -> {
                textPaint.textSize = baseTextSize
                textPaint.color = Color.WHITE
                textPaint.setShadowLayer(8f, 0f, 3f, Color.argb(220, 0, 0, 0))
                highlightPaint.textSize = baseTextSize * 1.08f
                highlightPaint.color = Color.parseColor("#00E5C3")
                drawSubtitleCard(
                    canvas = canvas,
                    lineText = lineText,
                    activeWordText = activeWord?.text,
                    maxTextWidth = maxTextWidth,
                    boxColor = Color.argb(175, 13, 15, 24),
                    accentBorder = Color.parseColor("#7C5CFF"),
                    drawBox = true
                )
            }
            SubtitleStyle.CINEMA_CLEAN -> {
                textPaint.textSize = baseTextSize * 0.92f
                textPaint.color = Color.parseColor("#F4F6FA")
                textPaint.setShadowLayer(10f, 0f, 3f, Color.BLACK)
                highlightPaint.textSize = baseTextSize * 0.92f
                highlightPaint.color = Color.parseColor("#FFB020")
                drawSubtitleCard(
                    canvas = canvas,
                    lineText = lineText,
                    activeWordText = activeWord?.text,
                    maxTextWidth = maxTextWidth,
                    boxColor = Color.TRANSPARENT,
                    accentBorder = Color.TRANSPARENT,
                    drawBox = false
                )
            }
            SubtitleStyle.CREATOR_BOX -> {
                textPaint.textSize = baseTextSize
                textPaint.color = Color.parseColor("#0A0B0F")
                textPaint.clearShadowLayer()
                highlightPaint.textSize = baseTextSize
                highlightPaint.color = Color.parseColor("#7C5CFF")
                drawSubtitleCard(
                    canvas = canvas,
                    lineText = lineText,
                    activeWordText = activeWord?.text,
                    maxTextWidth = maxTextWidth,
                    boxColor = Color.argb(240, 244, 246, 250),
                    accentBorder = Color.parseColor("#00E5C3"),
                    drawBox = true
                )
            }
            SubtitleStyle.SAFFRON_TEAL -> {
                textPaint.textSize = baseTextSize * 1.02f
                textPaint.color = Color.WHITE
                textPaint.setShadowLayer(8f, 0f, 3f, Color.BLACK)
                highlightPaint.textSize = baseTextSize * 1.06f
                highlightPaint.color = Color.parseColor("#FFB020")
                drawSubtitleCard(
                    canvas = canvas,
                    lineText = lineText,
                    activeWordText = activeWord?.text,
                    maxTextWidth = maxTextWidth,
                    boxColor = Color.argb(195, 22, 16, 36),
                    accentBorder = Color.parseColor("#FFB020"),
                    drawBox = true
                )
            }
        }
    }

    private fun drawSubtitleCard(
        canvas: Canvas,
        lineText: String,
        activeWordText: String?,
        maxTextWidth: Int,
        boxColor: Int,
        accentBorder: Int,
        drawBox: Boolean
    ) {
        val staticLayout = StaticLayout.Builder.obtain(
            lineText,
            0,
            lineText.length,
            textPaint,
            maxTextWidth
        )
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()

        var maxLineW = 0f
        for (line in 0 until staticLayout.lineCount) {
            maxLineW = maxOf(maxLineW, staticLayout.getLineWidth(line))
        }
        val padH = overlayWidth * 0.036f
        val padV = overlayHeight * 0.018f
        val boxW = maxLineW + padH * 2f
        val boxH = staticLayout.height + padV * 2f
        val left = (overlayWidth - boxW) / 2f
        val top = overlayHeight * 0.84f - boxH

        if (drawBox) {
            val rect = RectF(left, top, left + boxW, top + boxH)
            bgPaint.color = boxColor
            canvas.drawRoundRect(rect, padV * 0.9f, padV * 0.9f, bgPaint)
            if (accentBorder != Color.TRANSPARENT) {
                borderPaint.color = accentBorder
                canvas.drawRoundRect(rect, padV * 0.9f, padV * 0.9f, borderPaint)
            }
        }

        canvas.save()
        canvas.translate((overlayWidth - maxTextWidth) / 2f, top + padV)
        staticLayout.draw(canvas)

        // Highlight currently spoken word directly over its rendered position
        if (!activeWordText.isNullOrBlank()) {
            val idx = lineText.indexOf(activeWordText, ignoreCase = true)
            if (idx >= 0) {
                val lineIdx = staticLayout.getLineForOffset(idx)
                val xStart = staticLayout.getPrimaryHorizontal(idx)
                val baseline = staticLayout.getLineBaseline(lineIdx).toFloat()
                val matchedSlice = lineText.substring(idx, minOf(lineText.length, idx + activeWordText.length))
                canvas.drawText(matchedSlice, xStart, baseline, highlightPaint)
            }
        }
        canvas.restore()
    }
}
