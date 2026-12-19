package com.opencodego.chat.data.api

import com.opencodego.chat.data.model.ApiException
import com.opencodego.chat.data.model.ApiProtocol
import com.opencodego.chat.data.model.AppJson
import com.opencodego.chat.data.model.ModelInfo
import com.opencodego.chat.data.model.PreparedConversation
import com.opencodego.chat.data.model.ResolvedPart
import com.opencodego.chat.data.model.ResolvedTurn
import com.opencodego.chat.data.model.StreamEvent
import com.opencodego.chat.data.model.TurnRole
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class OpenCodeApiTest {

    private lateinit var server: MockWebServer
    private lateinit var api: OpenCodeApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = OpenCodeApi(OpenCodeApi.defaultClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun sseResponse(body: String): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "text/event-stream; charset=utf-8")
            .setBody(body)

    private fun simpleConversation(text: String = "Hello") = PreparedConversation(
        systemPrompt = "Be helpful.",
        turns = listOf(ResolvedTurn(TurnRole.USER, listOf(ResolvedPart.Text(text))))
    )

    @Test
    fun chatCompletionsStreamsEndToEndWithHeadersAndSession() = runBlocking {
        server.enqueue(
            sseResponse(
                """
                data: {"choices":[{"delta":{"reasoning_content":"Thinking..."}}]}

                data: {"choices":[{"delta":{"content":"Hi "}}]}

                data: {"choices":[{"delta":{"content":"there!"}}]}

                data: {"choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":5,"completion_tokens":3,"cost":0.0002}}

                data: [DONE]

                """.trimIndent()
            )
        )
        val model = ModelInfo(
            id = "deepseek-v4.1-flash",
            name = "DeepSeek V4.1 Flash",
            protocol = ApiProtocol.CHAT_COMPLETIONS,
            baseUrl = server.url("/go/openai/v1").toString().trimEnd('/')
        )

        val events = api.streamCompletion("oc_test_key", model, simpleConversation("Hi"), "conv-session-1").toList()

        assertTrue(events.contains(StreamEvent.ReasoningDelta("Thinking...")))
        assertTrue(events.contains(StreamEvent.TextDelta("Hi ")))
        assertTrue(events.contains(StreamEvent.TextDelta("there!")))
        assertTrue(events.any { it is StreamEvent.UsageUpdate && it.usage.inputTokens == 5 && it.usage.outputTokens == 3 })
        assertTrue(events.last() is StreamEvent.Finished)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/go/openai/v1/chat/completions", request.path)
        assertEquals("Bearer oc_test_key", request.getHeader("Authorization"))
        assertEquals("conv-session-1", request.getHeader("x-opencode-session"))
        assertEquals("OpencodeGoChat/1.0 (Android)", request.getHeader("User-Agent"))
        assertTrue(request.getHeader("Accept")!!.contains("text/event-stream"))

        val body = AppJson.parseToJsonElement(request.body.readUtf8()) as JsonObject
        assertEquals("deepseek-v4.1-flash", body["model"]!!.jsonPrimitive.content)
        val messages = body["messages"]!!.jsonArray
        assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("Hi", messages[1].jsonObject["content"]!!.jsonPrimitive.content)
    }

    @Test
    fun anthropicMessagesUsesVersionHeaderAndParsesStream() = runBlocking {
        server.enqueue(
            sseResponse(
                """
                event: message_start
                data: {"type":"message_start","message":{"id":"msg_1","usage":{"input_tokens":9,"output_tokens":1}}}

                event: content_block_delta
                data: {"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"Reasoning"}}

                event: content_block_delta
                data: {"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"Bonjour"}}

                event: message_delta
                data: {"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":4}}

                event: message_stop
                data: {"type":"message_stop"}

                """.trimIndent()
            )
        )
        val model = ModelInfo(
            id = "claude-haiku-5-5",
            name = "Claude Haiku 5.5",
            protocol = ApiProtocol.MESSAGES,
            baseUrl = server.url("/go/anthropic/v1").toString().trimEnd('/'),
            maxOutput = 128000
        )

        val events = api.streamCompletion("oc_test_key", model, simpleConversation(), "conv-2").toList()

        assertTrue(events.contains(StreamEvent.TextDelta("Bonjour")))
        assertTrue(events.contains(StreamEvent.ReasoningDelta("Reasoning")))
        assertTrue(events.contains(StreamEvent.Finished("end_turn")))
        val request = server.takeRequest()
        assertEquals("/go/anthropic/v1/messages", request.path)
        assertEquals("2023-06-01", request.getHeader("anthropic-version"))
        assertEquals("Bearer oc_test_key", request.getHeader("Authorization"))
        val body = AppJson.parseToJsonElement(request.body.readUtf8()) as JsonObject
        assertEquals(16384, body["max_tokens"]!!.jsonPrimitive.int)
        assertEquals("Be helpful.", body["system"]!!.jsonPrimitive.content)
    }

    @Test
    fun responsesStreamsAndJsonFallbackBothWork() = runBlocking {
        val model = ModelInfo(
            id = "gpt-6-luna",
            name = "GPT-6 Luna",
            protocol = ApiProtocol.RESPONSES,
            baseUrl = server.url("/go/openai/v1").toString().trimEnd('/')
        )
        server.enqueue(
            sseResponse(
                """
                event: response.output_text.delta
                data: {"type":"response.output_text.delta","delta":"Streamed"}

                event: response.completed
                data: {"type":"response.completed","response":{"status":"completed","usage":{"input_tokens":7,"output_tokens":2}}}

                """.trimIndent()
            )
        )
        val streamed = api.streamCompletion("key", model, simpleConversation(), "conv-3").toList()
        assertTrue(streamed.contains(StreamEvent.TextDelta("Streamed")))
        assertTrue(streamed.last() is StreamEvent.Finished)
        assertEquals("/go/openai/v1/responses", server.takeRequest().path)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"status":"completed","output":[{"type":"message","content":[{"type":"output_text","text":"Fallback"}]}],"usage":{"input_tokens":4,"output_tokens":3}}""")
        )
        val fallback = api.streamCompletion("key", model, simpleConversation(), "conv-3").toList()
        assertTrue(fallback.contains(StreamEvent.TextDelta("Fallback")))
        assertTrue(fallback.any { it is StreamEvent.UsageUpdate && it.usage.inputTokens == 4 })
        assertEquals("/go/openai/v1/responses", server.takeRequest().path)
    }

    @Test
    fun interactionsUsesGoogleEndpointAndParsesStream() = runBlocking {
        server.enqueue(
            sseResponse(
                """
                event: step.delta
                data: {"event_type":"step.delta","index":0,"delta":{"type":"text","text":"Gemini reply"}}

                event: interaction.completed
                data: {"event_type":"interaction.completed","interaction":{"id":"v1_1","status":"completed","usage":{"total_input_tokens":6,"total_output_tokens":2}}}

                """.trimIndent()
            )
        )
        val model = ModelInfo(
            id = "gemini-4-argon",
            name = "Gemini 4 Argon",
            protocol = ApiProtocol.INTERACTIONS,
            baseUrl = server.url("/go/google/v1beta").toString().trimEnd('/')
        )
        val events = api.streamCompletion("key", model, simpleConversation(), "conv-4").toList()
        assertTrue(events.contains(StreamEvent.TextDelta("Gemini reply")))
        assertTrue(events.any { it is StreamEvent.UsageUpdate && it.usage.inputTokens == 6 && it.usage.outputTokens == 2 })
        val request = server.takeRequest()
        assertEquals("/go/google/v1beta/interactions", request.path)
        val body = AppJson.parseToJsonElement(request.body.readUtf8()) as JsonObject
        assertFalse(body["store"]!!.jsonPrimitive.content.toBoolean())
        assertEquals("user_input", body["input"]!!.jsonArray[0].jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun httpErrorsBecomeFriendlyApiExceptions() = runBlocking {
        val model = ModelInfo(
            id = "test-model",
            name = "Test",
            protocol = ApiProtocol.CHAT_COMPLETIONS,
            baseUrl = server.url("/go/openai/v1").toString().trimEnd('/')
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"type":"error","error":{"type":"AuthenticationError","message":"Invalid API key"}}""")
        )
        try {
            api.streamCompletion("bad", model, simpleConversation(), "s").toList()
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertEquals(401, e.statusCode)
            assertTrue(e.message!!.contains("API key"))
        }

        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"type":"error","error":{"type":"EntitlementError","message":"OpenCode Go subscription required."}}""")
        )
        try {
            api.streamCompletion("no-sub", model, simpleConversation(), "s").toList()
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertEquals(403, e.statusCode)
            assertEquals("OpenCode Go subscription required.", e.message)
        }

        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("Content-Type", "application/json")
                .setHeader("Retry-After", "30")
                .setBody("""{"error":{"message":"Rate limit exceeded"}}""")
        )
        try {
            api.streamCompletion("limited", model, simpleConversation(), "s").toList()
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertEquals(429, e.statusCode)
            assertEquals(30L, e.retryAfterSeconds)
            assertTrue(e.message!!.contains("Rate limit exceeded"))
            assertTrue(e.message!!.contains("30 seconds"))
        }
    }

    @Test
    fun fetchModelsMapsOpenCodeMetadataIntoAppModels() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(MODELS_JSON)
        )
        val root = server.url("/go").toString().trimEnd('/')
        val models = api.fetchModels("oc_test_key", root)

        assertEquals(5, models.size)
        assertTrue(models.none { it.id == "text-embedding-3-small" })

        val deepseek = models.first { it.id == "deepseek-v4.1-flash" }
        assertEquals(ApiProtocol.CHAT_COMPLETIONS, deepseek.protocol)
        assertEquals("https://opencode.ai/inference/go/openai/v1", deepseek.baseUrl)
        assertTrue(deepseek.supportsImages)
        assertTrue(deepseek.supportsPdf)
        assertTrue(deepseek.supportsReasoning)
        assertEquals(1_000_000, deepseek.contextWindow)
        assertEquals(384_000, deepseek.maxOutput)
        assertEquals(0.12, deepseek.inputPricePerM!!, 0.0001)
        assertEquals(0.48, deepseek.outputPricePerM!!, 0.0001)
        assertTrue(deepseek.featured)
        assertEquals(100.0, deepseek.goMonthlyLimit!!, 0.0001)
        assertFalse(deepseek.free)

        val gpt = models.first { it.id == "gpt-6-luna" }
        assertEquals(ApiProtocol.RESPONSES, gpt.protocol)
        assertFalse(gpt.supportsReasoning)
        assertTrue(gpt.supportsImages)

        val claude = models.first { it.id == "claude-haiku-5-5" }
        assertEquals(ApiProtocol.MESSAGES, claude.protocol)
        assertEquals("https://opencode.ai/inference/go/anthropic/v1", claude.baseUrl)
        assertTrue(claude.supportsReasoning)

        val gemini = models.first { it.id == "gemini-4-argon" }
        assertEquals(ApiProtocol.INTERACTIONS, gemini.protocol)
        assertEquals("https://opencode.ai/inference/go/google/v1beta", gemini.baseUrl)

        // Unsupported recommended_api falls back to the first supported protocol.
        val free = models.first { it.id == "free-model" }
        assertEquals(ApiProtocol.CHAT_COMPLETIONS, free.protocol)
        assertTrue(free.free)
        assertEquals("Free", free.goLimitLabel)

        val request = server.takeRequest()
        assertEquals("/go/v1/models", request.path)
        assertEquals("oc_test_key", request.getHeader("Authorization")?.removePrefix("Bearer "))
        assertEquals("OpencodeGoChat/1.0 (Android)", request.getHeader("User-Agent"))

        // API key is optional for the public model list.
        server.enqueue(MockResponse().setResponseCode(200).setBody(MODELS_JSON))
        api.fetchModels(null, root)
        assertEquals(null, server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun fetchUsageParsesMetersAndSendsKey() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """{
                      "usage": {
                        "rolling": {"status":"ok","percent":30,"resetsAt":"2026-12-19T15:00:00.000Z"},
                        "weekly": {"status":"rate-limited","percent":100,"resetsAt":"2026-12-21T00:00:00.000Z"},
                        "monthly": {"status":"ok","percent":50,"resetsAt":"2027-01-01T00:00:00.000Z"}
                      }
                    }"""
                )
        )
        val root = server.url("/go").toString().trimEnd('/')
        val usage = api.fetchUsage("oc_usage_key", root)
        assertEquals("ok", usage.usage.rolling?.status)
        assertEquals(30.0, usage.usage.rolling?.percent!!, 0.001)
        assertEquals("rate-limited", usage.usage.weekly?.status)
        assertEquals(100.0, usage.usage.weekly?.percent!!, 0.001)
        assertEquals("2026-12-21T00:00:00.000Z", usage.usage.weekly?.resetsAt)
        assertEquals(50.0, usage.usage.monthly?.percent!!, 0.001)

        val request = server.takeRequest()
        assertEquals("/go/v1/usage", request.path)
        assertEquals("Bearer oc_usage_key", request.getHeader("Authorization"))
        assertEquals("OpencodeGoChat/1.0 (Android)", request.getHeader("User-Agent"))
    }

    @Test
    fun httpErrorHelpersCoverCommonStatusCodes() {
        val unauthorized = buildHttpException(401, "", null)
        assertEquals(401, unauthorized.statusCode)
        assertTrue(unauthorized.message!!.contains("API key"))

        val entitlement = buildHttpException(
            403,
            """{"type":"error","error":{"type":"EntitlementError","message":"OpenCode Go subscription required."}}""",
            null
        )
        assertEquals("OpenCode Go subscription required.", entitlement.message)

        val rateLimited = buildHttpException(429, """{"error":{"message":"Too many requests"}}""", "120")
        assertEquals(120L, rateLimited.retryAfterSeconds)
        assertTrue(rateLimited.message!!.contains("Too many requests"))
        assertTrue(rateLimited.message!!.contains("2 minutes"))

        val serverError = buildHttpException(503, "<html>Service Unavailable</html>", null)
        assertTrue(serverError.message!!.contains("HTTP 503"))

        val badRequest = buildHttpException(400, """{"error":{"message":"Invalid image format"}}""", null)
        assertEquals("Invalid image format", badRequest.message)

        assertEquals(null to null, parseErrorEnvelope("<html>oops</html>"))
        val parsed = parseErrorEnvelope("""{"error":"plain error"}""")
        assertNotNull(parsed.second)
        assertEquals("plain error", parsed.second)
    }

    companion object {
        private const val MODELS_JSON = """
        {
          "object": "list",
          "data": [
            {
              "id": "deepseek-v4.1-flash",
              "object": "model",
              "type": "chat",
              "name": "DeepSeek V4.1 Flash 1214",
              "description": "Fast multimodal model",
              "modalities": {"input": ["text", "image/jpeg", "application/pdf"], "output": ["text"]},
              "capabilities": {"reasoning": {"supported": true}},
              "limit": {"context": 1000000, "output": 384000},
              "cost": {"text": {"input": {"price": 0.12}, "output": {"price": 0.48}}},
              "api": {"chat-completions": {"base_url": "https://opencode.ai/inference/go/openai/v1"}},
              "recommended_api": "chat-completions",
              "go": {"monthly_usage": {"go": 100, "go-plus": 200, "go-teams": 105}, "featured": true}
            },
            {
              "id": "gpt-6-luna",
              "type": "chat",
              "name": "GPT-6 Luna",
              "modalities": {"input": ["text", "image/png", "application/pdf"], "output": ["text"]},
              "capabilities": {"reasoning": {"supported": false}},
              "limit": {"context": 1050000, "output": 128000},
              "cost": {"text": {"input": {"price": 0.1}, "output": {"price": 0.5}}},
              "api": {"responses": {"base_url": "https://opencode.ai/inference/go/openai/v1"}},
              "recommended_api": "responses",
              "go": {"monthly_usage": {"go": 15}, "featured": true}
            },
            {
              "id": "claude-haiku-5-5",
              "type": "chat",
              "name": "Claude Haiku 5.5",
              "modalities": {"input": ["text", "image/png", "application/pdf"], "output": ["text"]},
              "capabilities": {"reasoning": {"supported": true}},
              "limit": {"context": 1000000, "output": 128000},
              "cost": {"text": {"input": {"price": 0.1}, "output": {"price": 0.5}}},
              "api": {"messages": {"base_url": "https://opencode.ai/inference/go/anthropic/v1"}},
              "recommended_api": "messages",
              "go": {"monthly_usage": {"go": 15}, "featured": true}
            },
            {
              "id": "gemini-4-argon",
              "type": "chat",
              "name": "Gemini 4 Argon",
              "modalities": {"input": ["text", "image/webp", "application/pdf"], "output": ["text"]},
              "capabilities": {"reasoning": {"supported": true}},
              "limit": {"context": 1048576, "output": 65536},
              "cost": {"text": {"input": {"price": 4.0}, "output": {"price": 20.0}}},
              "api": {
                "generate-content": {"base_url": "https://opencode.ai/inference/go/google/v1beta"},
                "interactions": {"base_url": "https://opencode.ai/inference/go/google/v1beta"}
              },
              "recommended_api": "interactions",
              "go": {"monthly_usage": {"go": 15}}
            },
            {
              "id": "text-embedding-3-small",
              "type": "embedding",
              "name": "Embedding",
              "modalities": {"input": ["text"], "output": ["embedding"]},
              "api": {"embeddings": {"base_url": "https://opencode.ai/inference/go/openai/v1"}},
              "recommended_api": "embeddings"
            },
            {
              "id": "free-model",
              "type": "chat",
              "name": "Free Model",
              "modalities": {"input": ["text"], "output": ["text"]},
              "cost": {"text": {"input": {"price": 0.0}, "output": {"price": 0.0}}},
              "api": {
                "messages": {"base_url": "https://opencode.ai/inference/go/anthropic/v1"},
                "chat-completions": {"base_url": "https://opencode.ai/inference/go/openai/v1"}
              },
              "recommended_api": "not-a-real-protocol",
              "go": {"monthly_usage": null, "featured": false}
            }
          ]
        }
        """
    }
}
