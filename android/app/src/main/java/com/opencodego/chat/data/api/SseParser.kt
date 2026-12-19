package com.opencodego.chat.data.api

import com.opencodego.chat.data.model.ApiException
import com.opencodego.chat.data.model.ApiProtocol
import com.opencodego.chat.data.model.AppJson
import com.opencodego.chat.data.model.StreamEvent
import com.opencodego.chat.data.model.UsageStats
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

data class SseEvent(
    val event: String?,
    val data: String
)

/**
 * Incremental Server-Sent Events parser. Feed it one line at a time (without the trailing newline).
 */
class SseEventParser {
    private val data = StringBuilder()
    private var eventName: String? = null

    fun feed(rawLine: String): SseEvent? {
        val line = rawLine.trimEnd('\r')
        if (line.isEmpty()) return flush()
        if (line.startsWith(":")) return null

        val colon = line.indexOf(':')
        val field: String
        val value: String
        if (colon < 0) {
            field = line
            value = ""
        } else {
            field = line.substring(0, colon)
            var raw = line.substring(colon + 1)
            if (raw.startsWith(" ")) raw = raw.substring(1)
            value = raw
        }
        when (field) {
            "event" -> eventName = value
            "data" -> {
                if (data.isNotEmpty()) data.append('\n')
                data.append(value)
            }
        }
        return null
    }

    fun finish(): SseEvent? = flush()

    private fun flush(): SseEvent? {
        if (data.isEmpty()) {
            eventName = null
            return null
        }
        val out = SseEvent(eventName, data.toString())
        data.setLength(0)
        eventName = null
        return out
    }
}

/**
 * Parses SSE events (or a non-streaming JSON response body) for a specific API protocol.
 */
class ProtocolEventParser(private val protocol: ApiProtocol) {
    private var finishReason: String? = null
    private var terminal = false

    val isTerminal: Boolean get() = terminal

    fun parse(event: SseEvent): List<StreamEvent> {
        val payload = event.data.trim()
        if (payload == "[DONE]") {
            if (terminal) return emptyList()
            terminal = true
            return listOf(StreamEvent.Finished(finishReason))
        }
        val root = runCatching { AppJson.parseToJsonElement(payload) as? JsonObject }.getOrNull()
        if (root == null) {
            if (event.event == "error") {
                throw ApiException(payload.ifBlank { "The server reported a streaming error." }.take(600))
            }
            return emptyList()
        }
        return when (protocol) {
            ApiProtocol.CHAT_COMPLETIONS -> parseChatCompletions(root)
            ApiProtocol.RESPONSES -> parseResponses(root)
            ApiProtocol.MESSAGES -> parseMessages(root)
            ApiProtocol.INTERACTIONS -> parseInteractions(root)
        }
    }

    /** Handles a plain JSON (non-streamed) API response. */
    fun parseFullResponse(root: JsonObject): List<StreamEvent> {
        root.errorMessageOrNull()?.let { throw ApiException(it) }
        val out = mutableListOf<StreamEvent>()
        when (protocol) {
            ApiProtocol.CHAT_COMPLETIONS -> {
                val choice = root.arr("choices")?.firstOrNull() as? JsonObject
                val message = choice?.obj("message")
                extractTextContent(message?.get("content"))?.takeIf { it.isNotEmpty() }
                    ?.let { out += StreamEvent.TextDelta(it) }
                (message?.str("reasoning_content") ?: message?.str("reasoning"))
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { out += StreamEvent.ReasoningDelta(it) }
                parseUsage(root.obj("usage"))?.let { out += StreamEvent.UsageUpdate(it) }
                finishReason = choice?.str("finish_reason")
            }

            ApiProtocol.RESPONSES -> {
                val text = root.str("output_text") ?: extractResponsesOutput(root)
                text?.takeIf { it.isNotEmpty() }?.let { out += StreamEvent.TextDelta(it) }
                parseUsage(root.obj("usage"))?.let { out += StreamEvent.UsageUpdate(it) }
                finishReason = root.str("status")
            }

            ApiProtocol.MESSAGES -> {
                root.arr("content")?.forEach { element ->
                    val block = element as? JsonObject ?: return@forEach
                    when (block.str("type")) {
                        "text" -> block.str("text")?.takeIf { it.isNotEmpty() }
                            ?.let { out += StreamEvent.TextDelta(it) }

                        "thinking" -> block.str("thinking")?.takeIf { it.isNotEmpty() }
                            ?.let { out += StreamEvent.ReasoningDelta(it) }
                    }
                }
                parseUsage(root.obj("usage"))?.let { out += StreamEvent.UsageUpdate(it) }
                finishReason = root.str("stop_reason")
            }

            ApiProtocol.INTERACTIONS -> {
                val text = root.str("output_text") ?: extractInteractionsText(root)
                text?.takeIf { it.isNotEmpty() }?.let { out += StreamEvent.TextDelta(it) }
                parseInteractionUsage(root.obj("usage"))?.let { out += StreamEvent.UsageUpdate(it) }
                finishReason = root.str("status")
            }
        }
        terminal = true
        out += StreamEvent.Finished(finishReason ?: "completed")
        return out
    }

