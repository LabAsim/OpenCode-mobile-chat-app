package com.opencodego.chat.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ModelsResponse(
    val data: List<RemoteModel> = emptyList()
)

@Serializable
data class RemoteModel(
    val id: String,
    val name: String? = null,
    val description: String? = null,
    val type: String? = null,
    val modalities: RemoteModalities? = null,
    val capabilities: RemoteCapabilities? = null,
    val limit: RemoteLimit? = null,
    val cost: RemoteCost? = null,
    val api: Map<String, RemoteApiEndpoint> = emptyMap(),
    @SerialName("recommended_api") val recommendedApi: String? = null,
    val go: RemoteGo? = null
) {
    /**
     * Converts this OpenCode model metadata entry into the app's compact model descriptor.
     * Only chat models speaking a supported protocol are returned.
     */
    fun toModelInfo(defaultRootUrl: String = "https://opencode.ai/inference/go"): ModelInfo? {
        if (type != null && type != "chat") return null

        var apiKey = recommendedApi?.takeIf { it in ApiProtocol.SUPPORTED_KEYS && api.containsKey(it) }
        if (apiKey == null) {
            apiKey = ApiProtocol.SUPPORTED_KEYS.firstOrNull { api.containsKey(it) }
        }
        val protocol = ApiProtocol.fromApiKey(apiKey) ?: return null
        if (type == null) return null

        val endpoint = api[apiKey]
        val baseUrl = endpoint?.baseUrl?.takeIf { it.isNotBlank() } ?: defaultBaseUrl(defaultRootUrl, protocol)
        val inputs = modalities?.input.orEmpty()
        val textCost = cost?.text
        val inputPrice = textCost?.input?.price
        val outputPrice = textCost?.output?.price

        return ModelInfo(
            id = id,
            name = name?.takeIf { it.isNotBlank() } ?: id,
            description = description.orEmpty(),
            protocol = protocol,
            baseUrl = baseUrl,
            supportsImages = inputs.any { it.startsWith("image/") },
            supportsPdf = inputs.any { it == "application/pdf" },
            supportsReasoning = capabilities?.reasoning?.supported == true,
            contextWindow = limit?.context,
            maxOutput = limit?.output,
            inputPricePerM = inputPrice,
            outputPricePerM = outputPrice,
            featured = go?.featured == true,
            free = inputPrice == 0.0 && outputPrice == 0.0,
            goMonthlyLimit = go?.monthlyUsage?.go?.toDouble()
        )
    }

    /**
     * Converts an OpenCode media model entry (image, speech or transcription) into the app's
     * descriptor. Chat, embedding, decision and video entries return null.
     */
    fun toMediaModel(inferenceRootUrl: String = MediaCatalogKeys.INFERENCE_ROOT): MediaModel? {
        val mediaKind = when (type) {
            "image" -> MediaKind.IMAGE
            "speech" -> MediaKind.SPEECH
            "transcription" -> MediaKind.TRANSCRIPTION
            else -> return null
        }
        val preferredApi = when (mediaKind) {
            MediaKind.IMAGE -> listOf("images", "generate-content")
            MediaKind.SPEECH -> listOf("speech")
            MediaKind.TRANSCRIPTION -> listOf("transcriptions")
        }
        val endpoint = preferredApi.firstNotNullOfOrNull { key ->
            api[key]?.baseUrl?.takeIf { it.isNotBlank() }
        } ?: defaultMediaBaseUrl(inferenceRootUrl, mediaKind)
        val inputs = modalities?.input.orEmpty()
        val outputs = modalities?.output.orEmpty()
        val supportsImage = inputs.any { it.startsWith("image/") }
        val maxReferences = if (mediaKind == MediaKind.IMAGE && supportsImage) {
            when {
                "/xai/" in endpoint -> 5
                "/openai/" in endpoint -> 16
                else -> 10
            }
        } else {
            0
        }
        return MediaModel(
            id = id,
            name = name?.takeIf { it.isNotBlank() } ?: id,
            kind = mediaKind,
            description = description.orEmpty(),
            baseUrl = endpoint,
            inputMimeTypes = inputs,
            outputMimeTypes = outputs,
            priceLabel = mediaPriceLabel(mediaKind, cost),
            supportsImageInput = supportsImage,
            maxReferenceImages = maxReferences
        )
    }

    private fun defaultMediaBaseUrl(rootUrl: String, kind: MediaKind): String {
        val root = rootUrl.trimEnd('/')
        return "$root/openai/v1"
    }

    private fun mediaPriceLabel(kind: MediaKind, cost: RemoteCost?): String {
        if (cost == null) return ""
        return when (kind) {
            MediaKind.IMAGE -> {
                val output = cost.image?.output
                val amount = output?.price ?: return ""
                if (output.unit == "image") {
                    formatPrice(amount) + " / image"
                } else {
                    formatPrice(amount) + " / 1M image tokens"
                }
            }

            MediaKind.SPEECH -> {
                val input = cost.text?.input
                val amount = input?.price ?: return ""
                if (input.unit == "character") {
                    formatPrice(amount) + " / 1M chars"
                } else {
                    "Token-priced"
                }
            }

            MediaKind.TRANSCRIPTION -> {
                val input = cost.audio?.input
                val amount = input?.price ?: return ""
                if (input.unit == "minute") {
                    formatPrice(amount) + " / min"
                } else {
                    "Token-priced"
                }
            }
        }
    }

    private fun formatPrice(value: Double): String {
        val decimals = when {
            value >= 1.0 -> 2
            value >= 0.01 -> 2
            value >= 0.001 -> 4
            else -> 6
        }
        val formatted = String.format(java.util.Locale.US, "%.${decimals}f", value)
        val trimmed = if (decimals > 2) formatted.trimEnd('0').trimEnd('.') else formatted
        return "$" + trimmed
    }

    private fun defaultBaseUrl(rootUrl: String, protocol: ApiProtocol): String {
        val root = rootUrl.trimEnd('/')
        return when (protocol) {
            ApiProtocol.CHAT_COMPLETIONS, ApiProtocol.RESPONSES -> "$root/openai/v1"
            ApiProtocol.MESSAGES -> "$root/anthropic/v1"
            ApiProtocol.INTERACTIONS -> "$root/google/v1beta"
        }
    }
}

