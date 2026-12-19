package com.opencodego.chat.ui

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.opencodego.chat.AppContainer
import com.opencodego.chat.data.api.OpenCodeApi
import com.opencodego.chat.data.local.AppDatabase
import com.opencodego.chat.data.local.MessageRole
import com.opencodego.chat.data.local.MessageStatus
import com.opencodego.chat.data.model.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AppViewModelIntegrationTest {

    private lateinit var server: MockWebServer
    private lateinit var context: Context
    private lateinit var container: AppContainer
    private lateinit var vm: AppViewModel
    private lateinit var rootUrl: String

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        rootUrl = server.url("/go").toString().trimEnd('/')
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()

        val dao = AppDatabase.get(context).chatDao()
        runBlocking {
            dao.deleteAllMessages()
            dao.deleteAllConversations()
        }
        context.getSharedPreferences("opencode_chat_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("opencode_chat_secure", Context.MODE_PRIVATE).edit().clear().commit()
        File(context.filesDir, "attachments").deleteRecursively()
    }

    @After
    fun tearDown() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    // ------------------------------------------------------------------ Helpers

    private fun jsonResponse(body: String, code: Int = 200): MockResponse =
        MockResponse()
            .setResponseCode(code)
            .setHeader("Content-Type", "application/json")
            .setBody(body)

    private fun sseResponse(body: String): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "text/event-stream; charset=utf-8")
            .setBody(body)

    private fun modelsJson(): String {
        val chatBase = "$rootUrl/openai/v1"
        val anthropicBase = "$rootUrl/anthropic/v1"
        val googleBase = "$rootUrl/google/v1beta"
        return """
        {
          "object": "list",
          "data": [
            {
              "id": "mock-chat", "type": "chat", "name": "Mock Chat",
              "description": "Mock chat completions model",
              "modalities": {"input": ["text", "image/jpeg", "application/pdf"], "output": ["text"]},
              "capabilities": {"reasoning": {"supported": true}},
              "limit": {"context": 128000, "output": 8192},
              "cost": {"text": {"input": {"price": 0.1}, "output": {"price": 0.2}}},
              "api": {"chat-completions": {"base_url": "$chatBase"}},
              "recommended_api": "chat-completions",
              "go": {"monthly_usage": {"go": 100}, "featured": true}
            },
            {
              "id": "mock-responses", "type": "chat", "name": "Mock Responses",
              "description": "Mock responses model",
              "modalities": {"input": ["text", "image/png", "application/pdf"], "output": ["text"]},
              "limit": {"context": 200000, "output": 16384},
              "api": {"responses": {"base_url": "$chatBase"}},
              "recommended_api": "responses",
              "go": {"monthly_usage": {"go": 15}}
            },
            {
              "id": "mock-messages", "type": "chat", "name": "Mock Messages",
              "description": "Mock Anthropic Messages model",
              "modalities": {"input": ["text", "image/png"], "output": ["text"]},
              "limit": {"context": 200000, "output": 16384},
              "api": {"messages": {"base_url": "$anthropicBase"}},
              "recommended_api": "messages",
              "go": {"monthly_usage": {"go": 15}}
            },
            {
              "id": "mock-gemini", "type": "chat", "name": "Mock Gemini",
              "description": "Mock Gemini Interactions model",
              "modalities": {"input": ["text", "image/png", "application/pdf"], "output": ["text"]},
              "limit": {"context": 200000, "output": 16384},
              "api": {"interactions": {"base_url": "$googleBase"}},
              "recommended_api": "interactions",
              "go": {"monthly_usage": {"go": 15}}
            }
          ]
        }
        """.trimIndent()
    }

    private fun usageJson(): String =
        """{"usage":{"rolling":{"status":"ok","percent":25,"resetsAt":"2026-12-31T00:00:00Z"},"weekly":{"status":"ok","percent":10.5,"resetsAt":"2026-12-28T00:00:00Z"},"monthly":{"status":"ok","percent":5,"resetsAt":"2027-01-01T00:00:00Z"}}}"""

    private fun chatSse(
        chunks: List<String>,
        reasoning: String? = null,
        inputTokens: Int = 5,
        outputTokens: Int = 3
    ): String = buildString {
        if (!reasoning.isNullOrEmpty()) {
            append("data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"$reasoning\"}}]}\n\n")
        }
        for (chunk in chunks) {
            append("data: {\"choices\":[{\"delta\":{\"content\":\"$chunk\"}}]}\n\n")
        }
        append("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":$inputTokens,\"completion_tokens\":$outputTokens,\"cost\":0.00012}}\n\n")
        append("data: [DONE]\n\n")
    }

    private fun createViewModelWithCatalog() {
        server.enqueue(jsonResponse(modelsJson()))
        container = AppContainer(context, OpenCodeApi(OpenCodeApi.defaultClient(), rootUrl))
        vm = AppViewModel(container)
        waitUntil("mock model catalog loaded") {
            vm.catalog.value.any { it.id == "mock-chat" } && vm.catalog.value.size == 4
        }
        val initialModelsRequest = nextRequest()
        assertEquals("/go/v1/models", initialModelsRequest.path)
        assertNull(initialModelsRequest.getHeader("Authorization"))
        vm.selectModel("mock-chat")
        assertEquals("mock-chat", vm.draftModelId.value)
    }

    private fun saveApiKeyAndConnect() {
        server.enqueue(jsonResponse(usageJson()))
        server.enqueue(jsonResponse(modelsJson()))
        vm.saveApiKey("  Bearer oc_test_key  ")
        val savedEvent = readEvent()
        assertTrue(savedEvent is AppEvent.ShowSnackbar)
        assertTrue((savedEvent as AppEvent.ShowSnackbar).message.contains("saved"))
        assertEquals("oc_test_key", vm.apiKey.value)
        waitUntil("connected and usage loaded") {
            vm.connectionState.value is ConnectionState.Connected &&
                vm.usageState.value is UsageUiState.Success
        }
        val usageRequest = nextRequest()
        assertEquals("/go/v1/usage", usageRequest.path)
        assertEquals("Bearer oc_test_key", usageRequest.getHeader("Authorization"))
        val modelsRequest = nextRequest()
        assertEquals("/go/v1/models", modelsRequest.path)
        assertEquals("Bearer oc_test_key", modelsRequest.getHeader("Authorization"))
        assertEquals("OpencodeGoChat/1.0 (Android)", modelsRequest.getHeader("User-Agent"))
        val usage = (vm.usageState.value as UsageUiState.Success).usage
        assertEquals(25.0, usage.rolling!!.percent, 0.001)
        assertEquals("ok", usage.weekly!!.status)
    }

    private fun nextRequest() = server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)
        ?: throw AssertionError("Timed out waiting for an HTTP request")

    private fun readEvent(): AppEvent = runBlocking {
        withTimeout(4000) { vm.events.first() }
    }

    private fun waitUntil(description: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (runCatching(condition).getOrDefault(false)) return
            Thread.sleep(20)
        }
        throw AssertionError("Timed out waiting for: $description")
    }

    private fun messagesOf(conversationId: String) =
        runBlocking { container.dao.getMessages(conversationId) }

    private fun conversationOf(conversationId: String) =
        runBlocking { container.dao.getConversation(conversationId) }

    private fun waitForAssistantComplete(conversationId: String, expectedCount: Int, expectedContent: String? = null) {
        waitUntil("assistant message persisted") {
            val messages = messagesOf(conversationId)
            messages.size == expectedCount &&
                messages.last().role == MessageRole.ASSISTANT &&
                messages.last().status == MessageStatus.COMPLETE &&
                vm.streaming.value == null &&
                (expectedContent == null || messages.last().content == expectedContent)
        }
    }

    // -------------------------------------------------------------------- Tests

    @Test
    fun fullChatFlow_saveKeySendForkContinueAndRegenerate() {
        createViewModelWithCatalog()
        assertEquals("", vm.apiKey.value)
        assertTrue(vm.connectionState.value is ConnectionState.Disconnected)

        // Sending without a key asks the user to connect and keeps the draft.
        vm.updateDraftInput("Hello")
        vm.sendMessage()
        val events = listOf(readEvent(), readEvent())
        assertTrue(events.any { it is AppEvent.OpenSettings })
        assertTrue(events.any { it is AppEvent.ShowSnackbar && it.message.contains("API key") })
        assertEquals("Hello", vm.draftInput.value)
        assertTrue(runBlocking { container.dao.getAllMessages() }.isEmpty())
        assertNull(vm.selectedConversationId.value)

        saveApiKeyAndConnect()

        // First message and streamed reply.
        server.enqueue(sseResponse(chatSse(listOf("Hi ", "there!"), reasoning = "Thinking...", inputTokens = 5, outputTokens = 3)))
        vm.updateDraftInput("Hello there")
        vm.sendMessage()
        waitUntil("new conversation selected") { vm.selectedConversationId.value != null }
        val convId = vm.selectedConversationId.value!!
        waitForAssistantComplete(convId, expectedCount = 2, expectedContent = "Hi there!")

        val conversation = conversationOf(convId)!!
        assertEquals("Hello there", conversation.title)
        assertEquals("mock-chat", conversation.modelId)
        assertEquals("", vm.draftInput.value)
        assertTrue(vm.draftAttachments.value.isEmpty())

        val firstMessages = messagesOf(convId)
        assertEquals(MessageRole.USER, firstMessages[0].role)
        assertEquals("Hello there", firstMessages[0].content)
        assertEquals(0, firstMessages[0].position)
        val firstAssistant = firstMessages[1]
        assertEquals(MessageRole.ASSISTANT, firstAssistant.role)
        assertEquals("Hi there!", firstAssistant.content)
        assertEquals("Thinking...", firstAssistant.reasoning)
        assertEquals("mock-chat", firstAssistant.modelId)
        assertEquals(5, firstAssistant.inputTokens)
        assertEquals(3, firstAssistant.outputTokens)
        assertEquals(0.00012, firstAssistant.costUsd!!, 1e-9)
        assertNotNull(firstAssistant.latencyMs)
        assertEquals(1, firstAssistant.position)

        val firstRequest = nextRequest()
        assertEquals("POST", firstRequest.method)
        assertEquals("/go/openai/v1/chat/completions", firstRequest.path)
        assertEquals("Bearer oc_test_key", firstRequest.getHeader("Authorization"))
        assertEquals(convId, firstRequest.getHeader("x-opencode-session"))
        assertEquals("OpencodeGoChat/1.0 (Android)", firstRequest.getHeader("User-Agent"))
        val firstBody = AppJson.parseToJsonElement(firstRequest.body.readUtf8()) as JsonObject
        assertEquals("mock-chat", firstBody["model"]!!.jsonPrimitive.content)
        assertEquals(true, firstBody["stream"]!!.jsonPrimitive.content.toBoolean())
        val firstOutgoing = firstBody["messages"]!!.jsonArray
        assertEquals(1, firstOutgoing.size)
        assertEquals("user", firstOutgoing[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("Hello there", firstOutgoing[0].jsonObject["content"]!!.jsonPrimitive.content)

        // Fork from the assistant message: copies both messages, no auto-generation.
        vm.forkFromMessage(firstAssistant.id)
        waitUntil("fork conversation selected") {
            val id = vm.selectedConversationId.value
            id != null && id != convId && messagesOf(id).size == 2
        }
        val forkId = vm.selectedConversationId.value!!
        val forkConversation = conversationOf(forkId)!!
        assertEquals("Hello there (fork)", forkConversation.title)
        assertEquals(convId, forkConversation.forkedFromConversationId)
        assertEquals(firstAssistant.id, forkConversation.forkedFromMessageId)
        val forkMessages = messagesOf(forkId)
        assertEquals(listOf(MessageRole.USER, MessageRole.ASSISTANT), forkMessages.map { it.role })
        assertEquals(listOf("Hello there", "Hi there!"), forkMessages.map { it.content })
        assertEquals(listOf(0, 1), forkMessages.map { it.position })
        assertTrue(forkMessages.map { it.id }.none { it == firstMessages[0].id || it == firstAssistant.id })
        val forkEvent = readEvent()
        assertTrue(forkEvent is AppEvent.ShowSnackbar && forkEvent.message.contains("Forked"))
        assertEquals(2, runBlocking { container.dao.observeConversations().first() }.size)

        // Continue the fork: full history is sent with the fork's own session id.
        server.enqueue(sseResponse(chatSse(listOf("More info"), inputTokens = 12, outputTokens = 2)))
        vm.updateDraftInput("Continue")
        vm.sendMessage()
        waitForAssistantComplete(forkId, expectedCount = 4, expectedContent = "More info")
        val continueRequest = nextRequest()
        assertEquals("/go/openai/v1/chat/completions", continueRequest.path)
        assertEquals(forkId, continueRequest.getHeader("x-opencode-session"))
        assertEquals("Bearer oc_test_key", continueRequest.getHeader("Authorization"))
        val continueBody = AppJson.parseToJsonElement(continueRequest.body.readUtf8()) as JsonObject
        val continueMessages = continueBody["messages"]!!.jsonArray
        assertEquals(3, continueMessages.size)
        assertEquals("Hello there", continueMessages[0].jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals("assistant", continueMessages[1].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("Hi there!", continueMessages[1].jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals("Continue", continueMessages[2].jsonObject["content"]!!.jsonPrimitive.content)

        // Regenerate: partial text followed by a mid-stream error is preserved with an error notice.
        server.enqueue(
            sseResponse(
                "data: {\"choices\":[{\"delta\":{\"content\":\"Partial answer\"}}]}\n\n" +
                    "data: {\"error\":{\"message\":\"Upstream disconnected\"}}\n\n"
            )
        )
        vm.regenerateLast()
        waitUntil("partial error persisted") {
            val messages = messagesOf(forkId)
            messages.size == 4 && messages.last().status == MessageStatus.ERROR &&
                messages.last().errorMessage?.contains("Upstream disconnected") == true &&
                vm.streaming.value == null
        }
        val partialError = messagesOf(forkId).last()
        assertEquals("Partial answer", partialError.content)
        assertTrue(partialError.errorMessage!!.contains("Upstream disconnected"))
        val regenErrorRequest = nextRequest()
        assertEquals(forkId, regenErrorRequest.getHeader("x-opencode-session"))
        val regenErrorMessages =
            (AppJson.parseToJsonElement(regenErrorRequest.body.readUtf8()) as JsonObject)["messages"]!!.jsonArray
        assertEquals(3, regenErrorMessages.size)
        assertEquals("Continue", regenErrorMessages[2].jsonObject["content"]!!.jsonPrimitive.content)

        // Regenerate again after an HTTP 429: failed reply is replaced on the next successful retry.
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("Content-Type", "application/json")
                .setHeader("Retry-After", "60")
                .setBody("""{"error":{"message":"Rate limit exceeded"}}""")
        )
        vm.regenerateLast()
        waitUntil("http error persisted") {
            val messages = messagesOf(forkId)
            messages.size == 4 && messages.last().status == MessageStatus.ERROR &&
                messages.last().errorMessage?.contains("Rate limit exceeded") == true &&
                vm.streaming.value == null
        }
        val httpError = messagesOf(forkId).last()
        assertEquals("", httpError.content)
        assertTrue(httpError.errorMessage!!.contains("Rate limit exceeded"))
        assertTrue(httpError.errorMessage!!.contains("1 minute"))
        nextRequest()

        server.enqueue(sseResponse(chatSse(listOf("Fresh answer"), inputTokens = 20, outputTokens = 4)))
        vm.regenerateLast()
        waitForAssistantComplete(forkId, expectedCount = 4, expectedContent = "Fresh answer")
        val fresh = messagesOf(forkId).last()
        assertEquals(MessageStatus.COMPLETE, fresh.status)
        assertNull(fresh.errorMessage)
        assertEquals("", fresh.reasoning)
        val freshRequest = nextRequest()
        assertEquals(forkId, freshRequest.getHeader("x-opencode-session"))
        assertEquals(2, runBlocking { container.dao.observeConversations().first() }.size)

        // Opening the original conversation and starting a new chat work as expected.
        vm.openConversation(convId)
        waitUntil("original conversation selected") { vm.selectedConversationId.value == convId }
        vm.updateDraftInput("unsent draft")
        vm.newChat()
        waitUntil("new chat selected") { vm.selectedConversationId.value == null }
        assertEquals("", vm.draftInput.value)
        assertEquals(2, messagesOf(convId).size)
    }

    @Test
    fun forkingFromUserMessageAutoGeneratesAFreshReply() {
        createViewModelWithCatalog()
        saveApiKeyAndConnect()

        server.enqueue(sseResponse(chatSse(listOf("First reply"))))
        vm.updateDraftInput("Original question")
        vm.sendMessage()
        waitUntil("conversation selected") { vm.selectedConversationId.value != null }
        val originalId = vm.selectedConversationId.value!!
        waitForAssistantComplete(originalId, expectedCount = 2, expectedContent = "First reply")
        nextRequest()
        val userId = messagesOf(originalId)[0].id

        // Enqueue the streaming reply before forking: a fork at a user message answers automatically.
        server.enqueue(sseResponse(chatSse(listOf("Alternative reply"), inputTokens = 7, outputTokens = 2)))
        vm.forkFromMessage(userId)
        waitUntil("fork created and selected") {
            val id = vm.selectedConversationId.value
            id != null && id != originalId && conversationOf(id)?.forkedFromMessageId == userId
        }
        val forkId = vm.selectedConversationId.value!!
        waitForAssistantComplete(forkId, expectedCount = 2, expectedContent = "Alternative reply")
        val forkConversation = conversationOf(forkId)!!
        assertEquals("Original question (fork)", forkConversation.title)
        assertEquals(originalId, forkConversation.forkedFromConversationId)
        val forkMessages = messagesOf(forkId)
        assertEquals(MessageRole.USER, forkMessages[0].role)
        assertEquals("Original question", forkMessages[0].content)
        assertEquals(MessageRole.ASSISTANT, forkMessages[1].role)
        assertEquals("Alternative reply", forkMessages[1].content)
        assertEquals("mock-chat", forkMessages[1].modelId)

        val request = nextRequest()
        assertEquals(forkId, request.getHeader("x-opencode-session"))
        val outgoing = (AppJson.parseToJsonElement(request.body.readUtf8()) as JsonObject)["messages"]!!.jsonArray
        assertEquals(1, outgoing.size)
        assertEquals("Original question", outgoing[0].jsonObject["content"]!!.jsonPrimitive.content)

        // The original conversation is unchanged.
        assertEquals(2, messagesOf(originalId).size)
        assertEquals("First reply", messagesOf(originalId)[1].content)
        val forkEvent = readEvent()
        assertTrue(forkEvent is AppEvent.ShowSnackbar && forkEvent.message.contains("Generating a fresh reply"))
    }

    @Test
    fun invalidApiKeyShowsConnectionErrorButStillAllowsCatalogUse() {
        createViewModelWithCatalog()
        server.enqueue(
            jsonResponse(
                """{"type":"error","error":{"type":"authentication_error","message":"Invalid credential"}}""",
                code = 401
            )
        )
        // On a failed verification the app refreshes the public model catalog, so queue that too.
        server.enqueue(jsonResponse(modelsJson()))
        vm.saveApiKey("oc_bad_key")
        val saved = readEvent()
        assertTrue(saved is AppEvent.ShowSnackbar && saved.message.contains("saved"))
        waitUntil("connection error") { vm.connectionState.value is ConnectionState.Error }
        val errorState = vm.connectionState.value as ConnectionState.Error
        assertTrue(errorState.message.contains("API key"))
        assertTrue(vm.usageState.value is UsageUiState.Error)
        assertEquals("oc_bad_key", vm.apiKey.value)
        // Consume the usage check and the public catalog refresh it triggered.
        waitUntil("catalog refresh after failure") { server.requestCount >= 3 }
        assertEquals("/go/v1/usage", nextRequest().path)
        val refreshRequest = nextRequest()
        assertEquals("/go/v1/models", refreshRequest.path)
        assertNull(refreshRequest.getHeader("Authorization"))
        // Sending still yields an inline error assistant message with the API error.
        server.enqueue(
            jsonResponse(
                """{"error":{"message":"Invalid credential"}}""",
                code = 401
            )
        )
        vm.updateDraftInput("Will fail")
        vm.sendMessage()
        waitUntil("conversation selected") { vm.selectedConversationId.value != null }
        val convId = vm.selectedConversationId.value!!
        waitUntil("error message saved") {
            val messages = messagesOf(convId)
            messages.size == 2 && messages[1].status == MessageStatus.ERROR && vm.streaming.value == null
        }
        val errorMessage = messagesOf(convId)[1]
        assertEquals("", errorMessage.content)
        assertTrue(errorMessage.errorMessage!!.contains("API key"))
        assertFalse(runBlocking { container.dao.getAllMessages() }.isEmpty())
    }
}
