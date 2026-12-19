package com.opencodego.chat.data.model

object ModelCatalogKeys {
    const val DEFAULT_MODEL_ID = "deepseek-v4.1-flash"
    const val GO_ROOT = "https://opencode.ai/inference/go"
    const val USER_AGENT = "OpencodeGoChat/1.0 (Android)"
}

enum class TurnRole { USER, ASSISTANT }

sealed interface ResolvedPart {
    data class Text(val text: String) : ResolvedPart
    data class Image(val base64: String, val mimeType: String, val fileName: String) : ResolvedPart
    data class Pdf(val base64: String, val mimeType: String, val fileName: String) : ResolvedPart
}

data class ResolvedTurn(
    val role: TurnRole,
    val parts: List<ResolvedPart>
)

/**
 * A fully-resolved, protocol-independent conversation ready to be serialized for an API call.
 * Attachments have already been converted to base64 or extracted text.
 */
data class PreparedConversation(
    val systemPrompt: String?,
    val turns: List<ResolvedTurn>
)
