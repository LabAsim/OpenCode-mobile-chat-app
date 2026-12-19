package com.opencodego.chat.ui

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.opencodego.chat.AppContainer
import com.opencodego.chat.data.api.OpenCodeApi
import com.opencodego.chat.data.local.AppDatabase
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AppUiFlowTest {

    @get:Rule
    val compose = createComposeRule()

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
    }

    private fun jsonResponse(body: String, code: Int = 200): MockResponse =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun sseResponse(body: String): MockResponse =
        MockResponse().setResponseCode(200).setHeader("Content-Type", "text/event-stream").setBody(body)

    private fun modelsJson(): String {
        val chatBase = "$rootUrl/openai/v1"
        val anthropicBase = "$rootUrl/anthropic/v1"
        val googleBase = "$rootUrl/google/v1beta"
        return """
        {"object":"list","data":[
          {"id":"mock-chat","type":"chat","name":"Mock Chat","description":"Mock chat completions model",
           "modalities":{"input":["text","image/jpeg"],"output":["text"]},
           "capabilities":{"reasoning":{"supported":true}},
           "limit":{"context":128000,"output":8192},
           "cost":{"text":{"input":{"price":0.1},"output":{"price":0.2}}},
           "api":{"chat-completions":{"base_url":"$chatBase"}},"recommended_api":"chat-completions",
           "go":{"monthly_usage":{"go":100},"featured":true}},
          {"id":"mock-responses","type":"chat","name":"Mock Responses","description":"Mock responses model",
           "modalities":{"input":["text","image/png"],"output":["text"]},
           "limit":{"context":200000,"output":16384},
           "api":{"responses":{"base_url":"$chatBase"}},"recommended_api":"responses","go":{"monthly_usage":{"go":15}}},
          {"id":"mock-messages","type":"chat","name":"Mock Messages","description":"Mock messages model",
           "modalities":{"input":["text","image/png"],"output":["text"]},
           "limit":{"context":200000,"output":16384},
           "api":{"messages":{"base_url":"$anthropicBase"}},"recommended_api":"messages","go":{"monthly_usage":{"go":15}}},
          {"id":"mock-gemini","type":"chat","name":"Mock Gemini","description":"Mock gemini model",
           "modalities":{"input":["text","image/png"],"output":["text"]},
           "limit":{"context":200000,"output":16384},
           "api":{"interactions":{"base_url":"$googleBase"}},"recommended_api":"interactions","go":{"monthly_usage":{"go":15}}}
        ]}
        """.trimIndent()
    }

    private fun usageJson(): String =
        """{"usage":{"rolling":{"status":"ok","percent":25,"resetsAt":"2026-12-31T00:00:00Z"},"weekly":{"status":"ok","percent":10.5,"resetsAt":"2026-12-28T00:00:00Z"},"monthly":{"status":"ok","percent":5,"resetsAt":"2027-01-01T00:00:00Z"}}}"""

    private fun chatSse(text: String): String =
        "data: {\"choices\":[{\"delta\":{\"content\":\"$text\"}}]}\n\n" +
            "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":4,\"completion_tokens\":2}}\n\n" +
            "data: [DONE]\n\n"

    /** Repeatedly lets the Compose frame clock and Robolectric main looper run until [condition] holds. */
    private fun awaitUi(description: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            compose.waitForIdle()
            if (runCatching(condition).getOrDefault(false)) return
            Thread.sleep(25)
        }
        compose.waitForIdle()
        if (!condition()) throw AssertionError("Timed out waiting for UI: $description")
    }

    private fun hasNodeWithText(text: String): Boolean =
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun connectSendForkSwitchModelAndBrowseHistory() {
        server.enqueue(jsonResponse(modelsJson()))
        container = AppContainer(context, OpenCodeApi(OpenCodeApi.defaultClient(), rootUrl))
        vm = AppViewModel(container)
        compose.setContent {
            OpenCodeChatRoot(vm = vm, window = null)
        }

        awaitUi("mock catalog loaded") { vm.catalog.value.any { it.id == "mock-chat" } }
        assertNotNull(server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS))

        // First launch without a key shows the connect call-to-action.
        awaitUi("connect screen") { hasNodeWithText("Connect to OpenCode Go") }
        compose.onNodeWithText("Connect to OpenCode Go").assertIsDisplayed()
        compose.onNodeWithText("Add API key").performScrollTo().performClick()

        // Settings screen: enter and save the key.
        awaitUi("settings screen") { hasNodeWithText("Settings") }
        server.enqueue(jsonResponse(usageJson()))
        server.enqueue(jsonResponse(modelsJson()))
        compose.onNodeWithTag("api_key_input").performScrollTo().performTextInput("oc_ui_key")
        compose.onNodeWithText("Save & connect").performScrollTo().performClick()

        awaitUi("connection established") {
            vm.connectionState.value is ConnectionState.Connected && vm.usageState.value is UsageUiState.Success
        }
        awaitUi("connected label shown") { hasNodeWithText("Connected") }
        compose.onNodeWithText("Save key").assertExists()
        compose.onNodeWithText("5-hour limit").assertExists()
        compose.onNodeWithText("25%").assertExists()
        val usageRequest = server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)
        assertNotNull(usageRequest)
        assertEquals("/go/v1/usage", usageRequest!!.path)
        assertEquals("Bearer oc_ui_key", usageRequest.getHeader("Authorization"))
        val modelsRequest = server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)
        assertNotNull(modelsRequest)
        assertEquals("/go/v1/models", modelsRequest!!.path)

        // Back to chat: empty state now shows suggestions.
        compose.onNodeWithContentDescription("Back").performClick()
        awaitUi("chat empty state after connecting") { hasNodeWithText("How can I help you today?") }
        compose.onNodeWithText("How can I help you today?").assertIsDisplayed()

        // Pick the mock chat model via the model pill.
        compose.onNodeWithTag("model_selector").performClick()
        awaitUi("model picker opened") { hasNodeWithText("Choose a model") }
        compose.onNodeWithTag("model_search_input").performTextInput("Mock Chat")
        compose.waitForIdle()
        compose.onNodeWithTag("model_option_mock-chat").performClick()
        awaitUi("model sheet dismissed") {
            vm.selectedConversationId.value == null && !hasNodeWithText("Choose a model")
        }
        assertEquals("mock-chat", vm.draftModelId.value)

        // Send a message and verify the streamed reply appears in the chat UI.
        server.enqueue(sseResponse(chatSse("Hi there!")))
        compose.onNodeWithTag("composer_input").performTextInput("Hello UI")
        compose.onNodeWithContentDescription("Send message").performClick()
        awaitUi("conversation selected") { vm.selectedConversationId.value != null }
        val originalId = vm.selectedConversationId.value!!
        awaitUi("assistant reply rendered") {
            vm.streaming.value == null && hasNodeWithText("Hi there!")
        }
        compose.onNodeWithText("Hi there!").assertIsDisplayed()
        awaitUi("fork buttons appear") {
            compose.onAllNodesWithContentDescription("Fork chat from this message").fetchSemanticsNodes().size == 2
        }
        val sendRequest = server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)
        assertNotNull(sendRequest)
        assertEquals("/go/openai/v1/chat/completions", sendRequest!!.path)
        assertEquals(originalId, sendRequest.getHeader("x-opencode-session"))

        // Fork from the assistant message (second fork button) without triggering a new completion.
        val forkButtons = compose.onAllNodesWithContentDescription("Fork chat from this message")
        forkButtons[1].performClick()
        awaitUi("fork selected and rendered") {
            val id = vm.selectedConversationId.value
            id != null && id != originalId &&
                hasNodeWithText("Hello UI (fork)") && hasNodeWithText("Hi there!")
        }
        val forkId = vm.selectedConversationId.value!!
        assertTrue(hasNodeWithText("Hello UI (fork)"))
        assertTrue(hasNodeWithText("Hi there!"))
        val forkConversation = runBlocking { container.dao.getConversation(forkId) }!!
        assertEquals(originalId, forkConversation.forkedFromConversationId)
        assertEquals(2, runBlocking { container.dao.getMessages(forkId) }.size)

        // Switch the fork's model using the sheet search.
        compose.onNodeWithTag("model_selector").performClick()
        awaitUi("model picker reopened") { hasNodeWithText("Choose a model") }
        compose.onNodeWithTag("model_search_input").performTextInput("Mock Responses")
        compose.waitForIdle()
        compose.onNodeWithTag("model_option_mock-responses").performClick()
        awaitUi("fork model persisted") {
            runBlocking { container.dao.getConversation(forkId)?.modelId } == "mock-responses"
        }
        awaitUi("model sheet closed") { !hasNodeWithText("Choose a model") }
        awaitUi("model pill updated") {
            compose.onAllNodesWithText("Mock Responses").fetchSemanticsNodes().isNotEmpty()
        }

        // Open the history drawer and switch back to the original conversation.
        compose.onNodeWithContentDescription("Open chat history").performClick()
        awaitUi("drawer shows both chats") {
            compose.onAllNodesWithText("Hello UI (fork)").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithTag("conversation_$originalId").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("conversation_$forkId").assertExists()
        compose.onNodeWithTag("conversation_$originalId").performClick()
        awaitUi("original conversation selected") { vm.selectedConversationId.value == originalId }
        awaitUi("original messages rendered") {
            hasNodeWithText("Hi there!") && hasNodeWithText("Hello UI")
        }
    }
}
