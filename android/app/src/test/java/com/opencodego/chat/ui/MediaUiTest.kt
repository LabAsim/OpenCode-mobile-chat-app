package com.opencodego.chat.ui

import android.app.Application
import android.content.Context
import android.os.Looper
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
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode
import java.io.File
import java.time.Duration
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class MediaUiTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var server: MockWebServer
    private lateinit var context: Context
    private lateinit var container: AppContainer
    private lateinit var vm: AppViewModel
    private lateinit var rootUrl: String
    private lateinit var inferenceRoot: String
    private lateinit var fakePlayer: FakeAudioPlayer
    private lateinit var fakeSaver: FakeDownloadSaver

    private val tinyPng: ByteArray = Base64.getDecoder()
        .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=")

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        rootUrl = server.url("/go").toString().trimEnd('/')
        inferenceRoot = server.url("/inference").toString().trimEnd('/')
        context = ApplicationProvider.getApplicationContext()
        val dao = AppDatabase.get(context).chatDao()
        runBlocking {
            dao.deleteAllMessages()
            dao.deleteAllConversations()
        }
        context.getSharedPreferences("opencode_chat_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("opencode_chat_secure", Context.MODE_PRIVATE).edit().clear().commit()
        File(context.filesDir, "attachments").deleteRecursively()
        File(context.cacheDir, "speech").deleteRecursively()
        File(context.cacheDir, "dictation").deleteRecursively()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun jsonResponse(body: String, code: Int = 200): MockResponse =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun sseResponse(body: String): MockResponse =
        MockResponse().setResponseCode(200).setHeader("Content-Type", "text/event-stream").setBody(body)

    private fun usageJson(): String =
        """{"usage":{"rolling":{"status":"ok","percent":25,"resetsAt":"2026-12-31T00:00:00Z"},"weekly":{"status":"ok","percent":10.5,"resetsAt":"2026-12-28T00:00:00Z"},"monthly":{"status":"ok","percent":5,"resetsAt":"2027-01-01T00:00:00Z"}}}"""

    private fun chatModelsJson(): String {
        val chatBase = "$rootUrl/openai/v1"
        return """
            {"object":"list","data":[
              {"id":"mock-chat","type":"chat","name":"Mock Chat","description":"Mock chat model",
               "modalities":{"input":["text","image/jpeg"],"output":["text"]},
               "capabilities":{"reasoning":{"supported":true}},
               "limit":{"context":128000,"output":8192},
               "cost":{"text":{"input":{"price":0.1},"output":{"price":0.2}}},
               "api":{"chat-completions":{"base_url":"$chatBase"}},"recommended_api":"chat-completions",
               "go":{"monthly_usage":{"go":100},"featured":true}}
            ]}
        """.trimIndent()
    }

    private fun mediaModelsJson(): String {
        val mediaBase = server.url("/openai/v1").toString().trimEnd('/')
        return """
            {"object":"list","data":[
              {"id":"mock-image","type":"image","name":"Mock Image","description":"Mock image model",
               "modalities":{"input":["text","image/png"],"output":["image/png","image/jpeg"]},
               "cost":{"image":{"output":{"price":0.05,"unit":"image"}}},
               "api":{"images":{"base_url":"$mediaBase"}},"recommended_api":"images"},
              {"id":"mock-speech","type":"speech","name":"Mock Speech","description":"Mock speech model",
               "modalities":{"input":["text"],"output":["audio/mpeg","audio/wav"]},
               "cost":{"text":{"input":{"price":15,"unit":"character"}}},
               "api":{"speech":{"base_url":"$mediaBase"}},"recommended_api":"speech"},
              {"id":"mock-transcribe","type":"transcription","name":"Mock Transcribe",
               "modalities":{"input":["audio/wav"],"output":["text"]},
               "cost":{"audio":{"input":{"price":0.001,"unit":"minute"}}},
               "api":{"transcriptions":{"base_url":"$mediaBase"}},"recommended_api":"transcriptions"}
            ]}
        """.trimIndent()
    }

    private fun awaitUi(description: String, timeoutMs: Long = 12_000, condition: () -> Boolean) {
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

    private fun hasNodeWithDescription(description: String): Boolean =
        compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()

    /** Lets a "Saved …" snackbar time out so it can't cover the next control being tapped. */
    private fun dismissSnackbars() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(10_000)
        compose.waitForIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        compose.waitForIdle()
    }

    private fun startConnectedApp() {
        // As in the main UI flow, enter the key through Settings so the ViewModel's key store
        // encrypts it and connects (Robolectric's AndroidKeyStore persistence is not guaranteed
        // across separate SecureKeyStore instances).
        server.enqueue(jsonResponse(chatModelsJson()))
        fakePlayer = FakeAudioPlayer()
        fakeSaver = FakeDownloadSaver()
        val fakeRecorder = FakeAudioRecorder(context.cacheDir)
        container = AppContainer(
            context = context,
            apiClient = OpenCodeApi(OpenCodeApi.defaultClient(), rootUrl, inferenceRoot),
            audioPlayer = fakePlayer,
            downloadSaver = fakeSaver,
            audioRecorder = fakeRecorder
        )
        vm = AppViewModel(container)
        compose.setContent {
            OpenCodeChatRoot(vm = vm, window = null)
        }
        awaitUi("public chat catalog loaded") { vm.catalog.value.any { it.id == "mock-chat" } }
        awaitUi("connect screen") { hasNodeWithText("Connect to OpenCode Go") }
        compose.onNodeWithText("Add API key").performClick()
        awaitUi("settings screen") { hasNodeWithText("Settings") }

        server.enqueue(jsonResponse(usageJson()))
        server.enqueue(jsonResponse(chatModelsJson()))
        compose.onNodeWithTag("api_key_input").performScrollTo().performTextInput("oc_ui_media_key")
        compose.onNodeWithText("Save & connect").performScrollTo().performClick()
        awaitUi("connected and catalog loaded") {
            vm.connectionState.value is ConnectionState.Connected && vm.catalog.value.any { it.id == "mock-chat" }
        }
        awaitUi("connected label") { hasNodeWithText("Connected") }
        compose.onNodeWithContentDescription("Back").performClick()
        awaitUi("chat empty state after connecting") { hasNodeWithText("How can I help you today?") }

        server.enqueue(jsonResponse(mediaModelsJson()))
        vm.refreshMediaCatalog()
        awaitUi("media catalog loaded") {
            vm.mediaCatalog.value.any { it.id == "mock-image" } && vm.mediaCatalog.value.any { it.id == "mock-speech" }
        }
        container.settingsStore.setSpeechSettings("mock-speech", "eve")
        // The "API key saved" snackbar is shown during connection; let it expire so it can't
        // intercept taps on the composer or the reply action row in the small Robolectric window.
        dismissSnackbars()
    }

    @Test
    fun imageModeGeneratesImageShowsItInChatAndDownloadsIt() {
        startConnectedApp()
        awaitUi("chat empty state") { hasNodeWithText("How can I help you today?") }

        compose.onNodeWithTag("mode_image").performClick()
        awaitUi("composer switched to image mode") { vm.composerMode.value == ComposerMode.IMAGE }
        awaitUi("image empty state") { hasNodeWithText("What should we create?") }
        assertTrue(hasNodeWithText("What should we create?"))

        compose.onNodeWithTag("model_selector").performClick()
        awaitUi("image picker opened") { hasNodeWithText("Choose an image model") }
        compose.onNodeWithTag("image_model_option_mock-image").performClick()
        awaitUi("image model selected") { vm.settings.value.defaultImageModelId == "mock-image" }
        awaitUi("top bar shows image model") { hasNodeWithText("Image · Mock Image") }

        compose.onNodeWithTag("image_options_button").performClick()
        awaitUi("image options opened") { hasNodeWithText("Image options") }
        compose.onNodeWithTag("image_aspect_16:9").performClick()
        awaitUi("image options saved") { vm.settings.value.imageOptions.aspectRatio == "16:9" }
        compose.onNodeWithText("Done").performClick()
        awaitUi("image options closed") { !hasNodeWithText("Image options") }

        val encoded = Base64.getEncoder().encodeToString(tinyPng)
        server.enqueue(
            jsonResponse("""{"data":[{"b64_json":"$encoded"}],"output_format":"png","usage":{"cost":0.05}}""")
        )
        compose.onNodeWithTag("composer_input").performTextInput("A tiny test fox in a forest")
        compose.onNodeWithContentDescription("Send message").performClick()

        awaitUi("generated image persisted") {
            vm.imageGeneration.value == null && vm.messages.value.size == 2 &&
                vm.messages.value.last().attachments.isNotEmpty()
        }
        val attachment = vm.messages.value.last().attachments.single()
        awaitUi("generated image download button visible") {
            hasNodeWithDescription("Download ${attachment.fileName}")
        }
        assertTrue(hasNodeWithText("Mock Image"))
        compose.onNodeWithContentDescription("Download ${attachment.fileName}")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        awaitUi("generated image downloaded") { fakeSaver.lastFileName == attachment.fileName }
        assertEquals("image/png", fakeSaver.lastMimeType)
        assertArrayEquals(tinyPng, fakeSaver.lastBytes!!)
    }

    private fun sendChatMessage(prompt: String, replyMarkdown: String) {
        val escaped = replyMarkdown
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
        val sse = "data: {\"choices\":[{\"delta\":{\"content\":\"$escaped\"}}]}\n\n" +
            "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":4,\"completion_tokens\":25}}\n\n" +
            "data: [DONE]\n\n"
        server.enqueue(sseResponse(sse))
        compose.onNodeWithTag("composer_input").performTextInput(prompt)
        compose.onNodeWithContentDescription("Send message").performClick()
        awaitUi("assistant reply rendered") {
            vm.streaming.value == null && vm.messages.value.size == 2 &&
                vm.messages.value.last().content == replyMarkdown
        }
    }

    @Test
    fun assistantCodeBlockCanBeDownloadedAsFile() {
        startConnectedApp()
        awaitUi("chat empty state") { hasNodeWithText("How can I help you today?") }
        sendChatMessage(
            "Write a Python script",
            "Here is your file:\n\n```python title=\"main.py\"\nprint('hi')\n```"
        )
        awaitUi("code download button visible") { hasNodeWithDescription("Download code file") }
        compose.onNodeWithContentDescription("Download code file").performScrollTo().performClick()
        awaitUi("code file downloaded") { fakeSaver.lastFileName == "main.py" }
        assertEquals("text/plain", fakeSaver.lastMimeType)
        assertEquals("print('hi')", fakeSaver.lastBytes!!.toString(Charsets.UTF_8))
    }

    @Test
    fun assistantReplyCanBeReadAloudAndAudioDownloaded() {
        startConnectedApp()
        awaitUi("chat empty state") { hasNodeWithText("How can I help you today?") }
        sendChatMessage("Say hello", "Hello from the assistant.")
        awaitUi("read aloud button visible") { hasNodeWithDescription("Read response aloud") }

        val audioBytes = "ID3-UI-AUDIO".toByteArray()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "audio/mpeg")
                .setBody(okio.Buffer().write(audioBytes))
        )
        compose.onNodeWithContentDescription("Read response aloud").performScrollTo().performClick()
        awaitUi("speech active") { vm.speechState.value is SpeechUiState.Active }
        awaitUi("speech player visible") { hasNodeWithDescription("Pause audio") }
        compose.onNodeWithContentDescription("Download audio").performScrollTo().performClick()
        awaitUi("speech downloaded") { fakeSaver.lastFileName?.startsWith("opencode_speech_") == true }
        assertEquals("audio/mpeg", fakeSaver.lastMimeType)
        assertArrayEquals(audioBytes, fakeSaver.lastBytes!!)
    }
}
