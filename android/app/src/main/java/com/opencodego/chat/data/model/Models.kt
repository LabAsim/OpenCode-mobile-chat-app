package com.opencodego.chat.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val AppJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    isLenient = true
    coerceInputValues = true
}

@Serializable
enum class AttachmentKind { IMAGE, PDF, TEXT, DOCX }

@Serializable
data class Attachment(
    val id: String,
    val fileName: String,
    val mimeType: String,
    /** Path relative to filesDir, e.g. attachments/<uuid>.jpg */
    val localPath: String,
    val sizeBytes: Long,
    val kind: AttachmentKind
)

@Serializable
enum class ApiProtocol {
    CHAT_COMPLETIONS,
    RESPONSES,
    MESSAGES,
    INTERACTIONS;

    companion object {
        val SUPPORTED_KEYS = listOf("chat-completions", "responses", "messages", "interactions")

        fun fromApiKey(key: String?): ApiProtocol? = when (key) {
            "chat-completions" -> CHAT_COMPLETIONS
            "responses" -> RESPONSES
            "messages" -> MESSAGES
            "interactions" -> INTERACTIONS
            else -> null
        }

        fun key(protocol: ApiProtocol): String = when (protocol) {
            CHAT_COMPLETIONS -> "chat-completions"
            RESPONSES -> "responses"
            MESSAGES -> "messages"
            INTERACTIONS -> "interactions"
        }
    }
}

@Serializable
data class ModelInfo(
    val id: String,
    val name: String,
    val description: String = "",
    val protocol: ApiProtocol = ApiProtocol.CHAT_COMPLETIONS,
    val baseUrl: String = "",
    val supportsImages: Boolean = false,
    val supportsPdf: Boolean = false,
    val supportsReasoning: Boolean = false,
    val contextWindow: Int? = null,
    val maxOutput: Int? = null,
    val inputPricePerM: Double? = null,
    val outputPricePerM: Double? = null,
    val featured: Boolean = false,
    val free: Boolean = false,
    val goMonthlyLimit: Double? = null
) {
    val contextLabel: String
        get() {
            val ctx = contextWindow ?: return ""
            return when {
                ctx >= 1_000_000 -> {
                    val millions = ctx / 1_000_000.0
                    if (millions % 1.0 == 0.0) "${millions.toInt()}M context" else "%.1fM context".format(millions)
                }
                ctx >= 1000 -> "${ctx / 1000}K context"
                else -> "$ctx context"
            }
        }

    val goLimitLabel: String?
        get() = when {
            free -> "Free"
            goMonthlyLimit != null && goMonthlyLimit > 0 -> {
                val limit = goMonthlyLimit
                if (limit % 1.0 == 0.0) "$${limit.toInt()} Go usage / mo" else "$${"%.2f".format(limit)} Go usage / mo"
            }
            else -> null
        }
}

data class UsageStats(
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val costUsd: Double? = null,
    val allowanceUsd: Double? = null
) {
    fun merge(other: UsageStats): UsageStats = UsageStats(
        inputTokens = other.inputTokens ?: inputTokens,
        outputTokens = other.outputTokens ?: outputTokens,
        costUsd = other.costUsd ?: costUsd,
        allowanceUsd = other.allowanceUsd ?: allowanceUsd
    )
}

sealed interface StreamEvent {
    data class TextDelta(val text: String) : StreamEvent
    data class ReasoningDelta(val text: String) : StreamEvent
    data class UsageUpdate(val usage: UsageStats) : StreamEvent
    data class Finished(val finishReason: String? = null) : StreamEvent
}

class ApiException(
    message: String,
    val statusCode: Int? = null,
    val retryAfterSeconds: Long? = null,
    cause: Throwable? = null
) : Exception(message, cause)

class UserFacingException(message: String, cause: Throwable? = null) : Exception(message, cause)
