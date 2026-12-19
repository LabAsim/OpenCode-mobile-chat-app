package com.opencodego.chat.data.api

import com.opencodego.chat.data.model.ApiException
import com.opencodego.chat.data.model.ApiProtocol
import com.opencodego.chat.data.model.AppJson
import com.opencodego.chat.data.model.ImageGenerationOptions
import com.opencodego.chat.data.model.ImageGenerationResult
import com.opencodego.chat.data.model.ImageReference
import com.opencodego.chat.data.model.MediaCatalogKeys
import com.opencodego.chat.data.model.MediaModel
import com.opencodego.chat.data.model.ModelCatalogKeys
import com.opencodego.chat.data.model.ModelInfo
import com.opencodego.chat.data.model.ModelsResponse
import com.opencodego.chat.data.model.PreparedConversation
import com.opencodego.chat.data.model.RemoteModel
import com.opencodego.chat.data.model.SpeechAudio
import com.opencodego.chat.data.model.SpeechFormat
import com.opencodego.chat.data.model.StreamEvent
import com.opencodego.chat.data.model.UsageResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

class OpenCodeApi(
    private val client: OkHttpClient = defaultClient(),
    private val defaultRootUrl: String = ModelCatalogKeys.GO_ROOT,
    inferenceRootUrl: String = deriveInferenceRoot(defaultRootUrl)
) {
    private val shortClient: OkHttpClient = client.newBuilder()
        .readTimeout(35, TimeUnit.SECONDS)
        .callTimeout(50, TimeUnit.SECONDS)
        .build()

    private val mediaApi: MediaApi = MediaApi(client, inferenceRootUrl)

    // ------------------------------------------------------------ Media models

    suspend fun fetchMediaModels(apiKey: String?): List<MediaModel> =
        mediaApi.fetchMediaModels(apiKey)

    // ---------------------------------------------------------------- Images

    suspend fun generateImage(
        apiKey: String,
        model: MediaModel,
        prompt: String,
        options: ImageGenerationOptions = ImageGenerationOptions(),
        references: List<ImageReference> = emptyList()
    ): ImageGenerationResult = mediaApi.generateImage(apiKey, model, prompt, options, references)

    // ---------------------------------------------------------------- Speech

    suspend fun synthesizeSpeech(
        apiKey: String,
        model: MediaModel,
        input: String,
        voice: String?,
        format: SpeechFormat = model.preferredSpeechFormat()
    ): SpeechAudio = mediaApi.synthesizeSpeech(apiKey, model, input, voice, format)

    suspend fun transcribeAudio(
        apiKey: String,
        model: MediaModel,
        audioBytes: ByteArray,
        fileName: String = "recording.wav",
        mimeType: String = "audio/wav"
    ): String = mediaApi.transcribeAudio(apiKey, model, audioBytes, fileName, mimeType)

    // ---------------------------------------------------------------- Models

    suspend fun fetchModels(
        apiKey: String?,
        rootUrl: String = defaultRootUrl
    ): List<ModelInfo> {
        val url = "${rootUrl.trimEnd('/')}/v1/models"
        val builder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header("User-Agent", ModelCatalogKeys.USER_AGENT)
        if (!apiKey.isNullOrBlank()) {
            builder.header("Authorization", "Bearer ${apiKey.trim()}")
        }
        val root = executeJson(shortClient, builder.build())
        val parsed = AppJson.decodeFromString<ModelsResponse>(root.toString())
        val models = parsed.data
            .mapNotNull { it.toModelInfo(rootUrl) }
            .distinctBy { it.id }
        if (models.isEmpty()) {
            throw ApiException("OpenCode returned no supported chat models.")
        }
        return models
    }

    // ----------------------------------------------------------------- Usage

    suspend fun fetchUsage(
        apiKey: String,
        rootUrl: String = defaultRootUrl
    ): UsageResponse {
        val url = "${rootUrl.trimEnd('/')}/v1/usage"
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Authorization", "Bearer ${apiKey.trim()}")
            .header("Accept", "application/json")
            .header("User-Agent", ModelCatalogKeys.USER_AGENT)
            .build()
        val root = executeJson(shortClient, request)
        return AppJson.decodeFromString<UsageResponse>(root.toString())
    }

    private suspend fun executeJson(client: OkHttpClient, request: Request): JsonObject =
        withContext(Dispatchers.IO) {
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val body = response.body?.string().orEmpty()
                        throw buildHttpException(response.code, body, response.header("Retry-After"))
                    }
                    val text = response.body?.string().orEmpty()
                    val parsed = runCatching {
                        AppJson.parseToJsonElement(text) as? JsonObject
                    }.getOrNull()
                    parsed ?: throw ApiException("OpenCode returned an unexpected response.")
                }
            } catch (e: IOException) {
                throw mapNetworkException(e)
            }
        }

    // ------------------------------------------------------------- Streaming

    fun streamCompletion(
        apiKey: String,
        model: ModelInfo,
        conversation: PreparedConversation,
        sessionId: String,
        maxTokensCap: Int = 16384
    ): Flow<StreamEvent> = channelFlow {
        val payload = ApiPayloads.build(model, conversation, maxTokensCap).toString()
        val requestBuilder = Request.Builder()
            .url(ApiPayloads.endpointUrl(model))
            .post(payload.toRequestBody(JSON_MEDIA))
            .header("Authorization", "Bearer ${apiKey.trim()}")
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .header("User-Agent", ModelCatalogKeys.USER_AGENT)
            .header("x-opencode-session", sessionId)
        if (model.protocol == ApiProtocol.MESSAGES) {
            requestBuilder.header("anthropic-version", "2023-06-01")
        }
        val call = client.newCall(requestBuilder.build())
        invokeOnClose { call.cancel() }

        withContext(Dispatchers.IO) {
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val errorBody = response.body?.string().orEmpty()
                        throw buildHttpException(response.code, errorBody, response.header("Retry-After"))
                    }
                    val contentType = response.header("Content-Type").orEmpty()
                    val source = response.body?.source()
                        ?: throw ApiException("OpenCode returned an empty response.")
                    val parser = ProtocolEventParser(model.protocol)

                    if (contentType.contains("application/json", ignoreCase = true)) {
                        val text = source.readUtf8()
                        val root = runCatching {
                            AppJson.parseToJsonElement(text) as? JsonObject
                        }.getOrNull() ?: throw ApiException("OpenCode returned an unexpected response.")
                        for (chunk in parser.parseFullResponse(root)) {
                            send(chunk)
                        }
                    } else {
                        val sse = SseEventParser()
                        while (!parser.isTerminal) {
                            val line = source.readUtf8Line() ?: break
                            val sseEvent = sse.feed(line) ?: continue
                            for (chunk in parser.parse(sseEvent)) {
                                send(chunk)
                            }
                        }
                        if (!parser.isTerminal) {
                            sse.finish()?.let { last ->
                                for (chunk in parser.parse(last)) {
                                    send(chunk)
                                }
                            }
                        }
                    }
                }
            } catch (e: IOException) {
                if (call.isCanceled() || !currentCoroutineContext().isActive) {
                    throw CancellationException("Generation cancelled")
                }
                throw mapNetworkException(e)
            }
        }
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        /** Maps `https://opencode.ai/inference/go` to the media inference root `.../inference`. */
        fun deriveInferenceRoot(rootUrl: String): String {
            val trimmed = rootUrl.trimEnd('/')
            return if (trimmed.endsWith("/go")) trimmed.dropLast(3) else MediaCatalogKeys.INFERENCE_ROOT
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}

