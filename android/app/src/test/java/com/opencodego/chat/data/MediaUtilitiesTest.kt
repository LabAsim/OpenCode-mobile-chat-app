package com.opencodego.chat.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.opencodego.chat.data.files.AndroidDownloadSaver
import com.opencodego.chat.data.files.DownloadResult
import com.opencodego.chat.data.files.mimeTypeForFileName
import com.opencodego.chat.data.files.sanitizeDownloadFileName
import com.opencodego.chat.data.model.AppJson
import com.opencodego.chat.data.model.ImageGenerationOptions
import com.opencodego.chat.data.model.MediaCatalogKeys
import com.opencodego.chat.data.model.MediaKind
import com.opencodego.chat.data.model.MediaModel
import com.opencodego.chat.data.model.normalizedFor
import com.opencodego.chat.data.model.summaryFor
import com.opencodego.chat.data.speech.SpeechText
import com.opencodego.chat.ui.markdown.MarkdownBlock
import com.opencodego.chat.ui.markdown.MarkdownParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MediaUtilitiesTest {

    @Test
    fun bundledMediaCatalogCoversImagesSpeechAndTranscription() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val raw = context.resources.openRawResource(com.opencodego.chat.R.raw.fallback_media_models)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        val models = AppJson.decodeFromString<List<MediaModel>>(raw)

        assertEquals(6, models.count { it.kind == MediaKind.IMAGE })
        assertEquals(6, models.count { it.kind == MediaKind.SPEECH })
        assertEquals(7, models.count { it.kind == MediaKind.TRANSCRIPTION })
        assertTrue(models.any { it.id == MediaCatalogKeys.DEFAULT_IMAGE_MODEL_ID })
        assertTrue(models.any { it.id == MediaCatalogKeys.DEFAULT_SPEECH_MODEL_ID })
        assertTrue(models.any { it.id == MediaCatalogKeys.DEFAULT_TRANSCRIPTION_MODEL_ID })

        val image = models.first { it.id == "gemini-nano-banana-2.1" }
        assertTrue(image.supportsImageReferences)
        assertTrue(image.maxReferenceImages > 0)
        assertTrue(image.baseUrl.startsWith("https://opencode.ai/inference/"))
        assertTrue(image.priceLabel.isNotBlank())

        val grokSpeech = models.first { it.id == "grok-voice-tts-1.0" }
        assertEquals("eve", grokSpeech.recommendedVoice())
        assertEquals(listOf("eve", "ara", "rex", "sal", "leo", "una"), grokSpeech.voiceSuggestions())
        assertEquals("mp3", grokSpeech.preferredSpeechFormat().requestName)

        val geminiSpeech = models.first { it.id == "gemini-3.8-flash-tts" }
        assertEquals("wav", geminiSpeech.preferredSpeechFormat().requestName)
        assertEquals("audio/wav", geminiSpeech.preferredSpeechFormat().mimeType)
        assertEquals("Kore", geminiSpeech.resolveVoice("  "))
        assertEquals("Puck", geminiSpeech.resolveVoice("Puck"))

        val whisper = models.first { it.id == "whisper-large-v3-turbo" }
        assertEquals(MediaKind.TRANSCRIPTION, whisper.kind)
        assertFalse(whisper.supportsImageInput)
    }

    @Test
    fun imageOptionsNormalizeAndSummarizePerProvider() {
        val openAi = MediaModel(
            id = "gpt-image-2.5-sunburst",
            name = "GPT Image",
            kind = MediaKind.IMAGE,
            baseUrl = "https://opencode.ai/inference/openai/v1"
        )
        val google = MediaModel(
            id = "gemini-nano-banana-3",
            name = "Nano Banana",
            kind = MediaKind.IMAGE,
            baseUrl = "https://opencode.ai/inference/google/v1beta"
        )
        val openRouter = MediaModel(
            id = "seedream-5.5",
            name = "Seedream",
            kind = MediaKind.IMAGE,
            baseUrl = "https://opencode.ai/inference/openrouter/api/v1"
        )

        val openAiOptions = ImageGenerationOptions(aspectRatio = "16:9", size = "4K", quality = "high").normalizedFor(openAi)
        assertEquals("16:9", openAiOptions.aspectRatio)
        assertEquals("Auto", openAiOptions.size)
        assertEquals("high", openAiOptions.quality)
        assertEquals("16:9 · High", openAiOptions.summaryFor(openAi))

        val googleOptions = ImageGenerationOptions(aspectRatio = "4:3", size = "4K", quality = "high").normalizedFor(google)
        assertEquals("4:3", googleOptions.aspectRatio)
        assertEquals("4K", googleOptions.size)
        assertEquals("auto", googleOptions.quality)
        assertEquals("4:3 · 4K", googleOptions.summaryFor(google))

        val orOptions = ImageGenerationOptions(aspectRatio = "21:9", size = "4K", quality = "low").normalizedFor(openRouter)
        assertEquals("1:1", orOptions.aspectRatio)
        assertEquals("1K", orOptions.size)
        assertEquals("auto", orOptions.quality)
        assertEquals("1:1 · 1K", orOptions.summaryFor(openRouter))

        val xai = openAi.copy(baseUrl = "https://opencode.ai/inference/xai/v1")
        val xaiOptions = ImageGenerationOptions(aspectRatio = "Auto", size = "2K", quality = "medium").normalizedFor(xai)
        assertEquals("Auto", xaiOptions.aspectRatio)
        assertEquals("2K", xaiOptions.size)
        assertEquals("medium", xaiOptions.quality)
        assertEquals("Auto · 2K · Medium", xaiOptions.summaryFor(xai))
    }

    @Test
    fun markdownToSpeechTextDropsCodeAndFormatting() {
        val markdown = """
            # Title

            Here is **bold**, _italic_, a [link](https://example.com) and `inline`.

            ```kotlin
            fun main() = println("not read aloud")
            ```

            - First item
            - [x] Done item

            > A quote with https://example.com/path
        """.trimIndent()
        val speech = SpeechText.fromMarkdown(markdown)
        assertEquals(
            "Title Here is bold, italic, a link and inline. First item Done item A quote with",
            speech
        )
        assertFalse(speech.contains("println"))
        assertFalse(speech.contains("https://"))
        assertFalse(speech.contains("**"))
    }

    @Test
    fun markdownToSpeechTextTruncatesAtNaturalBoundary() {
        val long = (1..10).joinToString(" ") { "Sentence number $it is here." }
        val fitted = SpeechText.fit(long, maxChars = 70)
        assertTrue(fitted.length <= 70)
        assertTrue(fitted.endsWith("."))
        assertEquals("", SpeechText.fromMarkdown("```python\nprint('only code')\n```"))
        assertEquals("", SpeechText.fromMarkdown("   \n  "))
    }

    @Test
    fun markdownParserExtractsCodeFileNames() {
        val blocks = MarkdownParser.parse(
            """
            ```python title="main.py"
            print("hi")
            ```

            ```kotlin
            fun x() = 1
            ```

            ```bash
            echo hi
            ```

            ```main.js
            console.log(1)
            ```

            ```python
            print("auto")
            ```

            ```text
            notes
            ```
            """.trimIndent()
        ).filterIsInstance<MarkdownBlock.Code>()
        assertEquals(6, blocks.size)

        assertEquals("python", blocks[0].language)
        assertEquals("main.py", blocks[0].fileName)
        assertEquals("main.py", MarkdownParser.suggestedFileName(blocks[0].language, blocks[0].fileName))

        assertNull(blocks[1].fileName)
        assertEquals("kotlin", blocks[1].language)
        assertEquals("code.kt", MarkdownParser.suggestedFileName(blocks[1].language, blocks[1].fileName))
        assertEquals("code.sh", MarkdownParser.suggestedFileName(blocks[2].language, blocks[2].fileName))
        assertEquals("main.js", blocks[3].fileName)
        assertEquals("js", blocks[3].language)
        assertEquals("snippet.txt", MarkdownParser.suggestedFileName(null, null))
        assertEquals("Dockerfile", MarkdownParser.suggestedFileName("dockerfile", "Dockerfile"))
        assertEquals("report.md", MarkdownParser.suggestedFileName("markdown", "docs/report"))
        assertEquals("my notes.md", MarkdownParser.suggestedFileName("markdown", "my notes"))
        assertEquals("notes.txt", MarkdownParser.suggestedFileName("text", "notes"))
        assertEquals("code.cpp", MarkdownParser.suggestedFileName("c++", null))
        val spaced = MarkdownParser.parse("```python title=\"my script.py\"\nprint(1)\n```")
            .filterIsInstance<MarkdownBlock.Code>().single()
        assertEquals("my script.py", spaced.fileName)
        assertEquals("python", spaced.language)
    }

    @Test
    fun downloadNamesAreSanitizedAndMimeTypesMapped() {
        assertEquals("photo.png", sanitizeDownloadFileName("folder/sub/photo.png"))
        assertEquals("report.pdf", sanitizeDownloadFileName("C:\\temp\\report.pdf"))
        assertEquals("badname.txt", sanitizeDownloadFileName("bad:na*me?.txt"))
        assertEquals("download", sanitizeDownloadFileName("   "))
        val longName = "a".repeat(200) + ".kt"
        val safe = sanitizeDownloadFileName(longName)
        assertTrue(safe.length <= 120)
        assertTrue(safe.endsWith(".kt"))

        assertEquals("image/png", mimeTypeForFileName("image.png"))
        assertEquals("audio/mpeg", mimeTypeForFileName("voice.MP3"))
        assertEquals("text/markdown", mimeTypeForFileName("notes.md"))
        assertEquals("application/json", mimeTypeForFileName("data.json"))
        assertEquals("application/octet-stream", mimeTypeForFileName("archive.unknown"))
    }

    @Test
    fun android9SaverAsksForStorageAccessFrameworkDestination() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val saver = AndroidDownloadSaver(context, sdkInt = 28)
        assertEquals(
            DownloadResult.NeedsDestination,
            saver.save("image.png", "image/png", byteArrayOf(1, 2, 3))
        )
    }
}
