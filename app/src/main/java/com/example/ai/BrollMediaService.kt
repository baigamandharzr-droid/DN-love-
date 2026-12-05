package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private const val TAG = "BrollMediaService"
private const val IMAGE_GEN_TIMEOUT_MS = 60_000L

class BrollMediaService(private val context: Context) {

    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    fun isPexelsConfigured(): Boolean {
        val key = BuildConfig.PEXELS_API_KEY
        return key.isNotBlank() && !key.startsWith("MY_")
    }

    private fun isGeminiApiKeyConfigured(): Boolean {
        val key = BuildConfig.GEMINI_API_KEY
        return key.isNotBlank() && !key.startsWith("MY_")
    }

    suspend fun populateBrollAssets(
        cues: List<BrollCue>,
        mode: BrollMode,
        projectBrollDir: File,
        isPortraitVideo: Boolean
    ): Pair<List<BrollCue>, String?> = withContext(Dispatchers.IO) {
        if (mode == BrollMode.A_ROLL_ONLY || cues.isEmpty()) {
            return@withContext cues to null
        }
        projectBrollDir.mkdirs()

        val updated = mutableListOf<BrollCue>()
        var warningNote: String? = null

        cues.forEachIndexed { index, cue ->
            val useAiForCue = when (mode) {
                BrollMode.AI_VISUALS -> true
                BrollMode.STOCK_ONLY -> false
                BrollMode.HYBRID -> index % 2 == 1
                BrollMode.A_ROLL_ONLY -> false
            }

            if (useAiForCue) {
                try {
                    val outFile = File(projectBrollDir, "ai_broll_${cue.id}.png")
                    val bitmap = generateAiVisual(cue.aiImagePrompt, isPortraitVideo)
                    if (bitmap != null) {
                        FileOutputStream(outFile).use { fos ->
                            bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
                        }
                        updated.add(
                            cue.copy(
                                sourceType = BrollSourceType.AI_GENERATED,
                                localMediaPath = outFile.absolutePath,
                                attribution = "Generated with Gemini AI"
                            )
                        )
                        return@forEachIndexed
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "AI B-roll generation failed for cue ${cue.id}", e)
                    if (mode == BrollMode.AI_VISUALS) {
                        throw e
                    }
                    warningNote = "AI visual generation unavailable (${e.localizedMessage}); used licensed stock B-roll."
                }
            }

            val stockCue = fetchStockForCue(cue, projectBrollDir)
            updated.add(stockCue)
        }

        updated to warningNote
    }