internal fun mapNetworkException(error: IOException): ApiException = when (error) {
    is UnknownHostException -> ApiException(
        "No internet connection. Check your network and try again.",
        cause = error
    )

    is SocketTimeoutException -> ApiException(
        "The request timed out. Check your connection and try again.",
        cause = error
    )

    is SSLException -> ApiException(
        "Couldn't establish a secure connection to OpenCode. Check your network or VPN.",
        cause = error
    )

    is ConnectException -> ApiException(
        "Couldn't connect to OpenCode. Check your connection and try again.",
        cause = error
    )

    else -> ApiException(
        "Network error while contacting OpenCode. ${error.message.orEmpty().take(140)}".trim(),
        cause = error
    )
}

internal fun buildHttpException(
    statusCode: Int,
    body: String,
    retryAfterHeader: String?,
    media: Boolean = false
): ApiException {
    val (errorType, serverMessage) = parseErrorEnvelope(body)
    val detail = serverMessage?.trim()?.takeIf { it.isNotEmpty() }?.take(700)
    val retryAfter = parseRetryAfter(retryAfterHeader)

    val message = when (statusCode) {
        400 -> detail ?: "OpenCode rejected the request (HTTP 400)."
        401 -> buildString {
            append("Your OpenCode API key was rejected. Check or replace it in Settings.")
        }

        402 -> detail ?: if (media) {
            "Your OpenCode Console balance can't cover this request. Add credits at opencode.ai/console — Go plans don't include image and speech models."
        } else {
            "Insufficient balance on your OpenCode account."
        }

        403 -> detail ?: if (media) {
            "This key or workspace can't use that media model. Image and speech models are billed to your OpenCode Console balance and aren't covered by Go plans."
        } else {
            "This key can't use that model. Your OpenCode Go subscription may be inactive, or the model isn't included in your plan."
        }

        404 -> detail ?: if (media) {
            "Model or endpoint not found. Refresh the media model list and try again."
        } else {
            "Model or endpoint not found. Try refreshing the model list in Settings."
        }

        413 -> detail ?: "That request is too large. Remove an attachment or start a new chat."
        429 -> buildString {
            append(detail ?: "You've reached an OpenCode rate or usage limit.")
            if (retryAfter != null) {
                append(" Try again in ${formatRetryAfter(retryAfter)}.")
            } else {
                append(" Wait a moment and try again, or check your Go usage in Settings.")
            }
        }

        in 500..599 -> detail?.let { "OpenCode server error: $it" }
            ?: if (media) {
                "The media provider failed or is temporarily unavailable (HTTP $statusCode). Try again in a moment."
            } else {
                "OpenCode is having trouble right now (HTTP $statusCode). Please try again."
            }

        else -> detail ?: "Request failed (HTTP $statusCode)."
    }
    return ApiException(message, statusCode = statusCode, retryAfterSeconds = retryAfter)
}

