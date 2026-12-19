package com.opencodego.chat.data.repo

import android.content.Context
import com.opencodego.chat.R
import com.opencodego.chat.data.api.OpenCodeApi
import com.opencodego.chat.data.model.ApiException
import com.opencodego.chat.data.model.AppJson
import com.opencodego.chat.data.model.MediaKind
import com.opencodego.chat.data.model.MediaModel
import com.opencodego.chat.data.prefs.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Catalog for OpenCode inference media models (image, speech and transcription). Starts with a
 * bundled snapshot so the pickers always work offline; refresh explicitly from a picker to fetch
 * the live `/inference/v1/models` list.
 */
class MediaCatalogRepository(
    context: Context,
    private val api: OpenCodeApi,
    private val settingsStore: SettingsStore
) {
    private val appContext = context.applicationContext
    private val mutex = Mutex()

    private val bundled: List<MediaModel> = loadBundled()

    private val _catalog = MutableStateFlow(
        settingsStore.getCachedMediaCatalog().takeIf { it.isNotEmpty() } ?: bundled
    )
    val catalog: StateFlow<List<MediaModel>> = _catalog.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun findModel(id: String): MediaModel? = _catalog.value.firstOrNull { it.id == id }

    fun modelsOf(kind: MediaKind): List<MediaModel> =
        _catalog.value.filter { it.kind == kind }.let { list ->
            if (kind == MediaKind.IMAGE) list.sortedBy { it.name.lowercase() } else list
        }

    suspend fun refresh(apiKey: String?): Result<List<MediaModel>> = mutex.withLock {
        _refreshing.value = true
        try {
            val models = api.fetchMediaModels(apiKey?.takeIf { it.isNotBlank() })
            if (models.isNotEmpty()) {
                _catalog.value = models
                settingsStore.setCachedMediaCatalog(models)
                _error.value = null
                Result.success(models)
            } else {
                val message = "OpenCode returned no image or speech models."
                _error.value = message
                Result.failure(ApiException(message))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = (e as? ApiException)?.message ?: "Couldn't refresh media models."
            _error.value = message
            Result.failure(e)
        } finally {
            _refreshing.value = false
        }
    }

    private fun loadBundled(): List<MediaModel> = runCatching {
        val raw = appContext.resources.openRawResource(R.raw.fallback_media_models)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        AppJson.decodeFromString<List<MediaModel>>(raw)
    }.getOrElse {
        listOf(
            MediaModel(
                id = "gemini-nano-banana-2.1",
                name = "Nano Banana 2.1",
                kind = MediaKind.IMAGE,
                baseUrl = "https://opencode.ai/inference/google/v1beta",
                outputMimeTypes = listOf("image/png", "image/jpeg"),
                priceLabel = "$30.00 / 1M image tokens",
                supportsImageInput = true,
                maxReferenceImages = 10
            ),
            MediaModel(
                id = "grok-voice-tts-1.0",
                name = "Grok Voice TTS 1.0",
                kind = MediaKind.SPEECH,
                baseUrl = "https://opencode.ai/inference/openai/v1",
                outputMimeTypes = listOf("audio/mpeg", "audio/wav"),
                priceLabel = "$15.00 / 1M chars"
            ),
            MediaModel(
                id = "whisper-large-v3-turbo",
                name = "Whisper Large v3 Turbo",
                kind = MediaKind.TRANSCRIPTION,
                baseUrl = "https://opencode.ai/inference/openai/v1",
                priceLabel = "$0.0002 / min"
            )
        )
    }
}
