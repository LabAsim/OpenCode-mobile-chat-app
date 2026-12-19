package com.opencodego.chat.data.api

import com.opencodego.chat.data.model.ApiException
import com.opencodego.chat.data.model.AppJson
import com.opencodego.chat.data.model.ImageGenerationOptions
import com.opencodego.chat.data.model.ImageReference
import com.opencodego.chat.data.model.MediaKind
import com.opencodego.chat.data.model.MediaModel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Base64

class MediaApiTest {

    private lateinit var server: MockWebServer
    private lateinit var api: OpenCodeApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = OpenCodeApi(
            client = OpenCodeApi.defaultClient(),
            defaultRootUrl = server.url("/go").toString().trimEnd('/'),
            inferenceRootUrl = server.url("/inference").toString().trimEnd('/')
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun jsonResponse(body: String, code: Int = 200): MockResponse =
        MockResponse()
            .setResponseCode(code)
            .setHeader("Content-Type", "application/json")
            .setBody(body)

    private fun b64(text: String): String = Base64.getEncoder().encodeToString(text.toByteArray())

    private fun imageModel(
        id: String,
        basePath: String,
        outputs: List<String> = listOf("image/png", "image/jpeg")
    ) = MediaModel(
        id = id,
        name = "Test $id",
        kind = MediaKind.IMAGE,
        baseUrl = server.url(basePath).toString().trimEnd('/'),
        outputMimeTypes = outputs,
        supportsImageInput = true,
        maxReferenceImages = 10
    )

    private fun speechModel() = MediaModel(
        id = "grok-voice-tts-1.0",
        name = "Grok Voice TTS 1.0",
        kind = MediaKind.SPEECH,
        baseUrl = server.url("/openai/v1").toString().trimEnd('/'),
        outputMimeTypes = listOf("audio/mpeg", "audio/wav")
    )

    private fun transcriptionModel() = MediaModel(
        id = "whisper-large-v3-turbo",
        name = "Whisper Large v3 Turbo",
        kind = MediaKind.TRANSCRIPTION,
        baseUrl = server.url("/openai/v1").toString().trimEnd('/')
    )

    // ------------------------------------------------------------- Model list

    @Test
    fun fetchMediaModelsParsesImageSpeechAndTranscriptionEntries() = runBlocking {
        server.enqueue(
            jsonResponse(
                """
                {"object":"list","data":[
                  {"id":"gemini-nano-banana-3","type":"image","name":"Nano Banana 3",
                   "description":"Image model","modalities":{"input":["text","image/png"],"output":["image/png","image/jpeg"]},
                   "cost":{"image":{"output":{"price":30}}},
                   "api":{"images":{"base_url":"https://opencode.ai/inference/google/v1beta"}},"recommended_api":"images"},
                  {"id":"grok-imagine-image-2.0","type":"image","name":"Grok Imagine Image 2.0",
                   "modalities":{"input":["text","image/png"],"output":["image/jpeg","image/png"]},
                   "cost":{"image":{"output":{"price":0.04,"unit":"image"}}},
                   "api":{"images":{"base_url":"https://opencode.ai/inference/xai/v1"}},"recommended_api":"images"},
                  {"id":"grok-voice-tts-1.0","type":"speech","name":"Grok Voice TTS 1.0",
                   "modalities":{"input":["text"],"output":["audio/mpeg","audio/wav","audio/pcm"]},
                   "cost":{"text":{"input":{"price":15,"unit":"character"}}},
                   "api":{"speech":{"base_url":"https://opencode.ai/inference/openai/v1"}},"recommended_api":"speech"},
                  {"id":"gemini-3.8-flash-tts","type":"speech","name":"Gemini 3.8 Flash TTS",
                   "modalities":{"input":["text"],"output":["audio/pcm","audio/wav"]},
                   "cost":{"text":{"input":{"price":0.5}},"audio":{"output":{"price":9}}},
                   "api":{"speech":{"base_url":"https://opencode.ai/inference/openai/v1"}},"recommended_api":"speech"},
                  {"id":"whisper-large-v3-turbo","type":"transcription","name":"Whisper Large v3 Turbo",
                   "modalities":{"input":["audio/wav"],"output":["text"]},
                   "cost":{"audio":{"input":{"price":0.0002,"unit":"minute"}}},
                   "api":{"transcriptions":{"base_url":"https://opencode.ai/inference/openai/v1"}},"recommended_api":"transcriptions"},
                  {"id":"some-chat","type":"chat","name":"Chat","modalities":{"input":["text"],"output":["text"]},
                   "api":{"chat-completions":{"base_url":"https://opencode.ai/inference/openai/v1"}}}
                ]}
                """.trimIndent()
            )
        )

        val models = api.fetchMediaModels("oc_media_key")
        assertEquals(5, models.size)
        assertTrue(models.none { it.id == "some-chat" })
        val request = server.takeRequest()
        assertEquals("/inference/v1/models", request.path)
        assertEquals("Bearer oc_media_key", request.getHeader("Authorization"))
        assertEquals("OpencodeGoChat/1.0 (Android)", request.getHeader("User-Agent"))

        val gemini = models.first { it.id == "gemini-nano-banana-3" }
        assertEquals(MediaKind.IMAGE, gemini.kind)
        assertEquals("$30.00 / 1M image tokens", gemini.priceLabel)
        assertEquals(listOf("image/png", "image/jpeg"), gemini.outputMimeTypes)
        assertEquals(10, gemini.maxReferenceImages)
        assertTrue(gemini.supportsImageReferences)

        val grok = models.first { it.id == "grok-imagine-image-2.0" }
        assertEquals("$0.04 / image", grok.priceLabel)
        assertEquals(5, grok.maxReferenceImages)

        val grokSpeech = models.first { it.id == "grok-voice-tts-1.0" }
        assertEquals(MediaKind.SPEECH, grokSpeech.kind)
        assertEquals("$15.00 / 1M chars", grokSpeech.priceLabel)
        assertEquals("eve", grokSpeech.recommendedVoice())
        assertEquals("mp3", grokSpeech.preferredSpeechFormat().requestName)

        val geminiSpeech = models.first { it.id == "gemini-3.8-flash-tts" }
        assertEquals("Token-priced", geminiSpeech.priceLabel)
        assertEquals("wav", geminiSpeech.preferredSpeechFormat().requestName)
        assertEquals("Kore", geminiSpeech.recommendedVoice())

        val whisper = models.first { it.id == "whisper-large-v3-turbo" }
        assertEquals(MediaKind.TRANSCRIPTION, whisper.kind)
        assertEquals("$0.0002 / min", whisper.priceLabel)
    }

    // ---------------------------------------------------------------- Images

    @Test
    fun openAiImageGenerationAndEditUseCorrectEndpointsAndBodies() = runBlocking {
        val model = imageModel("gpt-image-test", "/openai/v1")
        val png = byteArrayOf(1, 2, 3, 4)
        server.enqueue(
            jsonResponse(
                """{"data":[{"b64_json":"${Base64.getEncoder().encodeToString(png)}"}],"output_format":"jpeg","usage":{"cost":0.25}}"""
            )
        )

        val generated = api.generateImage(
            apiKey = "oc_key",
            model = model,
            prompt = "A cat in a hat",
            options = ImageGenerationOptions(aspectRatio = "16:9", size = "1K", quality = "high"),
            references = emptyList()
        )
        assertArrayEquals(png, generated.images.single().bytes)
        assertEquals("image/jpeg", generated.images.single().mimeType)
        assertEquals(0.25, generated.costUsd!!, 1e-9)

        val generateRequest = server.takeRequest()
        assertEquals("POST", generateRequest.method)
        assertEquals("/openai/v1/images/generations", generateRequest.path)
        assertEquals("Bearer oc_key", generateRequest.getHeader("Authorization"))
        val generateBody = AppJson.parseToJsonElement(generateRequest.body.readUtf8()) as JsonObject
        assertEquals("gpt-image-test", generateBody["model"]!!.jsonPrimitive.content)
        assertEquals("A cat in a hat", generateBody["prompt"]!!.jsonPrimitive.content)
        assertEquals("1536x1024", generateBody["size"]!!.jsonPrimitive.content)
        assertEquals("high", generateBody["quality"]!!.jsonPrimitive.content)
        assertEquals("png", generateBody["output_format"]!!.jsonPrimitive.content)
        assertEquals(1, generateBody["n"]!!.jsonPrimitive.content.toInt())

        server.enqueue(
            jsonResponse(
                """{"data":[{"b64_json":"${Base64.getEncoder().encodeToString(byteArrayOf(9, 8))}","mime_type":"image/webp"}]}"""
            )
        )
        val edited = api.generateImage(
            apiKey = "oc_key",
            model = model,
            prompt = "Make it blue",
            options = ImageGenerationOptions(aspectRatio = "9:16", quality = "low"),
            references = listOf(ImageReference(byteArrayOf(7, 7, 7), "image/png", "reference.png"))
        )
        assertEquals("image/webp", edited.images.single().mimeType)

        val editRequest = server.takeRequest()
        assertEquals("/openai/v1/images/edits", editRequest.path)
        assertTrue(editRequest.getHeader("Content-Type")!!.startsWith("multipart/form-data"))
        val multipart = editRequest.body.readUtf8()
        assertTrue(multipart.contains("name=\"model\""))
        assertTrue(multipart.contains("gpt-image-test"))
        assertTrue(multipart.contains("name=\"prompt\""))
        assertTrue(multipart.contains("Make it blue"))
        assertTrue(multipart.contains("1024x1536"))
        assertTrue(multipart.contains("name=\"image[]\"; filename=\"reference.png\""))
        assertTrue(multipart.contains("Content-Type: image/png"))
    }

    @Test
    fun googleImageRequestsNativeGenerateContentAndSkipsThoughtPreviews() = runBlocking {
        val model = imageModel("gemini-nano-banana-3", "/google/v1beta", listOf("image/png", "image/jpeg"))
        val finalBytes = "final-image".toByteArray()
        val draftBytes = "draft-image".toByteArray()
        server.enqueue(
            jsonResponse(
                """
                {"candidates":[{"finishReason":"STOP","content":{"parts":[
                  {"text":"Here is your image"},
                  {"inlineData":{"mimeType":"image/png","data":"${Base64.getEncoder().encodeToString(finalBytes)}"}},
                  {"thought":true,"inlineData":{"mimeType":"image/png","data":"${Base64.getEncoder().encodeToString(draftBytes)}"}}
                ]}}],"usageMetadata":{"cost":0.05}}
                """.trimIndent()
            )
        )

        val result = api.generateImage(
            apiKey = "oc_key",
            model = model,
            prompt = "A paper plane",
            options = ImageGenerationOptions(aspectRatio = "16:9", size = "2K", quality = "auto"),
            references = listOf(ImageReference(byteArrayOf(1, 2), "image/jpeg", "ref.jpg"))
        )
        assertEquals(1, result.images.size)
        assertArrayEquals(finalBytes, result.images.single().bytes)
        assertEquals("image/png", result.images.single().mimeType)
        assertEquals("Here is your image", result.text)
        assertEquals(0.05, result.costUsd!!, 1e-9)

        val request = server.takeRequest()
        assertEquals("/google/v1beta/models/gemini-nano-banana-3:generateContent", request.path)
        val body = AppJson.parseToJsonElement(request.body.readUtf8()) as JsonObject
        val contents = body["contents"]!!.jsonArray
        val parts = contents[0].jsonObject["parts"]!!.jsonArray
        assertEquals(2, parts.size)
        assertEquals("A paper plane", parts[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("image/jpeg", parts[1].jsonObject["inlineData"]!!.jsonObject["mimeType"]!!.jsonPrimitive.content)
        val generationConfig = body["generationConfig"]!!.jsonObject
        assertEquals("IMAGE", generationConfig["responseModalities"]!!.jsonArray[0].jsonPrimitive.content)
        val imageConfig = generationConfig["imageConfig"]!!.jsonObject
        assertEquals("16:9", imageConfig["aspectRatio"]!!.jsonPrimitive.content)
        assertEquals("2K", imageConfig["imageSize"]!!.jsonPrimitive.content)

        // A text-only Google response surfaces the model's explanation as an error.
        server.enqueue(
            jsonResponse(
                """{"candidates":[{"finishReason":"SAFETY","content":{"parts":[{"text":"I can't create that image."}]}}]}"""
            )
        )
        try {
            api.generateImage("oc_key", model, "Blocked prompt", ImageGenerationOptions(), emptyList())
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.message!!.contains("I can't create that image."))
        }
        server.takeRequest()
        Unit
    }

    @Test
    fun xaiAndOpenRouterImageRequestsUseProviderFields() = runBlocking {
        // xAI generation
        val xai = imageModel("grok-imagine-image-2.0", "/xai/v1", listOf("image/jpeg", "image/png"))
        server.enqueue(
            jsonResponse(
                """{"data":[{"b64_json":"${b64("xai-image")}","mime_type":"image/jpeg","respect_moderation":true}],"usage":{"cost":0.06}}"""
            )
        )
        val xaiResult = api.generateImage(
            "oc_key",
            xai,
            "A red lantern",
            ImageGenerationOptions(aspectRatio = "Auto", size = "2K", quality = "low"),
            emptyList()
        )
        assertArrayEquals("xai-image".toByteArray(), xaiResult.images.single().bytes)
        assertEquals("image/jpeg", xaiResult.images.single().mimeType)
        assertEquals(0.06, xaiResult.costUsd!!, 1e-9)

        val xaiRequest = server.takeRequest()
        assertEquals("/xai/v1/images/generations", xaiRequest.path)
        val xaiBody = AppJson.parseToJsonElement(xaiRequest.body.readUtf8()) as JsonObject
        assertEquals("grok-imagine-image-2.0", xaiBody["model"]!!.jsonPrimitive.content)
        assertEquals("2k", xaiBody["resolution"]!!.jsonPrimitive.content)
        assertEquals("low", xaiBody["quality"]!!.jsonPrimitive.content)
        assertFalse(xaiBody.containsKey("aspect_ratio"))

        // xAI edit with two references uses `images`
        server.enqueue(jsonResponse("""{"data":[{"b64_json":"${b64("edited")}","mime_type":"image/png"}],"usage":{"cost":0.09}}"""))
        api.generateImage(
            "oc_key",
            xai,
            "Combine them",
            ImageGenerationOptions(aspectRatio = "1:1", size = "1K", quality = "auto"),
            listOf(
                ImageReference("one".toByteArray(), "image/png", "one.png"),
                ImageReference("two".toByteArray(), "image/png", "two.png")
            )
        )
        val xaiEdit = server.takeRequest()
        assertEquals("/xai/v1/images/edits", xaiEdit.path)
        val xaiEditBody = AppJson.parseToJsonElement(xaiEdit.body.readUtf8()) as JsonObject
        val images = xaiEditBody["images"]!!.jsonArray
        assertEquals(2, images.size)
        assertTrue(images[0].jsonObject["url"]!!.jsonPrimitive.content.startsWith("data:image/png;base64,"))
        assertFalse(xaiEditBody.containsKey("image"))
        assertEquals("1k", xaiEditBody["resolution"]!!.jsonPrimitive.content)

        // xAI moderation-withheld rows produce a friendly error.
        server.enqueue(jsonResponse("""{"data":[{"respect_moderation":false}]}"""))
        try {
            api.generateImage("oc_key", xai, "Nope", ImageGenerationOptions(), emptyList())
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.message!!.contains("moderation"))
        }
        server.takeRequest()

        // OpenRouter / Seedream
        val openRouter = imageModel("seedream-5.5", "/openrouter/api/v1", listOf("image/png", "image/jpeg"))
        server.enqueue(
            jsonResponse("""{"data":[{"b64_json":"${b64("seedream")}","media_type":"image/png"}],"usage":{"cost":0.02}}""")
        )
        val orResult = api.generateImage(
            "oc_key",
            openRouter,
            "Paper-cut mountains",
            ImageGenerationOptions(aspectRatio = "16:9", size = "1.5K", quality = "auto"),
            listOf(ImageReference("ref".toByteArray(), "image/jpeg", "ref.jpg"))
        )
        assertArrayEquals("seedream".toByteArray(), orResult.images.single().bytes)
        assertEquals("image/png", orResult.images.single().mimeType)

        val orRequest = server.takeRequest()
        assertEquals("/openrouter/api/v1/images", orRequest.path)
        val orBody = AppJson.parseToJsonElement(orRequest.body.readUtf8()) as JsonObject
        assertEquals("seedream-5.5", orBody["model"]!!.jsonPrimitive.content)
        assertEquals("1.5K", orBody["resolution"]!!.jsonPrimitive.content)
        assertEquals("16:9", orBody["aspect_ratio"]!!.jsonPrimitive.content)
        assertEquals("png", orBody["output_format"]!!.jsonPrimitive.content)
        val refs = orBody["input_references"]!!.jsonArray
        assertEquals("image_url", refs[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertTrue(
            refs[0].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content
                .startsWith("data:image/jpeg;base64,")
        )
    }

    @Test
    fun speechSynthesisTranscriptionAndConsoleBalanceErrors() = runBlocking {
        val speech = speechModel()
        val audioBytes = "ID3-audio-bytes".toByteArray()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "audio/mpeg")
                .setBody(okio.Buffer().write(audioBytes))
        )

        val audio = api.synthesizeSpeech("oc_key", speech, "Hello from the app", "eve")
        assertArrayEquals(audioBytes, audio.bytes)
        assertEquals("audio/mpeg", audio.mimeType)
        assertEquals("mp3", audio.format.extension)

        val speechRequest = server.takeRequest()
        assertEquals("/openai/v1/audio/speech", speechRequest.path)
        assertEquals("Bearer oc_key", speechRequest.getHeader("Authorization"))
        val speechBody = AppJson.parseToJsonElement(speechRequest.body.readUtf8()) as JsonObject
        assertEquals("grok-voice-tts-1.0", speechBody["model"]!!.jsonPrimitive.content)
        assertEquals("Hello from the app", speechBody["input"]!!.jsonPrimitive.content)
        assertEquals("eve", speechBody["voice"]!!.jsonPrimitive.content)
        assertEquals("mp3", speechBody["response_format"]!!.jsonPrimitive.content)

        // Transcription uses multipart with model/file and returns text.
        server.enqueue(jsonResponse("""{"text":"  hello world  "}"""))
        val transcript = api.transcribeAudio(
            "oc_key",
            transcriptionModel(),
            byteArrayOf(1, 2, 3, 4),
            "dictation.wav",
            "audio/wav"
        )
        assertEquals("hello world", transcript)
        val transcribeRequest = server.takeRequest()
        assertEquals("/openai/v1/audio/transcriptions", transcribeRequest.path)
        assertTrue(transcribeRequest.getHeader("Content-Type")!!.startsWith("multipart/form-data"))
        val multipart = transcribeRequest.body.readUtf8()
        assertTrue(multipart.contains("name=\"model\""))
        assertTrue(multipart.contains("whisper-large-v3-turbo"))
        assertTrue(multipart.contains("name=\"file\"; filename=\"dictation.wav\""))
        assertTrue(multipart.contains("name=\"response_format\""))
        assertTrue(multipart.contains("json"))

        // 403 without a server detail explains Console balance instead of blaming Go plans.
        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"error":{"type":"forbidden"}}""")
        )
        try {
            api.synthesizeSpeech("oc_key", speech, "Hello", "eve")
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertEquals(403, e.statusCode)
            assertNotNull(e.message)
            assertTrue(e.message!!.contains("Console balance"))
            assertFalse(e.message!!.contains("Go subscription may be inactive"))
        }
        server.takeRequest()

        // 402 with detail is surfaced.
        server.enqueue(
            MockResponse()
                .setResponseCode(402)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"error":{"message":"Workspace balance exhausted"}}""")
        )
        try {
            api.generateImage("oc_key", imageModel("gpt-image-test", "/openai/v1"), "Test", ImageGenerationOptions(), emptyList())
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertEquals(402, e.statusCode)
            assertEquals("Workspace balance exhausted", e.message)
        }
        server.takeRequest()
        Unit
    }
}
