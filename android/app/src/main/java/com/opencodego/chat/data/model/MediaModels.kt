package com.opencodego.chat.data.model

import kotlinx.serialization.Serializable

/** Model families exposed by the OpenCode inference media endpoints. */
@Serializable
enum class MediaKind { IMAGE, SPEECH, TRANSCRIPTION }

@Serializable
enum class ImageApiFamily { OPENAI, GOOGLE, XAI, OPENROUTER }

data class ImageGenerationOptions(
    val aspectRatio: String = "1:1",
    val size: String = "1K",
    val quality: String = "auto"
)

data class ImageOptionChoices(
    val aspectRatios: List<String>,
    val sizes: List<String>,
    val qualities: List<String>
)

data class ImageReference(
    val bytes: ByteArray,
    val mimeType: String,
    val fileName: String
)

data class GeneratedImage(
    val bytes: ByteArray,
    val mimeType: String
)

data class ImageGenerationResult(
    val images: List<GeneratedImage>,
    val text: String = "",
    val costUsd: Double? = null
)

@Serializable
data class SpeechFormat(
    val requestName: String,
    val mimeType: String,
    val extension: String
)

data class SpeechAudio(
    val bytes: ByteArray,
    val mimeType: String,
    val format: SpeechFormat
)

/**
 * A non-chat model from `https://opencode.ai/inference/v1/models` (image, speech or
 * transcription). Media models are billed to the OpenCode Console balance and are not covered by
 * Go plans, so they use `/inference/...` base URLs instead of the `/inference/go/...` ones.
 */
@Serializable
data class MediaModel(
    val id: String,
    val name: String,
    val kind: MediaKind,
    val description: String = "",
    val baseUrl: String = "",
    val inputMimeTypes: List<String> = emptyList(),
    val outputMimeTypes: List<String> = emptyList(),
    val priceLabel: String = "",
    val supportsImageInput: Boolean = false,
    val maxReferenceImages: Int = 0
) {
    val imageFamily: ImageApiFamily
        get() {
            val base = baseUrl.lowercase()
            return when {
                "/google/" in base || "v1beta" in base -> ImageApiFamily.GOOGLE
                "/xai/" in base -> ImageApiFamily.XAI
                "/openrouter/" in base -> ImageApiFamily.OPENROUTER
                else -> ImageApiFamily.OPENAI
            }
        }

    val supportsImageReferences: Boolean
        get() = kind == MediaKind.IMAGE && supportsImageInput && maxReferenceImages > 0

    fun preferredSpeechFormat(): SpeechFormat {
        val outputs = outputMimeTypes
        return when {
            "audio/mpeg" in outputs || outputs.isEmpty() ->
                SpeechFormat("mp3", "audio/mpeg", "mp3")
            "audio/wav" in outputs || "audio/x-wav" in outputs ->
                SpeechFormat("wav", "audio/wav", "wav")
            "audio/ogg" in outputs || "audio/opus" in outputs ->
                SpeechFormat("opus", "audio/ogg", "opus")
            "audio/flac" in outputs ->
                SpeechFormat("flac", "audio/flac", "flac")
            "audio/aac" in outputs ->
                SpeechFormat("aac", "audio/aac", "aac")
            else -> SpeechFormat("mp3", "audio/mpeg", "mp3")
        }
    }

    fun imageOptionChoices(): ImageOptionChoices = when (imageFamily) {
        ImageApiFamily.OPENAI -> ImageOptionChoices(
            aspectRatios = listOf("Auto", "1:1", "16:9", "9:16", "3:2", "2:3"),
            sizes = emptyList(),
            qualities = listOf("auto", "low", "medium", "high")
        )

        ImageApiFamily.GOOGLE -> ImageOptionChoices(
            aspectRatios = listOf("Auto", "1:1", "16:9", "9:16", "4:3", "3:4", "3:2", "2:3"),
            sizes = listOf("Auto", "1K", "2K", "4K"),
            qualities = emptyList()
        )

        ImageApiFamily.XAI -> ImageOptionChoices(
            aspectRatios = listOf("Auto", "1:1", "16:9", "9:16", "3:2", "2:3"),
            sizes = listOf("Auto", "1K", "2K"),
            qualities = listOf("auto", "low", "medium")
        )

        ImageApiFamily.OPENROUTER -> ImageOptionChoices(
            aspectRatios = listOf("Auto", "1:1", "16:9", "9:16", "3:2", "2:3"),
            sizes = listOf("Auto", "1K", "1.5K", "2K"),
            qualities = emptyList()
        )
    }

    fun recommendedVoice(): String = when (id) {
        "grok-voice-tts-1.0" -> "eve"
        "sonic-3" -> "helpful woman"
        "kokoro-82m" -> "af_heart"
        "gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts" -> "Kore"
        "voxtral-tts-3" -> "en_paul_neutral"
        else -> ""
    }

    fun voiceSuggestions(): List<String> = when (id) {
        "grok-voice-tts-1.0" -> listOf("eve", "ara", "rex", "sal", "leo", "una")
        "sonic-3" -> listOf(
            "helpful woman", "friendly sidekick", "calm lady", "reading lady",
            "newsman", "british reading lady"
        )

        "kokoro-82m" -> listOf(
            "af_heart", "af_bella", "af_nicole", "am_michael", "bf_emma", "bm_george"
        )

        "gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts" -> listOf(
            "Kore", "Puck", "Charon", "Aoede", "Fenrir", "Zephyr"
        )

        "voxtral-tts-3" -> listOf(
            "en_paul_neutral", "gb_jane_neutral", "gb_oliver_neutral",
            "voice_478", "voice_447", "fr_marie_neutral"
        )

        else -> emptyList()
    }

    fun resolveVoice(requested: String?): String {
        val cleaned = requested?.trim().orEmpty()
        return cleaned.ifEmpty { recommendedVoice() }
    }
}

