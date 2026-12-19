package com.opencodego.chat.data.api

import com.opencodego.chat.data.model.ApiProtocol
import com.opencodego.chat.data.model.ModelInfo
import com.opencodego.chat.data.model.PreparedConversation
import com.opencodego.chat.data.model.ResolvedPart
import com.opencodego.chat.data.model.ResolvedTurn
import com.opencodego.chat.data.model.TurnRole
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Builds request JSON for each API family used by OpenCode Go:
 * OpenAI Chat Completions, OpenAI Responses, Anthropic Messages and Gemini Interactions.
 */
object ApiPayloads {

    fun endpointUrl(model: ModelInfo): String {
        val base = model.baseUrl.trimEnd('/')
        return when (model.protocol) {
            ApiProtocol.CHAT_COMPLETIONS -> "$base/chat/completions"
            ApiProtocol.RESPONSES -> "$base/responses"
            ApiProtocol.MESSAGES -> "$base/messages"
            ApiProtocol.INTERACTIONS -> "$base/interactions"
        }
    }

    fun build(
        model: ModelInfo,
        conversation: PreparedConversation,
        maxTokensCap: Int = 16384
    ): JsonObject = when (model.protocol) {
        ApiProtocol.CHAT_COMPLETIONS -> buildChatCompletions(model, conversation)
        ApiProtocol.RESPONSES -> buildResponses(model, conversation)
        ApiProtocol.MESSAGES -> buildMessages(model, conversation, maxTokensCap)
        ApiProtocol.INTERACTIONS -> buildInteractions(model, conversation)
    }

    private fun buildChatCompletions(model: ModelInfo, conversation: PreparedConversation): JsonObject =
        buildJsonObject {
            put("model", model.id)
            put("stream", true)
            putJsonObject("stream_options") {
                put("include_usage", true)
            }
            putJsonArray("messages") {
                conversation.systemPrompt?.takeIf { it.isNotBlank() }?.let { prompt ->
                    addJsonObject {
                        put("role", "system")
                        put("content", prompt)
                    }
                }
                for (turn in conversation.turns) {
                    if (turn.role == TurnRole.ASSISTANT) {
                        addJsonObject {
                            put("role", "assistant")
                            put("content", turn.textOnly())
                        }
                    } else {
                        addJsonObject {
                            put("role", "user")
                            val hasRichParts = turn.parts.any { it !is ResolvedPart.Text }
                            if (!hasRichParts) {
                                put("content", turn.textOnly())
                            } else {
                                putJsonArray("content") {
                                    for (part in turn.parts) {
                                        when (part) {
                                            is ResolvedPart.Text -> addJsonObject {
                                                put("type", "text")
                                                put("text", part.text)
                                            }

                                            is ResolvedPart.Image -> addJsonObject {
                                                put("type", "image_url")
                                                putJsonObject("image_url") {
                                                    put("url", dataUrl(part))
                                                }
                                            }

                                            is ResolvedPart.Pdf -> addJsonObject {
                                                put("type", "text")
                                                put("text", "[Attached PDF: ${part.fileName}]")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

    private fun buildResponses(model: ModelInfo, conversation: PreparedConversation): JsonObject =
        buildJsonObject {
            put("model", model.id)
            put("stream", true)
            put("store", false)
            conversation.systemPrompt?.takeIf { it.isNotBlank() }?.let { put("instructions", it) }
            putJsonArray("input") {
                for (turn in conversation.turns) {
                    if (turn.role == TurnRole.ASSISTANT) {
                        addJsonObject {
                            put("role", "assistant")
                            put("content", turn.textOnly())
                        }
                    } else {
                        addJsonObject {
                            put("role", "user")
                            putJsonArray("content") {
                                for (part in turn.parts) {
                                    when (part) {
                                        is ResolvedPart.Text -> addJsonObject {
                                            put("type", "input_text")
                                            put("text", part.text)
                                        }

                                        is ResolvedPart.Image -> addJsonObject {
                                            put("type", "input_image")
                                            put("image_url", dataUrl(part))
                                        }

                                        is ResolvedPart.Pdf -> addJsonObject {
                                            put("type", "input_file")
                                            put("filename", part.fileName)
                                            put("file_data", dataUrl(part))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

    private fun buildMessages(
        model: ModelInfo,
        conversation: PreparedConversation,
        maxTokensCap: Int
    ): JsonObject = buildJsonObject {
        put("model", model.id)
        val declaredMax = model.maxOutput?.takeIf { it > 0 } ?: 8192
        put("max_tokens", declaredMax.coerceAtMost(maxTokensCap))
        put("stream", true)
        conversation.systemPrompt?.takeIf { it.isNotBlank() }?.let { put("system", it) }
        putJsonArray("messages") {
            for (turn in conversation.turns) {
                if (turn.role == TurnRole.ASSISTANT) {
                    addJsonObject {
                        put("role", "assistant")
                        put("content", turn.textOnly())
                    }
                } else {
                    addJsonObject {
                        put("role", "user")
                        putJsonArray("content") {
                            for (part in turn.parts) {
                                when (part) {
                                    is ResolvedPart.Text -> addJsonObject {
                                        put("type", "text")
                                        put("text", part.text)
                                    }

                                    is ResolvedPart.Image -> addJsonObject {
                                        put("type", "image")
                                        putJsonObject("source") {
                                            put("type", "base64")
                                            put("media_type", part.mimeType)
                                            put("data", part.base64)
                                        }
                                    }

                                    is ResolvedPart.Pdf -> addJsonObject {
                                        put("type", "document")
                                        putJsonObject("source") {
                                            put("type", "base64")
                                            put("media_type", "application/pdf")
                                            put("data", part.base64)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun buildInteractions(model: ModelInfo, conversation: PreparedConversation): JsonObject =
        buildJsonObject {
            put("model", model.id)
            put("stream", true)
            put("store", false)
            conversation.systemPrompt?.takeIf { it.isNotBlank() }?.let { put("system_instruction", it) }
            putJsonArray("input") {
                for (turn in conversation.turns) {
                    if (turn.role == TurnRole.ASSISTANT) {
                        addJsonObject {
                            put("type", "model_output")
                            putJsonArray("content") {
                                addJsonObject {
                                    put("type", "text")
                                    put("text", turn.textOnly())
                                }
                            }
                        }
                    } else {
                        addJsonObject {
                            put("type", "user_input")
                            putJsonArray("content") {
                                for (part in turn.parts) {
                                    when (part) {
                                        is ResolvedPart.Text -> addJsonObject {
                                            put("type", "text")
                                            put("text", part.text)
                                        }

                                        is ResolvedPart.Image -> addJsonObject {
                                            put("type", "image")
                                            put("data", part.base64)
                                            put("mime_type", part.mimeType)
                                        }

                                        is ResolvedPart.Pdf -> addJsonObject {
                                            put("type", "document")
                                            put("data", part.base64)
                                            put("mime_type", "application/pdf")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

    private fun dataUrl(part: ResolvedPart.Image): String =
        "data:${part.mimeType};base64,${part.base64}"

    private fun dataUrl(part: ResolvedPart.Pdf): String =
        "data:${part.mimeType.ifBlank { "application/pdf" }};base64,${part.base64}"

    private fun ResolvedTurn.textOnly(): String =
        parts.filterIsInstance<ResolvedPart.Text>().joinToString("\n\n") { it.text }
}
