package com.opencodego.chat.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.opencodego.chat.AppContainer
import com.opencodego.chat.data.api.OpenCodeApi
import com.opencodego.chat.data.local.AppDatabase
import com.opencodego.chat.data.local.MessageRole
import com.opencodego.chat.data.local.MessageStatus
import com.opencodego.chat.data.model.AttachmentKind
import com.opencodego.chat.data.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode
import java.io.File
import java.io.FileOutputStream
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ImageReferenceIntegrationTest {

    private lateinit var server: MockWebServer
    private lateinit var context: Context
    private lateinit var container: AppContainer
    private lateinit var vm: AppViewModel

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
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

    private fun waitUntil(description: String, timeoutMs: Long = 12_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (runCatching(condition).getOrDefault(false)) return
            Thread.sleep(20)
        }
        throw AssertionError("Timed out waiting for: $description")
    }

    @Test
    fun cameraReferencePhotoIsSentAsOpenAiImageEdit() {
        val rootUrl = server.url("/go").toString().trimEnd('/')
        val inferenceRoot = server.url("/inference").toString().trimEnd('/')
        val chatBase = "$rootUrl/openai/v1"
        val mediaBase = server.url("/openai/v1").toString().trimEnd('/')
        val chatModels = """{"object":"list","data":[{"id":"mock-chat","type":"chat","name":"Mock Chat","modalities":{"input":["text","image/png"],"output":["text"]},"api":{"chat-completions":{"base_url":"$chatBase"}},"recommended_api":"chat-completions","go":{"monthly_usage":{"go":100},"featured":true}}]}"""
        val mediaModels = """{"object":"list","data":[{"id":"mock-image","type":"image","name":"Mock Image","modalities":{"input":["text","image/jpeg"],"output":["image/png"]},"cost":{"image":{"output":{"price":0.05,"unit":"image"}}},"api":{"images":{"base_url":"$mediaBase"}},"recommended_api":"images"}]}"""
        val usage = """{"usage":{"rolling":{"status":"ok","percent":1},"weekly":{"status":"ok","percent":1},"monthly":{"status":"ok","percent":1}}}"""
        fun json(body: String) = MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(body)

        server.enqueue(json(chatModels))
        container = AppContainer(
            context = context,
            apiClient = OpenCodeApi(OpenCodeApi.defaultClient(), rootUrl, inferenceRoot),
            audioPlayer = FakeAudioPlayer(),
            downloadSaver = FakeDownloadSaver(),
            audioRecorder = FakeAudioRecorder(context.cacheDir)
        )
        vm = AppViewModel(container)
        waitUntil("catalog loaded") { vm.catalog.value.any { it.id == "mock-chat" } }
        server.takeRequest()

        server.enqueue(json(usage))
        server.enqueue(json(chatModels))
        vm.saveApiKey("oc_ref_key")
        runBlocking { withTimeout(4000) { vm.events.first() } }
        waitUntil("connected") { vm.connectionState.value is ConnectionState.Connected && vm.catalog.value.any { it.id == "mock-chat" } }
        server.takeRequest()
        server.takeRequest()

        server.enqueue(json(mediaModels))
        vm.refreshMediaCatalog()
        waitUntil("media loaded") { vm.mediaCatalog.value.any { it.kind == MediaKind.IMAGE && it.id == "mock-image" } }
        server.takeRequest()
        vm.selectImageModel("mock-image")
        vm.setComposerMode(ComposerMode.IMAGE)

        // Write a real JPEG to disk and feed it through the camera import path.
        val temp = File(context.cacheDir, "camera/test_capture.jpg").apply { parentFile?.mkdirs() }
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(10, 120, 200))
        FileOutputStream(temp).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out) }
        bitmap.recycle()
        vm.importCameraPhoto(temp)
        waitUntil("reference photo imported") {
            vm.draftAttachments.value.size == 1 && !vm.isImportingAttachments.value
        }
        val reference = vm.draftAttachments.value.single()
        assertEquals(AttachmentKind.IMAGE, reference.kind)
        assertEquals("image/jpeg", reference.mimeType)

        val encoded = Base64.getEncoder().encodeToString(
            Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=")
        )
        server.enqueue(json("""{"data":[{"b64_json":"$encoded"}],"output_format":"png","usage":{"cost":0.05}}"""))
        vm.updateDraftInput("Make the reference blue")
        vm.sendMessage()
        waitUntil("edited image persisted") {
            val id = vm.selectedConversationId.value
            id != null && runBlocking { container.dao.getMessages(id) }.let { list ->
                list.size == 2 && list.last().role == MessageRole.ASSISTANT &&
                    list.last().status == MessageStatus.COMPLETE && list.last().attachments.size == 1
            } && vm.imageGeneration.value == null
        }
        val conversationId = vm.selectedConversationId.value!!
        val messages = runBlocking { container.dao.getMessages(conversationId) }
        assertEquals(1, messages[0].attachments.size)
        assertEquals("Make the reference blue", messages[0].content)
        val generated = messages[1].attachments.single()
        assertNotNull(generated)
        assertTrue(container.attachmentStore.resolve(generated).exists())

        val editRequest = server.takeRequest()
        assertEquals("/openai/v1/images/edits", editRequest.path)
        assertTrue(editRequest.getHeader("Content-Type")!!.startsWith("multipart/form-data"))
        val multipart = editRequest.body.readUtf8()
        assertTrue(multipart.contains("name=\"prompt\""))
        assertTrue(multipart.contains("Make the reference blue"))
        assertTrue(multipart.contains("name=\"image[]\"; filename=\"Photo_"))
        assertTrue(multipart.contains("Content-Type: image/jpeg"))
    }
}