    suspend fun generateSingleAiVisualForCue(
        cue: BrollCue,
        projectBrollDir: File,
        isPortraitVideo: Boolean
    ): BrollCue = withContext(Dispatchers.IO) {
        projectBrollDir.mkdirs()
        val bitmap = generateAiVisual(cue.aiImagePrompt, isPortraitVideo)
            ?: throw IllegalStateException("No image was returned by Gemini AI.")
        val outFile = File(projectBrollDir, "ai_broll_${cue.id}_${System.currentTimeMillis()}.png")
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
        }
        cue.copy(
            sourceType = BrollSourceType.AI_GENERATED,
            localMediaPath = outFile.absolutePath,
            attribution = "Generated with Gemini AI"
        )
    }

    private suspend fun generateAiVisual(
        prompt: String,
        isPortraitVideo: Boolean
    ): Bitmap? {
        val fullPrompt = "Create a clean, cinematic, text-free B-roll frame for a video: $prompt"
        if (ensureFirebaseInitialized(context)) {
            try {
                val ratio = if (isPortraitVideo) AspectRatio.PORTRAIT_9x16 else AspectRatio.LANDSCAPE_16x9
                val config = generationConfig {
                    responseModalities = listOf(ResponseModality.IMAGE)
                    imageConfig = ImageConfig.builder()
                        .setAspectRatio(ratio)
                        .setImageSize(ImageSize.SIZE_1K)
                        .build()
                }
                val model = Firebase.ai.generativeModel(
                    modelName = "gemini-nano-banana-2.1",
                    generationConfig = config
                )
                return withTimeout(IMAGE_GEN_TIMEOUT_MS) {
                    val response = model.generateContent(fullPrompt)
                    val imagePart = response.candidates.firstOrNull()
                        ?.content?.parts?.filterIsInstance<ImagePart>()
                        ?.firstOrNull()
                    imagePart?.image
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isGeminiApiKeyConfigured()) {
                    Log.w(TAG, "Firebase AI image gen failed; falling back to Gemini REST image generation", e)
                    return generateAiVisualViaRest(fullPrompt)
                }
                throw e
            }
        } else if (isGeminiApiKeyConfigured()) {
            return generateAiVisualViaRest(fullPrompt)
        } else {
            throw IllegalStateException(
                "Firebase is not initialized and GEMINI_API_KEY is not configured for AI B-roll generation."
            )
        }
    }

    private fun generateAiVisualViaRest(prompt: String): Bitmap? {
        val payload = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            .put(
                "generationConfig",
                JSONObject().put("responseModalities", JSONArray(listOf("IMAGE")))
            )

        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-image:generateContent?key=${BuildConfig.GEMINI_API_KEY}"
        val request = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        okHttp.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("Gemini Image REST HTTP ${response.code}: $raw")
            }
            val json = JSONObject(raw)
            val parts = json.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts") ?: return null
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val inline = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data") ?: continue
                val b64 = inline.optString("data")
                if (b64.isNotBlank()) {
                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }
            return null
        }
    }

    private fun fetchStockForCue(cue: BrollCue, projectBrollDir: File): BrollCue {
        if (isPexelsConfigured()) {
            val pexelsResult = runCatching { searchAndDownloadPexels(cue, projectBrollDir) }
                .onFailure { Log.w(TAG, "Pexels search failed, falling back to Wikimedia Commons", it) }
                .getOrNull()
            if (pexelsResult != null) return pexelsResult
        }

        val wikiResult = runCatching { searchAndDownloadWikimedia(cue, projectBrollDir) }
            .onFailure { Log.w(TAG, "Wikimedia Commons search failed for ${cue.searchQuery}", it) }
            .getOrNull()
        if (wikiResult != null) return wikiResult

        return cue.copy(localMediaPath = null, attribution = "Stock media unavailable offline")
    }

    private fun searchAndDownloadPexels(cue: BrollCue, dir: File): BrollCue? {
        val encoded = URLEncoder.encode(cue.searchQuery, "UTF-8")
        val url = "https://api.pexels.com/videos/search?query=$encoded&per_page=3&orientation=landscape"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", BuildConfig.PEXELS_API_KEY)
            .build()
        okHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val json = JSONObject(resp.body?.string().orEmpty())
            val videos = json.optJSONArray("videos") ?: return null
            if (videos.length() == 0) return null
            val firstVideo = videos.getJSONObject(0)
            val userObj = firstVideo.optJSONObject("user")
            val creator = userObj?.optString("name").orEmpty().ifBlank { "Pexels Creator" }
            val files = firstVideo.optJSONArray("video_files") ?: return null
            var chosenLink: String? = null
            for (i in 0 until files.length()) {
                val f = files.getJSONObject(i)
                val height = f.optInt("height", 0)
                val link = f.optString("link")
                if (link.isNotBlank() && height in 480..1080) {
                    chosenLink = link
                    break
                }
            }
            if (chosenLink == null && files.length() > 0) {
                chosenLink = files.getJSONObject(0).optString("link")
            }
            val downloadUrl = chosenLink ?: return null
            val outFile = File(dir, "pexels_${cue.id}.mp4")
            downloadToFile(downloadUrl, outFile)
            return cue.copy(
                sourceType = BrollSourceType.STOCK_VIDEO,
                localMediaPath = outFile.absolutePath,
                attribution = "Pexels Free License · $creator"
            )
        }
    }

    private fun searchAndDownloadWikimedia(cue: BrollCue, dir: File): BrollCue? {
        val encoded = URLEncoder.encode("${cue.searchQuery} filetype:bitmap", "UTF-8")
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrsearch=$encoded&gsrlimit=4&prop=imageinfo&iiprop=url|mime|extmetadata&iiurlwidth=1280&format=json"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "CutFlowAndroidEditor/1.0 (https://aistudio.google.com)")
            .build()
        okHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val root = JSONObject(resp.body?.string().orEmpty())
            val pages = root.optJSONObject("query")?.optJSONObject("pages") ?: return null
            val keys = pages.keys()
            while (keys.hasNext()) {
                val page = pages.getJSONObject(keys.next())
                val title = page.optString("title", "Wikimedia Commons")
                val infoArr = page.optJSONArray("imageinfo") ?: continue
                if (infoArr.length() == 0) continue
                val info = infoArr.getJSONObject(0)
                val mime = info.optString("mime")
                if (!mime.startsWith("image/jpeg") && !mime.startsWith("image/png")) continue
                val imgUrl = info.optString("thumburl").ifBlank { info.optString("url") }
                if (imgUrl.isBlank()) continue
                val extMeta = info.optJSONObject("extmetadata")
                val license = extMeta?.optJSONObject("LicenseShortName")?.optString("value").orEmpty()
                    .ifBlank { "CC / Public Domain" }
                val ext = if (mime.contains("png")) "png" else "jpg"
                val outFile = File(dir, "wiki_${cue.id}.$ext")
                downloadToFile(imgUrl, outFile)
                return cue.copy(
                    sourceType = BrollSourceType.STOCK_IMAGE,
                    localMediaPath = outFile.absolutePath,
                    attribution = "Wikimedia Commons ($license) · ${title.removePrefix("File:")}"
                )
            }
            return null
        }
    }

    private fun downloadToFile(url: String, outFile: File) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "CutFlowAndroidEditor/1.0")
            .build()
        okHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Download failed HTTP ${resp.code}")
            }
            val bytes = resp.body?.bytes() ?: throw IllegalStateException("Empty download body")
            FileOutputStream(outFile).use { it.write(bytes) }
        }
    }
}