object MediaCatalogKeys {
    const val INFERENCE_ROOT = "https://opencode.ai/inference"
    const val DEFAULT_IMAGE_MODEL_ID = "gemini-nano-banana-2.1"
    const val DEFAULT_SPEECH_MODEL_ID = "grok-voice-tts-1.0"
    const val DEFAULT_SPEECH_VOICE = "eve"
    const val DEFAULT_TRANSCRIPTION_MODEL_ID = "whisper-large-v3-turbo"
    const val MAX_DICTATION_BYTES = 25L * 1024L * 1024L
    const val MAX_TTS_CHARS = 60_000
}

fun ImageGenerationOptions.normalizedFor(model: MediaModel): ImageGenerationOptions {
    val choices = model.imageOptionChoices()
    val aspect = aspectRatio.takeIf { it in choices.aspectRatios }
        ?: choices.aspectRatios.firstOrNull { it == "1:1" }
        ?: choices.aspectRatios.first()
    val size = if (choices.sizes.isEmpty()) {
        "Auto"
    } else {
        size.takeIf { it in choices.sizes }
            ?: choices.sizes.firstOrNull { it == "1K" }
            ?: choices.sizes.first()
    }
    val quality = if (choices.qualities.isEmpty()) {
        "auto"
    } else {
        quality.takeIf { it in choices.qualities } ?: "auto"
    }
    return ImageGenerationOptions(aspectRatio = aspect, size = size, quality = quality)
}

fun ImageGenerationOptions.summaryFor(model: MediaModel): String {
    val normalized = normalizedFor(model)
    val choices = model.imageOptionChoices()
    val parts = mutableListOf<String>()
    parts += normalized.aspectRatio
    if (choices.sizes.isNotEmpty()) parts += normalized.size
    if (choices.qualities.isNotEmpty() && normalized.quality != "auto") {
        parts += normalized.quality.replaceFirstChar { it.uppercase() }
    }
    return parts.joinToString(" · ")
}

fun mediaModelName(models: List<MediaModel>, id: String?): String =
    id?.let { modelId -> models.firstOrNull { it.id == modelId }?.name } ?: id.orEmpty()