internal fun parseErrorEnvelope(body: String): Pair<String?, String?> {
    val trimmed = body.trim()
    if (trimmed.isEmpty() || trimmed.startsWith("<")) return null to null
    val root = runCatching { AppJson.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
        ?: return null to trimmed.take(300)
    val errorElement = root["error"]
    val nestedMessage = (errorElement as? JsonObject)?.let { obj ->
        (obj["message"] as? JsonPrimitive)?.contentOrNull
            ?: (obj["error"] as? JsonPrimitive)?.contentOrNull
    }
    val directMessage = (errorElement as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        ?: (root["message"] as? JsonPrimitive)?.contentOrNull
        ?: (root["detail"] as? JsonPrimitive)?.contentOrNull
    val type = ((errorElement as? JsonObject)?.get("type") as? JsonPrimitive)?.contentOrNull
        ?: (root["type"] as? JsonPrimitive)?.contentOrNull
    return type to (nestedMessage ?: directMessage)
}

private fun parseRetryAfter(header: String?): Long? {
    val value = header?.trim() ?: return null
    return value.toLongOrNull()?.takeIf { it > 0 }
}

private fun formatRetryAfter(seconds: Long): String {
    return when {
        seconds < 60 -> "$seconds second${if (seconds == 1L) "" else "s"}"
        seconds < 3600 -> {
            val minutes = (seconds + 59) / 60
            "$minutes minute${if (minutes == 1L) "" else "s"}"
        }

        else -> {
            val hours = seconds / 3600
            val minutes = (seconds % 3600) / 60
            "$hours hour${if (hours == 1L) "" else "s"}" + if (minutes > 0) " $minutes min" else ""
        }
    }
}
