package com.opencodego.chat.data.repo

import android.content.Context
import com.opencodego.chat.R
import com.opencodego.chat.data.api.OpenCodeApi
import com.opencodego.chat.data.model.ApiException
import com.opencodego.chat.data.model.AppJson
import com.opencodego.chat.data.model.ModelCatalogKeys
import com.opencodego.chat.data.model.ModelInfo
import com.opencodego.chat.data.prefs.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Keeps the OpenCode Go model catalog fresh. Uses the bundled offline catalog until a network
 * or cached list is available so the UI always has models to show.
 */
class ModelCatalogRepository(
    context: Context,
    private val api: OpenCodeApi,
    private val settingsStore: SettingsStore
) {
    private val appContext = context.applicationContext
    private val mutex = Mutex()

    private val bundled: List<ModelInfo> = loadBundled()

    private val _catalog = MutableStateFlow(
        settingsStore.getCachedCatalog().takeIf { it.isNotEmpty() } ?: bundled
    )
    val catalog: StateFlow<List<ModelInfo>> = _catalog.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun findModel(id: String): ModelInfo? = _catalog.value.firstOrNull { it.id == id }

    suspend fun refresh(apiKey: String?): Result<List<ModelInfo>> = mutex.withLock {
        _refreshing.value = true
        try {
            val models = api.fetchModels(apiKey?.takeIf { it.isNotBlank() })
            if (models.isNotEmpty()) {
                _catalog.value = models
                settingsStore.setCachedCatalog(models)
                _error.value = null
                Result.success(models)
            } else {
                val message = "OpenCode returned no models."
                _error.value = message
                Result.failure(ApiException(message))
            }
        } catch (e: Exception) {
            val message = (e as? ApiException)?.message ?: "Couldn't refresh models."
            _error.value = message
            Result.failure(e)
        } finally {
            _refreshing.value = false
        }
    }

    private fun loadBundled(): List<ModelInfo> = runCatching {
        val raw = appContext.resources.openRawResource(R.raw.fallback_models)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        AppJson.decodeFromString<List<ModelInfo>>(raw)
    }.getOrElse {
        listOf(
            ModelInfo(
                id = ModelCatalogKeys.DEFAULT_MODEL_ID,
                name = "DeepSeek V4.1 Flash 1214",
                protocol = com.opencodego.chat.data.model.ApiProtocol.CHAT_COMPLETIONS,
                baseUrl = "${ModelCatalogKeys.GO_ROOT}/openai/v1",
                supportsImages = true,
                supportsReasoning = true,
                contextWindow = 1_000_000,
                featured = true,
                goMonthlyLimit = 100.0
            )
        )
    }
}
