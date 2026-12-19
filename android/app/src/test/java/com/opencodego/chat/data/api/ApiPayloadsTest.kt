package com.opencodego.chat.data.api

import com.opencodego.chat.data.model.ApiProtocol
import com.opencodego.chat.data.model.ModelInfo
import com.opencodego.chat.data.model.PreparedConversation
import com.opencodego.chat.data.model.ResolvedPart
import com.opencodego.chat.data.model.ResolvedTurn
import com.opencodego.chat.data.model.TurnRole
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiPayloadsTest {

    private fun model(protocol: ApiProtocol, maxOutput: Int? = 64000) = ModelInfo(
        id = "test-model",
        name = "Test Model",
        protocol = protocol,
        baseUrl = when (protocol) {
            ApiProtocol.CHAT_COMPLETIONS, ApiProtocol.RESPONSES -> "https://opencode.ai/inference/go/openai/v1"
            ApiProtocol.MESSAGES -> "https://opencode.ai/inference/go/anthropic/v1"
            ApiProtocol.INTERACTIONS -> "https://opencode.ai/inference/go/google/v1beta"
        },
        maxOutput = maxOutput,
        supportsImages = true,
        supportsPdf = true
    )

    private val richConversation = PreparedConversation(
        systemPrompt = "Be brief.",
        turns = listOf(
            ResolvedTurn(
                TurnRole.USER,
                listOf(
                    ResolvedPart.Text("What is in this photo?"),
                    ResolvedPart.Image("QUJD", "image/jpeg", "photo.jpg")
                )
            ),
            ResolvedTurn(TurnRole.ASSISTANT, listOf(ResolvedPart.Text("A cat."))),
            ResolvedTurn(
                TurnRole.USER,
                listOf(
                    ResolvedPart.Text("Summarize this PDF."),
                    ResolvedPart.Pdf("UERG", "application/pdf", "doc.pdf")
                )
            )
        )
    )

    @Test
    fun endpointUrlsMatchProtocols() {
        assertEquals(
            "https://opencode.ai/inference/go/openai/v1/chat/completions",
            ApiPayloads.endpointUrl(model(ApiProtocol.CHAT_COMPLETIONS))
        )
        assertEquals(
            "https://opencode.ai/inference/go/openai/v1/responses",
            ApiPayloads.endpointUrl(model(ApiProtocol.RESPONSES))
        )
        assertEquals(
            "https://opencode.ai/inference/go/anthropic/v1/messages",
            ApiPayloads.endpointUrl(model(ApiProtocol.MESSAGES))
        )
        assertEquals(
            "https://opencode.ai/inference/go/google/v1beta/interactions",
            ApiPayloads.endpointUrl(model(ApiProtocol.INTERACTIONS))
        )
    }

    @Test
    fun chatCompletionsBuildsSystemUserAssistantAndImageParts() {
        val payload = ApiPayloads.build(model(ApiProtocol.CHAT_COMPLETIONS), richConversation)
        assertEquals("test-model", payload["model"]!!.jsonPrimitive.content)
        assertTrue(payload["stream"]!!.jsonPrimitive.boolean)
        assertTrue(payload["stream_options"]!!.jsonObject["include_usage"]!!.jsonPrimitive.boolean)

        val messages = payload["messages"]!!.jsonArray
        assertEquals(4, messages.size)
        assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("Be brief.", messages[0].jsonObject["content"]!!.jsonPrimitive.content)

        val firstUser = messages[1].jsonObject
        assertEquals("user", firstUser["role"]!!.jsonPrimitive.content)
        val parts = firstUser["content"]!!.jsonArray
        assertEquals("text", parts[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("image_url", parts[1].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(
            "data:image/jpeg;base64,QUJD",
            parts[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content
        )

        val assistant = messages[2].jsonObject
        assertEquals("assistant", assistant["role"]!!.jsonPrimitive.content)
        assertEquals("A cat.", assistant["content"]!!.jsonPrimitive.content)

        val lastUser = messages[3].jsonObject["content"]!!.jsonArray
        assertEquals("Summarize this PDF.", lastUser[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("text", lastUser[1].jsonObject["type"]!!.jsonPrimitive.content)
        assertTrue(lastUser[1].jsonObject["text"]!!.jsonPrimitive.content.contains("doc.pdf"))
    }

    @Test
    fun chatCompletionsUsesPlainStringForTextOnlyTurnsAndOmitsBlankSystem() {
        val conversation = PreparedConversation(
            systemPrompt = null,
            turns = listOf(
                ResolvedTurn(TurnRole.USER, listOf(ResolvedPart.Text("Hello"))),
                ResolvedTurn(TurnRole.ASSISTANT, listOf(ResolvedPart.Text("Hi"))),
                ResolvedTurn(TurnRole.USER, listOf(ResolvedPart.Text("How are you?")))
            )
        )
        val payload = ApiPayloads.build(model(ApiProtocol.CHAT_COMPLETIONS), conversation)
        val messages = payload["messages"]!!.jsonArray
        assertEquals(3, messages.size)
        assertEquals("Hello", messages[0].jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals("How are you?", messages[2].jsonObject["content"]!!.jsonPrimitive.content)
    }

    @Test
    fun responsesBuildsInputTextImageAndFileParts() {
        val payload = ApiPayloads.build(model(ApiProtocol.RESPONSES), richConversation)
        assertEquals("Be brief.", payload["instructions"]!!.jsonPrimitive.content)
        assertTrue(payload["stream"]!!.jsonPrimitive.boolean)
        assertFalse(payload["store"]!!.jsonPrimitive.boolean)

        val input = payload["input"]!!.jsonArray
        assertEquals(3, input.size)
        val first = input[0].jsonObject
        assertEquals("user", first["role"]!!.jsonPrimitive.content)
        val firstContent = first["content"]!!.jsonArray
        assertEquals("input_text", firstContent[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("input_image", firstContent[1].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(
            "data:image/jpeg;base64,QUJD",
            firstContent[1].jsonObject["image_url"]!!.jsonPrimitive.content
        )

        val assistant = input[1].jsonObject
        assertEquals("assistant", assistant["role"]!!.jsonPrimitive.content)
        assertEquals("A cat.", assistant["content"]!!.jsonPrimitive.content)

        val filePart = input[2].jsonObject["content"]!!.jsonArray[1].jsonObject
        assertEquals("input_file", filePart["type"]!!.jsonPrimitive.content)
        assertEquals("doc.pdf", filePart["filename"]!!.jsonPrimitive.content)
        assertEquals("data:application/pdf;base64,UERG", filePart["file_data"]!!.jsonPrimitive.content)
    }

    @Test
    fun responsesOmitsInstructionsWhenNoSystemPrompt() {
        val payload = ApiPayloads.build(
            model(ApiProtocol.RESPONSES),
            PreparedConversation(null, listOf(ResolvedTurn(TurnRole.USER, listOf(ResolvedPart.Text("Hi")))))
        )
        assertNull(payload["instructions"])
    }

    @Test
    fun messagesBuildsAnthropicBlocksAndClampsMaxTokens() {
        val payload = ApiPayloads.build(model(ApiProtocol.MESSAGES, maxOutput = 64_000), richConversation)
        assertEquals("Be brief.", payload["system"]!!.jsonPrimitive.content)
        assertEquals(16384, payload["max_tokens"]!!.jsonPrimitive.int)
        assertTrue(payload["stream"]!!.jsonPrimitive.boolean)

        val messages = payload["messages"]!!.jsonArray
        assertEquals(3, messages.size)
        val firstUserContent = messages[0].jsonObject["content"]!!.jsonArray
        assertEquals("text", firstUserContent[0].jsonObject["type"]!!.jsonPrimitive.content)
        val image = firstUserContent[1].jsonObject
        assertEquals("image", image["type"]!!.jsonPrimitive.content)
        val source = image["source"]!!.jsonObject
        assertEquals("base64", source["type"]!!.jsonPrimitive.content)
        assertEquals("image/jpeg", source["media_type"]!!.jsonPrimitive.content)
        assertEquals("QUJD", source["data"]!!.jsonPrimitive.content)

        assertEquals("assistant", messages[1].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("A cat.", messages[1].jsonObject["content"]!!.jsonPrimitive.content)

        val document = messages[2].jsonObject["content"]!!.jsonArray[1].jsonObject
        assertEquals("document", document["type"]!!.jsonPrimitive.content)
        assertEquals("application/pdf", document["source"]!!.jsonObject["media_type"]!!.jsonPrimitive.content)
        assertEquals("UERG", document["source"]!!.jsonObject["data"]!!.jsonPrimitive.content)
    }

    @Test
    fun messagesUsesDeclaredSmallerMaxTokens() {
        val payload = ApiPayloads.build(model(ApiProtocol.MESSAGES, maxOutput = 4096), richConversation)
        assertEquals(4096, payload["max_tokens"]!!.jsonPrimitive.int)
    }

    @Test
    fun messagesDefaultsMaxTokensWhenUnknown() {
        val payload = ApiPayloads.build(model(ApiProtocol.MESSAGES, maxOutput = null), richConversation)
        assertEquals(8192, payload["max_tokens"]!!.jsonPrimitive.int)
    }

    @Test
    fun interactionsBuildsStatelessMultimodalInput() {
        val payload = ApiPayloads.build(model(ApiProtocol.INTERACTIONS), richConversation)
        assertEquals("Be brief.", payload["system_instruction"]!!.jsonPrimitive.content)
        assertFalse(payload["store"]!!.jsonPrimitive.boolean)
        assertTrue(payload["stream"]!!.jsonPrimitive.boolean)

        val input = payload["input"]!!.jsonArray
        assertEquals(3, input.size)
        val first = input[0].jsonObject
        assertEquals("user_input", first["type"]!!.jsonPrimitive.content)
        val content = first["content"]!!.jsonArray
        assertEquals("text", content[0].jsonObject["type"]!!.jsonPrimitive.content)
        val image = content[1].jsonObject
        assertEquals("image", image["type"]!!.jsonPrimitive.content)
        assertEquals("QUJD", image["data"]!!.jsonPrimitive.content)
        assertEquals("image/jpeg", image["mime_type"]!!.jsonPrimitive.content)

        val assistant = input[1].jsonObject
        assertEquals("model_output", assistant["type"]!!.jsonPrimitive.content)
        val assistantContent = assistant["content"]!!.jsonArray[0].jsonObject
        assertEquals("text", assistantContent["type"]!!.jsonPrimitive.content)
        assertEquals("A cat.", assistantContent["text"]!!.jsonPrimitive.content)

        val third = input[2].jsonObject
        assertEquals("user_input", third["type"]!!.jsonPrimitive.content)
        val document = third["content"]!!.jsonArray[1].jsonObject
        assertEquals("document", document["type"]!!.jsonPrimitive.content)
        assertEquals("UERG", document["data"]!!.jsonPrimitive.content)
        assertEquals("application/pdf", document["mime_type"]!!.jsonPrimitive.content)
    }
}