@Serializable
data class RemoteModalities(
    val input: List<String> = emptyList(),
    val output: List<String> = emptyList()
)

@Serializable
data class RemoteCapabilities(
    val reasoning: RemoteReasoning? = null
)

@Serializable
data class RemoteReasoning(
    val supported: Boolean = false
)

@Serializable
data class RemoteLimit(
    val context: Int? = null,
    val output: Int? = null
)

@Serializable
data class RemoteCost(
    val text: RemoteTextCost? = null,
    val image: RemoteMediaCost? = null,
    val audio: RemoteMediaCost? = null
)

@Serializable
data class RemoteMediaCost(
    val input: RemotePrice? = null,
    val output: RemotePrice? = null
)

@Serializable
data class RemoteTextCost(
    val input: RemotePrice? = null,
    val output: RemotePrice? = null
)

@Serializable
data class RemotePrice(
    val price: Double? = null,
    val unit: String? = null
)

@Serializable
data class RemoteApiEndpoint(
    @SerialName("base_url") val baseUrl: String? = null
)

@Serializable
data class RemoteGo(
    @SerialName("monthly_usage") val monthlyUsage: RemoteGoUsage? = null,
    val training: Boolean? = null,
    val zdr: Boolean? = null,
    val featured: Boolean? = null
)

@Serializable
data class RemoteGoUsage(
    val go: Int? = null,
    @SerialName("go-plus") val goPlus: Int? = null,
    @SerialName("go-teams") val goTeams: Int? = null
)

@Serializable
data class UsageResponse(
    val usage: UsageMeters = UsageMeters()
)

@Serializable
data class UsageMeters(
    val rolling: UsageMeter? = null,
    val weekly: UsageMeter? = null,
    val monthly: UsageMeter? = null
)

@Serializable
data class UsageMeter(
    val status: String = "ok",
    val percent: Double = 0.0,
    @SerialName("resetsAt") val resetsAt: String? = null
)