    private fun parseChatCompletions(root: JsonObject): List<StreamEvent> {
        root.errorMessageOrNull()?.let { throw ApiException(it) }
        val out = mutableListOf<StreamEvent>()
        val choice = root.arr("choices")?.firstOrNull() as? JsonObject
        val delta = choice?.obj("delta")
        if (delta != null) {
            extractTextContent(delta["content"])?.takeIf { it.isNotEmpty() }
                ?.let { out += StreamEvent.TextDelta(it) }
            val reasoning = delta.str("reasoning_content")
                ?: delta.str("reasoning")
                ?: extractReasoningDetails(delta["reasoning_details"])
            reasoning?.takeIf { it.isNotEmpty() }?.let { out += StreamEvent.ReasoningDelta(it) }
        }
        choice?.str("finish_reason")?.let { finishReason = it }
        parseUsage(root.obj("usage"))?.let { out += StreamEvent.UsageUpdate(it) }
        return out
    }

    private fun parseResponses(root: JsonObject): List<StreamEvent> {
        val type = root.str("type") ?: return emptyList()
        val out = mutableListOf<StreamEvent>()
        when (type) {
            "response.output_text.delta" -> {
                root.str("delta")?.takeIf { it.isNotEmpty() }?.let { out += StreamEvent.TextDelta(it) }
            }

            "response.reasoning_summary_text.delta",
            "response.reasoning_text.delta",
            "response.reasoning_summary.delta",
            "response.reasoning.delta" -> {
                root.str("delta")?.takeIf { it.isNotEmpty() }?.let { out += StreamEvent.ReasoningDelta(it) }
            }

            "response.completed" -> {
                val response = root.obj("response")
                parseUsage(response?.obj("usage"))?.let { out += StreamEvent.UsageUpdate(it) }
                finishReason = response?.str("status") ?: "completed"
                if (!terminal) {
                    terminal = true
                    out += StreamEvent.Finished(finishReason)
                }
            }

            "response.incomplete" -> {
                val response = root.obj("response")
                parseUsage(response?.obj("usage"))?.let { out += StreamEvent.UsageUpdate(it) }
                val reason = response?.obj("incomplete_details")?.str("reason")
                val message = if (reason == "max_output_tokens" || reason == "max_tokens") {
                    "The response was cut off because it reached the maximum output length."
                } else {
                    "The response was incomplete. Please try again."
                }
                throw ApiException(message)
            }

            "response.failed" -> {
                val response = root.obj("response")
                throw ApiException(
                    response?.obj("error")?.str("message")
                        ?: root.obj("error")?.str("message")
                        ?: root.errorMessageOrNull()
                        ?: "The model failed to generate a response."
                )
            }

            "error" -> {
                throw ApiException(
                    root.errorMessageOrNull()
                        ?: root.str("message")
                        ?: "The server reported a streaming error."
                )
            }
        }
        return out
    }

    private fun parseMessages(root: JsonObject): List<StreamEvent> {
        val type = root.str("type") ?: return emptyList()
        val out = mutableListOf<StreamEvent>()
        when (type) {
            "message_start" -> {
                val usage = root.obj("message")?.obj("usage")
                parseUsage(usage)?.let { out += StreamEvent.UsageUpdate(it) }
            }

            "content_block_delta" -> {
                val delta = root.obj("delta") ?: return emptyList()
                when (delta.str("type")) {
                    "text_delta" -> delta.str("text")?.takeIf { it.isNotEmpty() }
                        ?.let { out += StreamEvent.TextDelta(it) }

                    "thinking_delta" -> delta.str("thinking")?.takeIf { it.isNotEmpty() }
                        ?.let { out += StreamEvent.ReasoningDelta(it) }
                }
            }

            "message_delta" -> {
                root.obj("delta")?.str("stop_reason")?.let { finishReason = it }
                parseUsage(root.obj("usage"))?.let { out += StreamEvent.UsageUpdate(it) }
            }

            "message_stop" -> {
                if (!terminal) {
                    terminal = true
                    out += StreamEvent.Finished(finishReason ?: "end_turn")
                }
            }

            "error" -> {
                throw ApiException(root.errorMessageOrNull() ?: "The server reported a streaming error.")
            }
        }
        return out
    }

