package com.opencodego.chat.data.api

import com.opencodego.chat.data.model.ApiException
import com.opencodego.chat.data.model.AppJson
import com.opencodego.chat.data.model.GeneratedImage
import com.opencodego.chat.data.model.ImageGenerationOptions
import com.opencodego.chat.data.model.ImageGenerationResult
import com.opencodego.chat.data.model.ImageReference
import com.opencodego.chat.data.model.MediaKind
import com.opencodego.chat.data.model.MediaModel
import com.opencodego.chat.data.model.MediaCatalogKeys
import com.opencodego.chat.data.model.ModelCatalogKeys
import com.opencodego.chat.data.model.ModelsResponse
import com.opencodego.chat.data.model.SpeechAudio
import com.opencodego.chat.data.model.SpeechFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Client for OpenCode inference media APIs: image generation/editing, text-to-speech and
 * transcription. Unlike chat, these endpoints live under `https://opencode.ai/inference/...`
 * (not `/inference/go/...`) and bill the workspace's OpenCode Console balance.
 */
internal class MediaApi(
    client: OkHttpClient,
    private val inferenceRootUrl: String
) {
    private val shortClient: OkHttpClient = client.newBuilder()
        .readTimeout(35, TimeUnit.SECONDS)
        .callTimeout(50, TimeUnit.SECONDS)
        .build()

    private val mediaClient: OkHttpClient = client.newBuilder()
        .readTimeout(240, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .callTimeout(300, TimeUnit.SECONDS)
        .build()

    // ------------------------------------------------------------- Model list

    suspend fun fetchMediaModels(apiKey: String?): List<MediaModel> {
        val url = "${inferenceRootUrl.trimEnd('/')}/v1/models"
        val builder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header("User-Agent", ModelCatalogKeys.USER_AGENT)
        if (!apiKey.isNullOrBlank()) {
            builder.header("Authorization", "Bearer ${apiKey.trim()}")
        }
        val root = withContext(Dispatchers.IO) {
            try {
                shortClient.newCall(builder.build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        val body = response.body?.string().orEmpty()
                        throw buildHttpException(response.code, body, response.header("Retry-After"))
                    }
                    parseJsonObject(response.body?.string().orEmpty())
                }
            } catch (e: IOException) {
                throw mapNetworkException(e)
            }
        }
        val parsed = AppJson.decodeFromString<ModelsResponse>(root.toString())
        return parsed.data
            .mapNotNull { it.toMediaModel(inferenceRootUrl) }
            .distinctBy { it.id }
    }

    // ---------------------------------------------------------------- Images

    suspend fun generateImage(
        apiKey: String,
        model: MediaModel,
        prompt: String,
        options: ImageGenerationOptions,
        references: List<ImageReference>
    ): ImageGenerationResult {
        if (model.kind != MediaKind.IMAGE) {
            throw ApiException("${model.name} isn't an image model. Pick an image model and try again.")
        }
        if (prompt.isBlank()) {
            throw ApiException("Describe the image you want to create.")
        }
        return when (model.imageFamily) {
            com.opencodego.chat.data.model.ImageApiFamily.OPENAI ->
                generateOpenAiImage(apiKey, model, prompt, options, references)

            com.opencodego.chat.data.model.ImageApiFamily.GOOGLE ->
                generateGoogleImage(apiKey, model, prompt, options, references)

            com.opencodego.chat.data.model.ImageApiFamily.XAI ->
                generateXaiImage(apiKey, model, prompt, options, references)

            com.opencodego.chat.data.model.ImageApiFamily.OPENROUTER ->
                generateOpenRouterImage(apiKey, model, prompt, options, references)
        }
    }

    private suspend fun generateOpenAiImage(
        apiKey: String,
        model: MediaModel,
        prompt: String,
        options: ImageGenerationOptions,
        references: List<ImageReference>
    ): ImageGenerationResult {
        val base = model.baseUrl.trimEnd('/')
        val size = openAiSizeFor(options.aspectRatio)
        val quality = options.quality.lowercase(Locale.US)
        val request: Request = if (references.isEmpty()) {
            val payload = buildJsonObject {
                put("model", model.id)
                put("prompt", prompt)
                if (size != null) put("size", size)
                if (quality in OPENAI_QUALITIES) put("quality", quality)
                put("output_format", "png")
                put("n", 1)
            }
            Request.Builder()
                .url("$base/images/generations")
                .mediaHeaders(apiKey, "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
        } else {
            val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("model", model.id)
                .addFormDataPart("prompt", prompt)
                .addFormDataPart("output_format", "png")
            if (size != null) multipart.addFormDataPart("size", size)
            if (quality in OPENAI_QUALITIES) multipart.addFormDataPart("quality", quality)
            references.forEachIndexed { index, reference ->
                val mime = reference.mimeType.toMediaTypeOrNull() ?: IMAGE_JPEG
                multipart.addFormDataPart(
                    "image[]",
                    reference.fileName.ifBlank { "reference_$index.jpg" },
                    reference.bytes.toRequestBody(mime)
                )
            }
            Request.Builder()
                .url("$base/images/edits")
                .mediaHeaders(apiKey, "application/json")
                .post(multipart.build())
                .build()
        }
        val fallbackMime = model.outputMimeTypes.firstOrNull { it.startsWith("image/") } ?: "image/png"
        return executeMediaCall(request) { response ->
            parseOpenAiStyleImages(parseJsonObject(response.body?.string().orEmpty()), fallbackMime, model.name)
        }
    }

    private suspend fun generateGoogleImage(
        apiKey: String,
        model: MediaModel,
        prompt: String,
        options: ImageGenerationOptions,
        references: List<ImageReference>
    ): ImageGenerationResult {
        val payload = buildJsonObject {
            putJsonArray("contents") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        addJsonObject { put("text", prompt) }
                        for (reference in references) {
                            addJsonObject {
                                putJsonObject("inlineData") {
                                    put("mimeType", reference.mimeType.ifBlank { "image/jpeg" })
                                    put("data", encodeBase64(reference.bytes))
                                }
                            }
                        }
                    }
                }
            }
            putJsonObject("generationConfig") {
                putJsonArray("responseModalities") { add("IMAGE") }
                val imageConfig = buildJsonObject {
                    if (options.aspectRatio != "Auto") put("aspectRatio", options.aspectRatio)
                    if (options.size != "Auto") put("imageSize", options.size.uppercase(Locale.US))
                }
                if (imageConfig.isNotEmpty()) put("imageConfig", imageConfig)
            }
        }
        val base = model.baseUrl.trimEnd('/')
        val request = Request.Builder()
            .url("$base/models/${model.id}:generateContent")
            .mediaHeaders(apiKey, "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        return executeMediaCall(request) { response ->
            parseGoogleImages(parseJsonObject(response.body?.string().orEmpty()), model.name)
        }
    }

    private suspend fun generateXaiImage(
        apiKey: String,
        model: MediaModel,
        prompt: String,
        options: ImageGenerationOptions,
        references: List<ImageReference>
    ): ImageGenerationResult {
        val payload = buildJsonObject {
            put("model", model.id)
            put("prompt", prompt)
            put("n", 1)
            if (options.aspectRatio != "Auto") put("aspect_ratio", options.aspectRatio)
            if (options.size != "Auto") put("resolution", options.size.lowercase(Locale.US))
            when (options.quality.lowercase(Locale.US)) {
                "low" -> put("quality", "low")
                "medium" -> put("quality", "medium")
            }
            if (references.isNotEmpty()) {
                val urls = references.map { dataUrl(it.bytes, it.mimeType.ifBlank { "image/png" }) }
                if (urls.size == 1) {
                    putJsonObject("image") { put("url", urls.first()) }
                } else {
                    putJsonArray("images") {
                        for (url in urls) addJsonObject { put("url", url) }
                    }
                }
            }
        }
        val base = model.baseUrl.trimEnd('/')
        val path = if (references.isEmpty()) "/images/generations" else "/images/edits"
        val request = Request.Builder()
            .url("$base$path")
            .mediaHeaders(apiKey, "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        val fallbackMime = model.outputMimeTypes.firstOrNull { it.startsWith("image/") } ?: "image/png"
        return executeMediaCall(request) { response ->
            parseOpenAiStyleImages(parseJsonObject(response.body?.string().orEmpty()), fallbackMime, model.name)
        }
    }

    private suspend fun generateOpenRouterImage(
        apiKey: String,
        model: MediaModel,
        prompt: String,
        options: ImageGenerationOptions,
        references: List<ImageReference>
    ): ImageGenerationResult {
        val payload = buildJsonObject {
            put("model", model.id)
            put("prompt", prompt)
            put("n", 1)
            put("output_format", "png")
            if (options.aspectRatio != "Auto") put("aspect_ratio", options.aspectRatio)
            if (options.size != "Auto") put("resolution", options.size.uppercase(Locale.US))
            if (references.isNotEmpty()) {
                putJsonArray("input_references") {
                    for (reference in references) {
                        addJsonObject {
                            put("type", "image_url")
                            putJsonObject("image_url") {
                                put("url", dataUrl(reference.bytes, reference.mimeType.ifBlank { "image/png" }))
                            }
                        }
                    }
                }
            }
        }
        val base = model.baseUrl.trimEnd('/')
        val request = Request.Builder()
            .url("$base/images")
            .mediaHeaders(apiKey, "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        val fallbackMime = model.outputMimeTypes.firstOrNull { it.startsWith("image/") } ?: "image/png"
        return executeMediaCall(request) { response ->
            parseOpenAiStyleImages(parseJsonObject(response.body?.string().orEmpty()), fallbackMime, model.name)
        }
    }

    // ---------------------------------------------------------------- Speech

    suspend fun synthesizeSpeech(
        apiKey: String,
        model: MediaModel,
        input: String,
        voice: String?,
        format: SpeechFormat = model.preferredSpeechFormat()
    ): SpeechAudio {
        if (model.kind != MediaKind.SPEECH) {
            throw ApiException("${model.name} isn't a speech model. Pick a speech model in Settings.")
        }
        if (input.isBlank()) {
            throw ApiException("There's no text to read aloud.")
        }
        val payload = buildJsonObject {
            put("model", model.id)
            put("input", input)
            voice?.trim()?.takeIf { it.isNotEmpty() }?.let { put("voice", it) }
            put("response_format", format.requestName)
        }
        val base = model.baseUrl.ifBlank { "${MediaCatalogKeys.INFERENCE_ROOT}/openai/v1" }.trimEnd('/')
        val request = Request.Builder()
            .url("$base/audio/speech")
            .mediaHeaders(apiKey, "*/*")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        return executeMediaCall(request) { response ->
            val bodyBytes = response.body?.bytes() ?: ByteArray(0)
            val contentType = response.header("Content-Type").orEmpty()
            if (contentType.contains("application/json", ignoreCase = true)) {
                val detail = parseErrorEnvelope(bodyBytes.toString(Charsets.UTF_8)).second
                throw ApiException(detail ?: "OpenCode returned an unexpected response instead of audio.")
            }
            if (bodyBytes.isEmpty()) {
                throw ApiException("OpenCode returned no audio. Try again or pick another voice model.")
            }
            val actualMime = normalizeAudioMime(contentType, format.mimeType)
            val actualFormat = formatForMime(actualMime, format)
            SpeechAudio(bytes = bodyBytes, mimeType = actualMime, format = actualFormat)
        }
    }

    suspend fun transcribeAudio(
        apiKey: String,
        model: MediaModel,
        audioBytes: ByteArray,
        fileName: String,
        mimeType: String
    ): String {
        if (model.kind != MediaKind.TRANSCRIPTION) {
            throw ApiException("${model.name} isn't a transcription model.")
        }
        if (audioBytes.isEmpty()) {
            throw ApiException("The recording was empty. Try again.")
        }
        val fileBody = audioBytes.toRequestBody(mimeType.toMediaTypeOrNull() ?: "audio/wav".toMediaType())
        val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("model", model.id)
            .addFormDataPart("file", fileName.ifBlank { "recording.wav" }, fileBody)
            .addFormDataPart("response_format", "json")
            .build()
        val base = model.baseUrl.ifBlank { "${MediaCatalogKeys.INFERENCE_ROOT}/openai/v1" }.trimEnd('/')
        val request = Request.Builder()
            .url("$base/audio/transcriptions")
            .mediaHeaders(apiKey, "application/json")
            .post(multipart)
            .build()
        return executeMediaCall(request) { response ->
            val text = response.body?.string().orEmpty()
            val contentType = response.header("Content-Type").orEmpty()
            if (!contentType.contains("application/json", ignoreCase = true)) {
                val plain = text.trim()
                if (plain.isEmpty()) throw ApiException("OpenCode returned an empty transcript.")
                return@executeMediaCall plain
            }
            val root = parseJsonObject(text)
            val transcript = root.string("text")?.trim().orEmpty()
            if (transcript.isEmpty()) {
                throw ApiException("OpenCode returned an empty transcript. Try speaking a little longer.")
            }
            transcript
        }
    }

    // --------------------------------------------------------------- Parsing

    private fun parseOpenAiStyleImages(
        root: JsonObject,
        fallbackMime: String,
        modelName: String
    ): ImageGenerationResult {
        val formatHint = root.string("output_format") ?: root.string("media_type")
        val rows = root["data"]?.let { it as? JsonArray }?.mapNotNull { it as? JsonObject }.orEmpty()
        val images = mutableListOf<GeneratedImage>()
        var withheld = false
        for (row in rows) {
            val moderation = row["respect_moderation"]?.let { (it as? JsonPrimitive)?.booleanOrNull }
            if (moderation == false) withheld = true
            val encoded = row.string("b64_json") ?: continue
            if (encoded.isBlank()) continue
            val mime = normalizeImageMime(row.string("mime_type") ?: row.string("media_type") ?: formatHint, fallbackMime)
            images += GeneratedImage(bytes = decodeBase64(encoded), mimeType = mime)
        }
        if (images.isEmpty()) {
            throw ApiException(
                if (withheld) {
                    "The image was withheld by moderation. Try describing it differently."
                } else {
                    "OpenCode didn't return an image from $modelName. Try again or pick another image model."
                }
            )
        }
        return ImageGenerationResult(
            images = images,
            text = "",
            costUsd = parseUsageCost(root)
        )
    }

    private fun parseGoogleImages(root: JsonObject, modelName: String): ImageGenerationResult {
        val images = mutableListOf<GeneratedImage>()
        val texts = mutableListOf<String>()
        var finishReason: String? = null
        val candidates = root["candidates"]?.let { it as? JsonArray }?.mapNotNull { it as? JsonObject }.orEmpty()
        for (candidate in candidates) {
            candidate.string("finishReason")?.let { finishReason = it }
            val parts = candidate["content"]?.objOrNull()?.get("parts")?.let { it as? JsonArray }.orEmpty()
            for (rawPart in parts) {
                val part = rawPart as? JsonObject ?: continue
                if (part["thought"]?.let { (it as? JsonPrimitive)?.booleanOrNull } == true) continue
                val inline = part["inlineData"]?.objOrNull() ?: part["inline_data"]?.objOrNull()
                if (inline != null) {
                    val encoded = inline.string("data")
                    if (!encoded.isNullOrBlank()) {
                        val mime = normalizeImageMime(inline.string("mimeType") ?: inline.string("mime_type"), "image/png")
                        images += GeneratedImage(bytes = decodeBase64(encoded), mimeType = mime)
                    }
                } else {
                    part.string("text")?.trim()?.takeIf { it.isNotEmpty() }?.let { texts += it }
                }
            }
        }
        if (images.isEmpty()) {
            val blocked = root["promptFeedback"]?.objOrNull()?.string("blockReason")
            val detail = texts.joinToString("\n").trim().takeIf { it.isNotEmpty() }
            val message = when {
                detail != null -> detail.take(700)
                blocked != null -> "The prompt was blocked by safety filters ($blocked). Try a different description."
                finishReason != null && finishReason != "STOP" ->
                    "$modelName finished without returning an image ($finishReason). Try a different prompt."

                else -> "OpenCode didn't return an image from $modelName. Try again or pick another image model."
            }
            throw ApiException(message)
        }
        val caption = texts.firstOrNull()?.takeIf { it.length <= 500 }?.takeUnless { it.startsWith("{") }.orEmpty()
        return ImageGenerationResult(
            images = images,
            text = caption,
            costUsd = parseUsageCost(root)
        )
    }

    private fun parseUsageCost(root: JsonObject): Double? {
        val usage = root["usage"]?.objOrNull()
        val usageMetadata = root["usageMetadata"]?.objOrNull()
        return usage?.double("cost")
            ?: usageMetadata?.double("cost")
            ?: root.double("cost")
    }

    // ------------------------------------------------------------- Transport

    private suspend fun <T> executeMediaCall(request: Request, parse: (Response) -> T): T {
        val call = mediaClient.newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isActive) return
                    val error = if (call.isCanceled()) {
                        CancellationException("Request cancelled")
                    } else {
                        mapNetworkException(e)
                    }
                    continuation.resumeWith(Result.failure(error))
                }

                override fun onResponse(call: Call, response: Response) {
                    if (!continuation.isActive) {
                        response.close()
                        return
                    }
                    try {
                        val value = response.use { resp ->
                            if (!resp.isSuccessful) {
                                val body = resp.body?.string().orEmpty()
                                throw buildHttpException(resp.code, body, resp.header("Retry-After"), media = true)
                            }
                            parse(resp)
                        }
                        continuation.resumeWith(Result.success(value))
                    } catch (e: Throwable) {
                        continuation.resumeWith(Result.failure(e))
                    }
                }
            })
        }
    }

    private fun parseJsonObject(text: String): JsonObject =
        runCatching { AppJson.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: throw ApiException("OpenCode returned an unexpected response.")

    private fun Request.Builder.mediaHeaders(apiKey: String, accept: String): Request.Builder =
        header("Authorization", "Bearer ${apiKey.trim()}")
            .header("Accept", accept)
            .header("Content-Type", "application/json")
            .header("User-Agent", ModelCatalogKeys.USER_AGENT)

    private fun openAiSizeFor(aspectRatio: String): String? = when (aspectRatio) {
        "Auto" -> "auto"
        "1:1" -> "1024x1024"
        "16:9", "3:2" -> "1536x1024"
        "9:16", "2:3" -> "1024x1536"
        else -> null
    }

    private fun dataUrl(bytes: ByteArray, mimeType: String): String =
        "data:$mimeType;base64,${encodeBase64(bytes)}"

    private fun encodeBase64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun decodeBase64(encoded: String): ByteArray = try {
        Base64.getMimeDecoder().decode(encoded.trim())
    } catch (e: IllegalArgumentException) {
        throw ApiException("OpenCode returned an unreadable image.", cause = e)
    }

    private fun normalizeImageMime(raw: String?, fallback: String): String {
        val value = raw?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        if (value.isEmpty() || value == "application/octet-stream") return fallback
        if (value.contains('/')) return value
        return when (value) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            "gif" -> "image/gif"
            else -> fallback
        }
    }

    private fun normalizeAudioMime(raw: String?, fallback: String): String {
        val value = raw?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        return if (value.startsWith("audio/")) value else fallback
    }

    private fun formatForMime(mime: String, requested: SpeechFormat): SpeechFormat {
        val extension = when (mime) {
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            "audio/ogg" -> "ogg"
            "audio/opus" -> requested.extension
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/aac" -> "aac"
            "audio/mp4", "audio/m4a" -> "m4a"
            else -> requested.extension
        }
        return SpeechFormat(requestName = requested.requestName, mimeType = mime, extension = extension)
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun JsonObject.double(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun JsonElement.objOrNull(): JsonObject? = this as? JsonObject

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val IMAGE_JPEG = "image/jpeg".toMediaType()
        private val OPENAI_QUALITIES = setOf("auto", "low", "medium", "high")
    }
}
