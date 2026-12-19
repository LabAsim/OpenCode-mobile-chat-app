package com.opencodego.chat.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.opencodego.chat.AppContainer
import com.opencodego.chat.data.api.OpenCodeApi
import com.opencodego.chat.data.files.DownloadResult
import com.opencodego.chat.data.local.AppDatabase
import com.opencodego.chat.data.local.ConversationEntity
import com.opencodego.chat.data.local.MessageEntity
import com.opencodego.chat.data.local.MessageRole
import com.opencodego.chat.data.local.MessageStatus
import com.opencodego.chat.data.model.AppJson
import com.opencodego.chat.data.model.Attachment
import com.opencodego.chat.data.model.AttachmentKind
import com.opencodego.chat.data.model.ImageGenerationOptions
import com.opencodego.chat.data.speech.SpeechText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class MediaViewModelIntegrationTest {

    private lateinit var server: MockWebServer
    private lateinit var context: Context
    private lateinit var container: AppContainer
    private lateinit var vm: AppViewModel
    private lateinit var rootUrl: String
    private lateinit var inferenceRoot: String
    private lateinit var fakePlayer: FakeAudioPlayer
    private lateinit var fakeSaver: FakeDownloadSaver
    private lateinit var fakeRecorder: FakeAudioRecorder

    private val tinyPng: ByteArray = Base64.getDecoder()
        .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=")

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        rootUrl = server.url("/go").toString().trimEnd('/')
        inferenceRoot = server.url("/inference").toString().trimEnd('/')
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
        File(context.cacheDir, "speech").deleteRecursively()
        File(context.cacheDir, "dictation").deleteRecursively()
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

    private fun messagesOf(conversationId: String) = runBlocking { container.dao.getMessages(conversationId) }

    private fun conversationOf(conversationId: String) = runBlocking { container.dao.getConversation(conversationId) }

    private fun chatModelsJson(): String {
        val openaiBase = server.url("/go/openai/v1").toString().trimEnd('/')
        return """
            {"object":"list","data":[
              {"id":"mock-chat","type":"chat","name":"Mock Chat","description":"Mock chat",
               "modalities":{"input":["text","image/jpeg"],"output":["text"]},
               "capabilities":{"reasoning":{"supported":true}},
               "limit":{"context":128000,"output":8192},
               "cost":{"text":{"input":{"price":0.1},"output":{"price":0.2}}},
               "api":{"chat-completions":{"base_url":"$openaiBase"}},"recommended_api":"chat-completions",
               "go":{"monthly_usage":{"go":100},"featured":true}}
            ]}
        """.trimIndent()
    }

    private fun mediaModelsJson(): String {
        val openaiBase = server.url("/openai/v1").toString().trimEnd('/')
        return """
            {"object":"list","data":[
              {"id":"mock-image","type":"image","name":"Mock Image","description":"Mock image model",
               "modalities":{"input":["text","image/png"],"output":["image/png","image/jpeg"]},
               "cost":{"image":{"output":{"price":0.05,"unit":"image"}}},
               "api":{"images":{"base_url":"$openaiBase"}},"recommended_api":"images"},
              {"id":"mock-speech","type":"speech","name":"Mock Speech","description":"Mock speech model",
               "modalities":{"input":["text"],"output":["audio/mpeg","audio/wav"]},
               "cost":{"text":{"input":{"price":15,"unit":"character"}}},
               "api":{"speech":{"base_url":"$openaiBase"}},"recommended_api":"speech"},
              {"id":"mock-transcribe","type":"transcription","name":"Mock Transcribe",
               "modalities":{"input":["audio/wav"],"output":["text"]},
               "cost":{"audio":{"input":{"price":0.001,"unit":"minute"}}},
               "api":{"transcriptions":{"base_url":"$openaiBase"}},"recommended_api":"transcriptions"}
            ]}
        """.trimIndent()
    }

    private fun usageJson(): String =
        """{"usage":{"rolling":{"status":"ok","percent":10,"resetsAt":"2026-12-31T00:00:00Z"},"weekly":{"status":"ok","percent":5,"resetsAt":"2026-12-28T00:00:00Z"},"monthly":{"status":"ok","percent":2,"resetsAt":"2027-01-01T00:00:00Z"}}}"""

    private fun imageResponse(bytes: ByteArray = tinyPng, cost: Double = 0.05): MockResponse {
        val encoded = Base64.getEncoder().encodeToString(bytes)
        return jsonResponse("""{"data":[{"b64_json":"$encoded"}],"output_format":"png","usage":{"cost":$cost}}""")
    }

    private fun createConnectedViewModel() {
        server.enqueue(jsonResponse(chatModelsJson()))
        fakePlayer = FakeAudioPlayer()
        fakeSaver = FakeDownloadSaver()
        fakeRecorder = FakeAudioRecorder(context.cacheDir)
        container = AppContainer(
            context = context,
            apiClient = OpenCodeApi(OpenCodeApi.defaultClient(), rootUrl, inferenceRoot),
            audioPlayer = fakePlayer,
            downloadSaver = fakeSaver,
            audioRecorder = fakeRecorder
        )
        vm = AppViewModel(container)
        waitUntil("chat catalog loaded") { vm.catalog.value.any { it.id == "mock-chat" } }
        assertEquals("/go/v1/models", nextRequest().path)

        server.enqueue(jsonResponse(usageJson()))
        server.enqueue(jsonResponse(chatModelsJson()))
        vm.saveApiKey("oc_media_key")
        val savedEvent = readEvent()
        assertTrue(savedEvent is AppEvent.ShowSnackbar && savedEvent.message.contains("saved"))
        waitUntil("connected") {
            vm.connectionState.value is ConnectionState.Connected && vm.catalog.value.any { it.id == "mock-chat" }
        }
        assertEquals("/go/v1/usage", nextRequest().path)
        val catalogRequest = nextRequest()
        assertEquals("/go/v1/models", catalogRequest.path)
        assertEquals("Bearer oc_media_key", catalogRequest.getHeader("Authorization"))

        server.enqueue(jsonResponse(mediaModelsJson()))
        vm.refreshMediaCatalog()
        waitUntil("media catalog loaded") { vm.mediaCatalog.value.any { it.id == "mock-image" } }
        val mediaRequest = nextRequest()
        assertEquals("/inference/v1/models", mediaRequest.path)
        assertEquals("Bearer oc_media_key", mediaRequest.getHeader("Authorization"))
        assertEquals("OpencodeGoChat/1.0 (Android)", mediaRequest.getHeader("User-Agent"))

        // Settings changes are made through the store here so no snackbar events are queued.
        container.settingsStore.setSpeechSettings("mock-speech", "eve")
        container.settingsStore.setTranscriptionModelId("mock-transcribe")
        vm.selectModel("mock-chat")
    }

    // -------------------------------------------------------------------- Tests

    @Test
    fun imageGenerationPersistsDownloadsRegeneratesAndHandlesErrors() {
        createConnectedViewModel()
        vm.selectImageModel("mock-image")
        waitUntil("image model selected") { vm.settings.value.defaultImageModelId == "mock-image" }
        vm.setComposerMode(ComposerMode.IMAGE)

        server.enqueue(imageResponse())
        vm.updateDraftInput("A tiny red fox")
        vm.sendMessage()
        waitUntil("image conversation ready") { vm.selectedConversationId.value != null }
        val convId = vm.selectedConversationId.value!!
        waitUntil("generated image persisted") {
            val messages = messagesOf(convId)
            messages.size == 2 && messages.last().status == MessageStatus.COMPLETE &&
                messages.last().attachments.size == 1 && vm.imageGeneration.value == null
        }
        assertTrue(vm.draftInput.value.isEmpty())
        assertTrue(vm.draftAttachments.value.isEmpty())

        val imageRequest = nextRequest()
        assertEquals("POST", imageRequest.method)
        assertEquals("/openai/v1/images/generations", imageRequest.path)
        assertEquals("Bearer oc_media_key", imageRequest.getHeader("Authorization"))
        assertEquals("OpencodeGoChat/1.0 (Android)", imageRequest.getHeader("User-Agent"))
        val imageBody = AppJson.parseToJsonElement(imageRequest.body.readUtf8()) as JsonObject
        assertEquals("mock-image", imageBody["model"]!!.jsonPrimitive.content)
        assertEquals("A tiny red fox", imageBody["prompt"]!!.jsonPrimitive.content)
        assertEquals("1024x1024", imageBody["size"]!!.jsonPrimitive.content)
        assertEquals("png", imageBody["output_format"]!!.jsonPrimitive.content)

        val conversation = conversationOf(convId)!!
        assertEquals("A tiny red fox", conversation.title)
        assertEquals("mock-chat", conversation.modelId)
        val messages = messagesOf(convId)
        assertEquals(listOf(MessageRole.USER, MessageRole.ASSISTANT), messages.map { it.role })
        assertEquals("A tiny red fox", messages[0].content)
        val assistant = messages[1]
        assertEquals("", assistant.content)
        assertEquals("mock-image", assistant.modelId)
        assertEquals(MessageStatus.COMPLETE, assistant.status)
        assertEquals(0.05, assistant.costUsd!!, 1e-9)
        assertNotNull(assistant.latencyMs)
        val attachment = assistant.attachments.single()
        assertEquals(AttachmentKind.IMAGE, attachment.kind)
        assertEquals("image/png", attachment.mimeType)
        assertEquals(tinyPng.size.toLong(), attachment.sizeBytes)
        assertTrue(attachment.fileName.endsWith(".png"))
        val storedFile = container.attachmentStore.resolve(attachment)
        assertTrue(storedFile.exists())
        assertArrayEquals(tinyPng, storedFile.readBytes())

        // Downloading the generated image hands the original bytes to the saver.
        vm.downloadAttachment(attachment)
        waitUntil("image saved") { fakeSaver.lastFileName == attachment.fileName }
        assertEquals("image/png", fakeSaver.lastMimeType)
        assertArrayEquals(tinyPng, fakeSaver.lastBytes!!)
        val savedEvent = readEvent()
        assertTrue(savedEvent is AppEvent.ShowSnackbar && savedEvent.message.contains("Saved"))
        assertTrue((savedEvent as AppEvent.ShowSnackbar).message.contains("Downloads/Opencode Chat"))

        // Regenerate replaces the trailing image reply using the same image model.
        server.enqueue(imageResponse(cost = 0.07))
        vm.regenerateLast()
        waitUntil("image regenerated") {
            val last = messagesOf(convId).lastOrNull()
            messagesOf(convId).size == 2 && last?.status == MessageStatus.COMPLETE &&
                last.attachments.singleOrNull()?.id?.let { it != attachment.id } == true &&
                vm.imageGeneration.value == null
        }
        val regenRequest = nextRequest()
        assertEquals("/openai/v1/images/generations", regenRequest.path)
        val regenerated = messagesOf(convId).last()
        assertTrue(container.attachmentStore.resolve(regenerated.attachments.single()).exists())

        // Console balance errors are attached to the reply and can be retried.
        server.enqueue(
            jsonResponse("""{"error":{"message":"Insufficient Console balance"}}""", code = 402)
        )
        vm.regenerateLast()
        waitUntil("image error persisted") {
            val last = messagesOf(convId).lastOrNull()
            messagesOf(convId).size == 2 && last?.status == MessageStatus.ERROR &&
                last.errorMessage?.contains("Insufficient Console balance") == true &&
                vm.imageGeneration.value == null
        }
        nextRequest()
        val failed = messagesOf(convId).last()
        assertTrue(failed.attachments.isEmpty())
        assertEquals("mock-image", failed.modelId)

        server.enqueue(imageResponse(cost = 0.04))
        vm.regenerateLast()
        waitUntil("image retry succeeded") {
            val last = messagesOf(convId).lastOrNull()
            messagesOf(convId).size == 2 && last?.status == MessageStatus.COMPLETE &&
                last.attachments.size == 1 && vm.imageGeneration.value == null
        }
        nextRequest()
        assertTrue(container.attachmentStore.resolve(messagesOf(convId).last().attachments.single()).exists())
    }

    @Test
    fun readAloudGeneratesCachesPlaysPausesAndReportsBalanceErrors() {
        createConnectedViewModel()

        val conversationId = "conv-speech"
        val assistantId = "msg-speech"
        val assistantText = "# Hello\n\nThis is **bold** and `inline`.\n\n```kotlin\nprintln(\"skip\")\n```"
        runBlocking {
            container.dao.upsertConversation(
                ConversationEntity(
                    id = conversationId,
                    title = "Speech test",
                    modelId = "mock-chat",
                    createdAt = 1_000L,
                    updatedAt = 1_000L
                )
            )
            container.dao.upsertMessage(
                MessageEntity(
                    id = assistantId,
                    conversationId = conversationId,
                    position = 1,
                    role = MessageRole.ASSISTANT,
                    content = assistantText,
                    modelId = "mock-chat"
                )
            )
        }
        vm.openConversation(conversationId)
        waitUntil("conversation opened") { vm.messages.value.any { it.id == assistantId } }
        val assistant = vm.messages.value.first { it.id == assistantId }

        val audioBytes = "ID3-FAKE-MP3-AUDIO".toByteArray()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "audio/mpeg")
                .setBody(okio.Buffer().write(audioBytes))
        )
        vm.speakMessage(assistant)
        waitUntil("speech generated and playing") { vm.speechState.value is SpeechUiState.Active }
        val active = vm.speechState.value as SpeechUiState.Active
        assertEquals(assistantId, active.messageId)
        assertEquals("Mock Speech", active.modelName)
        assertEquals("eve", active.voice)
        assertEquals(1800, active.durationMs)
        assertTrue(active.isPlaying)
        assertTrue(active.fileName.startsWith("opencode_speech_") && active.fileName.endsWith(".mp3"))
        assertEquals(1, fakePlayer.playCount)
        assertArrayEquals(audioBytes, fakePlayer.lastFile!!.readBytes())

        val speechRequest = nextRequest()
        assertEquals("POST", speechRequest.method)
        assertEquals("/openai/v1/audio/speech", speechRequest.path)
        assertEquals("Bearer oc_media_key", speechRequest.getHeader("Authorization"))
        val speechBody = AppJson.parseToJsonElement(speechRequest.body.readUtf8()) as JsonObject
        assertEquals("mock-speech", speechBody["model"]!!.jsonPrimitive.content)
        assertEquals(SpeechText.fromMarkdown(assistantText), speechBody["input"]!!.jsonPrimitive.content)
        assertEquals("Hello This is bold and inline.", speechBody["input"]!!.jsonPrimitive.content)
        assertEquals("eve", speechBody["voice"]!!.jsonPrimitive.content)
        assertEquals("mp3", speechBody["response_format"]!!.jsonPrimitive.content)

        // Download the generated audio clip.
        vm.downloadSpeechAudio()
        waitUntil("speech audio saved") { fakeSaver.lastFileName?.startsWith("opencode_speech_") == true }
        assertEquals("audio/mpeg", fakeSaver.lastMimeType)
        assertArrayEquals(audioBytes, fakeSaver.lastBytes!!)
        val savedEvent = readEvent()
        assertTrue(savedEvent is AppEvent.ShowSnackbar && savedEvent.message.contains("Saved"))

        // Pause and resume.
        vm.toggleSpeechPlayback()
        assertEquals(1, fakePlayer.pauseCount)
        assertFalse((vm.speechState.value as SpeechUiState.Active).isPlaying)
        vm.toggleSpeechPlayback()
        assertEquals(1, fakePlayer.resumeCount)
        assertTrue((vm.speechState.value as SpeechUiState.Active).isPlaying)

        // Completion hides the player.
        fakePlayer.complete()
        waitUntil("playback completed") { vm.speechState.value is SpeechUiState.Idle }

        // Replaying the same message reuses the cached audio without another HTTP request.
        val requestsBeforeReplay = server.requestCount
        vm.speakMessage(assistant)
        waitUntil("cached speech playing") { vm.speechState.value is SpeechUiState.Active }
        assertEquals(2, fakePlayer.playCount)
        assertEquals(requestsBeforeReplay, server.requestCount)
        vm.closeSpeech()
        assertTrue(fakePlayer.stopCount >= 1)
        assertTrue(vm.speechState.value is SpeechUiState.Idle)

        // A 403 without detail explains Console balance to the user.
        val otherId = "msg-speech-2"
        runBlocking {
            container.dao.upsertMessage(
                MessageEntity(
                    id = otherId,
                    conversationId = conversationId,
                    position = 2,
                    role = MessageRole.ASSISTANT,
                    content = "A completely different reply.",
                    modelId = "mock-chat"
                )
            )
        }
        waitUntil("second message visible") { vm.messages.value.any { it.id == otherId } }
        val other = vm.messages.value.first { it.id == otherId }
        server.enqueue(
            jsonResponse("""{"error":{"type":"forbidden"}}""", code = 403)
        )
        vm.speakMessage(other)
        waitUntil("speech error returned to idle") { vm.speechState.value is SpeechUiState.Idle }
        val errorEvent = readEvent()
        assertTrue(errorEvent is AppEvent.ShowSnackbar)
        assertTrue((errorEvent as AppEvent.ShowSnackbar).message.contains("Console balance"))
        assertEquals(2, fakePlayer.playCount)
    }

    @Test
    fun dictationRecordsTranscribesAppendsToDraftAndCanBeCancelled() {
        createConnectedViewModel()

        vm.startDictation()
        waitUntil("recording started") { vm.dictationState.value is DictationState.Recording }
        assertTrue(fakeRecorder.recordingActive)

        server.enqueue(jsonResponse("""{"text":"hello from speech"}"""))
        vm.stopDictation()
        waitUntil("transcript appended") {
            vm.draftInput.value == "hello from speech" && vm.dictationState.value is DictationState.Idle
        }
        assertEquals(1, fakeRecorder.stopCount)
        assertFalse(fakeRecorder.recordingActive)
        val transcribeRequest = nextRequest()
        assertEquals("POST", transcribeRequest.method)
        assertEquals("/openai/v1/audio/transcriptions", transcribeRequest.path)
        assertEquals("Bearer oc_media_key", transcribeRequest.getHeader("Authorization"))
        assertTrue(transcribeRequest.getHeader("Content-Type")!!.startsWith("multipart/form-data"))
        val multipart = transcribeRequest.body.readUtf8()
        assertTrue(multipart.contains("name=\"model\""))
        assertTrue(multipart.contains("mock-transcribe"))
        assertTrue(multipart.contains("name=\"file\"; filename=\"dictation_test_1.wav\""))
        assertTrue(multipart.contains("Content-Type: audio/wav"))
        assertTrue(multipart.contains("name=\"response_format\""))
        assertFalse(File(context.cacheDir, "dictation/dictation_test_1.wav").exists())

        // A second recording appends to text that is already in the composer.
        vm.updateDraftInput("Prefix")
        server.enqueue(jsonResponse("""{"text":"more words"}"""))
        vm.startDictation()
        waitUntil("second recording started") {
            vm.dictationState.value is DictationState.Recording && fakeRecorder.startCount == 2
        }
        vm.stopDictation()
        waitUntil("second transcript appended") {
            vm.draftInput.value == "Prefix more words" && vm.dictationState.value is DictationState.Idle
        }
        nextRequest()

        // Cancelling a recording discards it without calling the API.
        vm.updateDraftInput("")
        vm.startDictation()
        waitUntil("third recording started") {
            vm.dictationState.value is DictationState.Recording && fakeRecorder.startCount == 3
        }
        vm.cancelDictation()
        assertTrue(vm.dictationState.value is DictationState.Idle)
        assertTrue(fakeRecorder.cancelCount >= 1)
        assertFalse(fakeRecorder.recordingActive)

        // If the microphone can't start, the user sees an explanation.
        fakeRecorder.startResult = false
        vm.startDictation()
        val startError = readEvent()
        waitUntil("failed start handled") {
            fakeRecorder.startCount == 4 && vm.dictationState.value is DictationState.Idle
        }
        assertTrue(startError is AppEvent.ShowSnackbar)
        assertTrue((startError as AppEvent.ShowSnackbar).message.contains("Couldn't start recording"))
    }

    @Test
    fun textDownloadsAndLegacyDestinationPickerFlow() {
        createConnectedViewModel()
        fakeSaver.result = DownloadResult.Saved("Downloads/Opencode Chat")
        vm.downloadTextFile("main.kt", "fun main() {}")
        waitUntil("code file saved") { fakeSaver.saveCount == 1 }
        assertEquals("main.kt", fakeSaver.lastFileName)
        assertEquals("text/plain", fakeSaver.lastMimeType)
        assertEquals("fun main() {}", fakeSaver.lastBytes!!.toString(Charsets.UTF_8))
        val saved = readEvent()
        assertTrue(saved is AppEvent.ShowSnackbar && saved.message.contains("Saved main.kt"))

        fakeSaver.result = DownloadResult.NeedsDestination
        vm.downloadTextFile("notes.md", "# Notes")
        waitUntil("destination picker requested") { fakeSaver.saveCount == 2 }
        val requestEvent = readEvent()
        assertTrue(requestEvent is AppEvent.RequestSaveLocation)
        requestEvent as AppEvent.RequestSaveLocation
        assertEquals("notes.md", requestEvent.fileName)
        assertEquals("text/markdown", requestEvent.mimeType)

        vm.savePendingDownloadToUri(Uri.parse("content://downloads/notes.md"))
        waitUntil("document saved via picker") { fakeSaver.uriBytes != null }
        assertEquals("# Notes", fakeSaver.uriBytes!!.toString(Charsets.UTF_8))
        val uriSaved = readEvent()
        assertTrue(uriSaved is AppEvent.ShowSnackbar && uriSaved.message.contains("Saved notes.md"))

        val missing = Attachment(
            id = "missing",
            fileName = "gone.pdf",
            mimeType = "application/pdf",
            localPath = "attachments/does-not-exist.pdf",
            sizeBytes = 10,
            kind = AttachmentKind.PDF
        )
        vm.downloadAttachment(missing)
        val missingEvent = readEvent()
        assertTrue(missingEvent is AppEvent.ShowSnackbar)
        assertTrue((missingEvent as AppEvent.ShowSnackbar).message.contains("no longer available"))
    }

    @Test
    fun mediaSettingsPersistNormalizedOptions() {
        createConnectedViewModel()
        vm.selectImageModel("mock-image")
        assertEquals("mock-image", vm.settings.value.defaultImageModelId)
        assertEquals("mock-image", container.settingsStore.settings.value.defaultImageModelId)

        vm.setImageOptions(ImageGenerationOptions(aspectRatio = "16:9", size = "4K", quality = "high"))
        assertEquals("16:9", vm.settings.value.imageOptions.aspectRatio)
        assertEquals("Auto", vm.settings.value.imageOptions.size)
        assertEquals("high", vm.settings.value.imageOptions.quality)
        assertEquals("16:9", container.settingsStore.settings.value.imageOptions.aspectRatio)

        vm.setSpeechSettings("mock-speech", "  narrator  ")
        assertEquals("mock-speech", vm.settings.value.speechModelId)
        assertEquals("narrator", vm.settings.value.speechVoice)
        val event = readEvent()
        assertTrue(event is AppEvent.ShowSnackbar && event.message.contains("voice saved"))

        vm.setSpeechSettings("mock-speech", "   ")
        assertEquals("", vm.settings.value.speechVoice) // Mock Speech has no built-in default voice.
        readEvent()

        vm.setTranscriptionModel("mock-transcribe")
        assertEquals("mock-transcribe", vm.settings.value.transcriptionModelId)
        assertEquals("mock-transcribe", container.settingsStore.settings.value.transcriptionModelId)
    }
}