    private fun parseInteractions(root: JsonObject): List<StreamEvent> {
        val type = root.str("event_type") ?: root.str("type") ?: return emptyList()
        val out = mutableListOf<StreamEvent>()
        when (type) {
            "step.delta" -> {
                val delta = root.obj("delta") ?: return emptyList()
                when (delta.str("type")) {
                    "text" -> delta.str("text")?.takeIf { it.isNotEmpty() }
                        ?.let { out += StreamEvent.TextDelta(it) }

                    "thought_summary" -> {
                        val summary = delta.obj("content")?.str("text") ?: delta.str("text")
                        summary?.takeIf { it.isNotEmpty() }?.let { out += StreamEvent.ReasoningDelta(it) }
                    }

                    "thought" -> delta.str("text")?.takeIf { it.isNotEmpty() }
                        ?.let { out += StreamEvent.ReasoningDelta(it) }
                }
            }

            "interaction.completed" -> {
                val interaction = root.obj("interaction")
                val status = interaction?.str("status")
                when (status) {
                    "failed" -> throw ApiException(interaction.errorMessageOrNull() ?: "The interaction failed.")
                    "incomplete" -> throw ApiException(
                        "The response was cut off before it finished. Try again or shorten your message."
                    )

                    "requires_action" -> throw ApiException(
                        "The model requested a tool action, which isn't supported in this chat."
                    )
                }
                parseInteractionUsage(interaction?.obj("usage"))?.let { out += StreamEvent.UsageUpdate(it) }
                finishReason = status ?: "completed"
                if (!terminal) {
                    terminal = true
                    out += StreamEvent.Finished(finishReason)
                }
            }

            "error" -> {
                throw ApiException(
                    root.obj("error")?.str("message")
                        ?: root.str("message")
                        ?: "The server reported a streaming error."
                )
            }
        }
        return out
    }

    private fun parseUsage(usage: JsonObject?): UsageStats? {
        if (usage == null) return null
        val input = usage.int("prompt_tokens") ?: usage.int("input_tokens")
        val output = usage.int("completion_tokens") ?: usage.int("output_tokens")
        val openCode = usage.obj("opencode")
        val cost = usage.dbl("cost") ?: openCode?.dbl("cost")
        val allowance = openCode?.dbl("allowance")
        if (input == null && output == null && cost == null && allowance == null) return null
        return UsageStats(
            inputTokens = input,
            outputTokens = output,
            costUsd = cost,
            allowanceUsd = allowance
        )
    }

    private fun parseInteractionUsage(usage: JsonObject?): UsageStats? {
        if (usage == null) return null
        val input = usage.int("total_input_tokens") ?: usage.int("input_tokens")
        val output = usage.int("total_output_tokens") ?: usage.int("output_tokens")
        val openCode = usage.obj("opencode")
        val cost = usage.dbl("cost") ?: openCode?.dbl("cost")
        val allowance = openCode?.dbl("allowance")
        if (input == null && output == null && cost == null && allowance == null) return null
        return UsageStats(
            inputTokens = input,
            outputTokens = output,
            costUsd = cost,
            allowanceUsd = allowance
        )
    }

    private fun extractResponsesOutput(root: JsonObject): String? {
        val chunks = mutableListOf<String>()
        root.arr("output")?.forEach { element ->
            val item = element as? JsonObject ?: return@forEach
            if (item.str("type") == "message") {
                item.arr("content")?.forEach { contentElement ->
                    val content = contentElement as? JsonObject ?: return@forEach
                    if (content.str("type") == "output_text" || content.str("type") == "text") {
                        content.str("text")?.let { chunks += it }
                    }
                }
            }
        }
        return chunks.joinToString("").ifEmpty { null }
    }

    private fun extractInteractionsText(root: JsonObject): String? {
        val chunks = mutableListOf<String>()
        root.arr("steps")?.forEach { element ->
            val step = element as? JsonObject ?: return@forEach
            if (step.str("type") == "model_output") {
                step.arr("content")?.forEach { contentElement ->
                    val content = contentElement as? JsonObject ?: return@forEach
                    if (content.str("type") == "text") {
                        content.str("text")?.let { chunks += it }
                    }
                }
            }
        }
        return chunks.joinToString("").ifEmpty { null }
    }

    private fun extractReasoningDetails(element: JsonElement?): String? {
        val array = element as? JsonArray ?: return null
        val parts = array.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            obj.str("text") ?: obj.str("summary")
        }
        return parts.joinToString("").ifEmpty { null }
    }

    private fun extractTextContent(element: JsonElement?): String? = when (element) {
        is JsonPrimitive -> if (element.isString) element.contentOrNull else null
        is JsonArray -> element.mapNotNull { item ->
            when (item) {
                is JsonPrimitive -> item.takeIf { it.isString }?.contentOrNull
                is JsonObject -> item.str("text") ?: item.str("content")
                else -> null
            }
        }.joinToString("").ifEmpty { null }

        else -> null
    }
}

internal fun JsonObject.str(key: String): String? {
    val primitive = this[key] as? JsonPrimitive ?: return null
    return primitive.contentOrNull
}

private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.dbl(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

/** Returns a human-readable message if this JSON object is an error envelope. */
internal fun JsonObject.errorMessageOrNull(): String? {
    val errorElement = this["error"] ?: return null
    return when (errorElement) {
        is JsonObject -> errorElement.str("message") ?: errorElement.str("error") ?: errorElement.str("type")
        is JsonPrimitive -> errorElement.takeIf { it.isString }?.contentOrNull
        else -> null
    }
}
