package com.example.ai

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private const val TAG = "AudioAnalyzer"

data class AudioAnalysisResult(
    val wavFile: File?,
    val sourceDurationMs: Long,
    val videoWidth: Int,
    val videoHeight: Int,
    val hasAudioTrack: Boolean,
    val speechSegments: List<SpeechSegment>,
    val silenceSavedMs: Long,
    val waveformSamples: List<Float>
)

class AudioAnalyzer(private val context: Context) {

    suspend fun analyzeAndExtractAudio(
        videoUri: Uri,
        outputWavFile: File,
        silenceThresholdDb: Float = -36f,
        minSilenceDurationMs: Long = 650L,
        speechPaddingMs: Long = 120L
    ): AudioAnalysisResult = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        var durationMs = 0L
        var width = 1080
        var height = 1920
        try {
            retriever.setDataSource(context, videoUri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 1080
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 1920
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) {
                width = rawH
                height = rawW
            } else {
                width = rawW
                height = rawH
            }
        } catch (e: Exception) {
            Log.e(TAG, "Metadata extraction failed", e)
        } finally {
            runCatching { retriever.release() }
        }

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, videoUri, null)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }

            if (audioTrackIndex < 0 || audioFormat == null) {
                val fullSegment = if (durationMs > 0L) {
                    listOf(SpeechSegment(0L, durationMs, 0L, durationMs))
                } else emptyList()
                return@withContext AudioAnalysisResult(
                    wavFile = null,
                    sourceDurationMs = durationMs,
                    videoWidth = width,
                    videoHeight = height,
                    hasAudioTrack = false,
                    speechSegments = fullSegment,
                    silenceSavedMs = 0L,
                    waveformSamples = List(60) { 0.1f }
                )
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = audioFormat.getString(MediaFormat.KEY_MIME)!!
            val sourceSampleRate = audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val sourceChannels = audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(audioFormat, null, null, 0)
            codec.start()

            val pcmMono16k = ByteArrayOutputStream()
            val windowDbValues = mutableListOf<Float>()
            val windowSizeSamples = (16000 * 50) / 1000 // 50ms windows at 16kHz
            var currentWindowSumSq = 0.0
            var currentWindowCount = 0

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var actualSampleRate = sourceSampleRate
            var actualChannels = sourceChannels

            // Resample accumulator
            val downsampleStep = max(1.0, actualSampleRate / 16000.0)
            var sampleCursor = 0.0
            var totalSourceSamples = 0L

            try {
                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)!!
                            val readSize = extractor.readSampleData(inBuf, 0)
                            if (readSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx, 0, 0, 0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(
                                    inIdx, 0, readSize, extractor.sampleTime, 0
                                )
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = codec.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                actualSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                actualChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                val step = max(1.0, actualSampleRate / 16000.0)
                                val totalShorts = shortBuf.remaining()
                                val frameCount = totalShorts / max(1, actualChannels)
                                for (f in 0 until frameCount) {
                                    var mixed = 0
                                    for (c in 0 until actualChannels) {
                                        mixed += shortBuf.get(f * actualChannels + c).toInt()
                                    }
                                    val monoSample = (mixed / max(1, actualChannels)).toShort()

                                    if (totalSourceSamples >= sampleCursor.toLong()) {
                                        // Cap WAV payload under 15 MB (~460 seconds at 16kHz mono 16-bit)
                                        if (pcmMono16k.size() < 14_500_000) {
                                            pcmMono16k.write(monoSample.toInt() and 0xFF)
                                            pcmMono16k.write((monoSample.toInt() shr 8) and 0xFF)
                                        }
                                        val norm = monoSample / 32768.0
                                        currentWindowSumSq += norm * norm
                                        currentWindowCount++
                                        if (currentWindowCount >= windowSizeSamples) {
                                            val rms = sqrt(currentWindowSumSq / currentWindowCount)
                                            val db = if (rms > 1e-6) (20.0 * log10(rms)).toFloat() else -90f
                                            windowDbValues.add(db)
                                            currentWindowSumSq = 0.0
                                            currentWindowCount = 0
                                        }
                                        sampleCursor += step
                                    }
                                    totalSourceSamples++
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }

            if (currentWindowCount > 0) {
                val rms = sqrt(currentWindowSumSq / currentWindowCount)
                val db = if (rms > 1e-6) (20.0 * log10(rms)).toFloat() else -90f
                windowDbValues.add(db)
            }

            val finalDurationMs = if (durationMs > 0L) durationMs else (windowDbValues.size * 50L)
            val pcmBytes = pcmMono16k.toByteArray()
            writeWavFile(outputWavFile, pcmBytes, 16000, 1, 16)

            val speechSegments = detectSpeechSegments(
                windowDbValues = windowDbValues,
                windowMs = 50L,
                totalDurationMs = finalDurationMs,
                thresholdDb = silenceThresholdDb,
                minSilenceMs = minSilenceDurationMs,
                paddingMs = speechPaddingMs
            )

            val editedTotalMs = speechSegments.sumOf { it.editedEndMs - it.editedStartMs }
            val silenceSavedMs = max(0L, finalDurationMs - editedTotalMs)
            val waveform = downsampleWaveform(windowDbValues, 64)

            AudioAnalysisResult(
                wavFile = outputWavFile,
                sourceDurationMs = finalDurationMs,
                videoWidth = width,
                videoHeight = height,
                hasAudioTrack = true,
                speechSegments = speechSegments,
                silenceSavedMs = silenceSavedMs,
                waveformSamples = waveform
            )
        } finally {
            runCatching { extractor.release() }
        }
    }

    internal fun detectSpeechSegments(
        windowDbValues: List<Float>,
        windowMs: Long,
        totalDurationMs: Long,
        thresholdDb: Float,
        minSilenceMs: Long,
        paddingMs: Long
    ): List<SpeechSegment> {
        if (totalDurationMs <= 0L) return emptyList()
        if (windowDbValues.isEmpty()) {
            return listOf(SpeechSegment(0L, totalDurationMs, 0L, totalDurationMs))
        }

        // Mark windows above threshold as active speech
        val isActive = windowDbValues.map { it >= thresholdDb }.toBooleanArray()
        val minSilenceWindows = max(1, (minSilenceMs / windowMs).toInt())

        // Bridge short pauses smaller than minSilenceWindows so natural word gaps remain intact
        var idx = 0
        while (idx < isActive.size) {
            if (!isActive[idx]) {
                var end = idx
                while (end < isActive.size && !isActive[end]) end++
                val gapLen = end - idx
                val hasSpeechBefore = idx > 0
                val hasSpeechAfter = end < isActive.size
                if (hasSpeechBefore && hasSpeechAfter && gapLen < minSilenceWindows) {
                    for (j in idx until end) isActive[j] = true
                }
                idx = end
            } else {
                idx++
            }
        }

        // Convert active runs into padded raw intervals
        val rawRanges = mutableListOf<Pair<Long, Long>>()
        var i = 0
        while (i < isActive.size) {
            if (isActive[i]) {
                val startIdx = i
                while (i < isActive.size && isActive[i]) i++
                val endIdx = i
                val s = max(0L, startIdx * windowMs - paddingMs)
                val e = min(totalDurationMs, endIdx * windowMs + paddingMs)
                if (e - s >= 250L) {
                    if (rawRanges.isNotEmpty() && s <= rawRanges.last().second + 80L) {
                        val prev = rawRanges.removeAt(rawRanges.lastIndex)
                        rawRanges.add(prev.first to max(prev.second, e))
                    } else {
                        rawRanges.add(s to e)
                    }
                }
            } else {
                i++
            }
        }

        // Fallback if entire video is below threshold (e.g. quiet mic) -> keep full clip intact
        if (rawRanges.isEmpty()) {
            return listOf(SpeechSegment(0L, totalDurationMs, 0L, totalDurationMs))
        }

        var editedCursor = 0L
        return rawRanges.map { (srcStart, srcEnd) ->
            val len = srcEnd - srcStart
            val seg = SpeechSegment(
                sourceStartMs = srcStart,
                sourceEndMs = srcEnd,
                editedStartMs = editedCursor,
                editedEndMs = editedCursor + len
            )
            editedCursor += len
            seg
        }
    }

    private fun downsampleWaveform(dbValues: List<Float>, targetCount: Int): List<Float> {
        if (dbValues.isEmpty()) return List(targetCount) { 0.15f }
        val step = max(1, dbValues.size / targetCount)
        return (0 until targetCount).map { bucket ->
            val from = min(dbValues.lastIndex, bucket * step)
            val to = min(dbValues.size, from + step)
            val maxDb = dbValues.subList(from, to).maxOrNull() ?: -60f
            // Map [-55dB, -4dB] -> [0.08f, 1.0f]
            ((maxDb + 55f) / 51f).coerceIn(0.08f, 1f)
        }
    }

    private fun writeWavFile(
        outFile: File,
        pcmData: ByteArray,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ) {
        outFile.parentFile?.mkdirs()
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val dataLen = pcmData.size
        val totalDataLen = dataLen + 36
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * bitsPerSample / 8).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataLen)
        }.array()

        FileOutputStream(outFile).use { fos ->
            fos.write(header)
            fos.write(pcmData)
        }
    }
}
