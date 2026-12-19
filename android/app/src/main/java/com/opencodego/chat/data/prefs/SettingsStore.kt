package com.opencodego.chat.data.prefs

import android.content.Context
import android.content.SharedPreferences
import com.opencodego.chat.data.model.AppJson
import com.opencodego.chat.data.model.ImageGenerationOptions
import com.opencodego.chat.data.model.MediaCatalogKeys
import com.opencodego.chat.data.model.MediaModel
import com.opencodego.chat.data.model.ModelCatalogKeys
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val systemPrompt: String = "",
    val defaultModelId: String = ModelCatalogKeys.DEFAULT_MODEL_ID,
    val defaultImageModelId: String = MediaCatalogKeys.DEFAULT_IMAGE_MODEL_ID,
    val imageOptions: ImageGenerationOptions = ImageGenerationOptions(),
    val speechModelId: String = MediaCatalogKeys.DEFAULT_SPEECH_MODEL_ID,
    val speechVoice: String = MediaCatalogKeys.DEFAULT_SPEECH_VOICE,
    val transcriptionModelId: String = MediaCatalogKeys.DEFAULT_TRANSCRIPTION_MODEL_ID
)

class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("opencode_chat_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings = AppSettings(
        themeMode = runCatching {
            ThemeMode.valueOf(prefs.getString(KEY_THEME, ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM),
        systemPrompt = prefs.getString(KEY_SYSTEM_PROMPT, "") ?: "",
        defaultModelId = prefs.getString(KEY_DEFAULT_MODEL, ModelCatalogKeys.DEFAULT_MODEL_ID)
            ?: ModelCatalogKeys.DEFAULT_MODEL_ID,
        defaultImageModelId = prefs.getString(KEY_DEFAULT_IMAGE_MODEL, MediaCatalogKeys.DEFAULT_IMAGE_MODEL_ID)
            ?: MediaCatalogKeys.DEFAULT_IMAGE_MODEL_ID,
        imageOptions = ImageGenerationOptions(
            aspectRatio = prefs.getString(KEY_IMAGE_ASPECT, "1:1") ?: "1:1",
            size = prefs.getString(KEY_IMAGE_SIZE, "1K") ?: "1K",
            quality = prefs.getString(KEY_IMAGE_QUALITY, "auto") ?: "auto"
        ),
        speechModelId = prefs.getString(KEY_SPEECH_MODEL, MediaCatalogKeys.DEFAULT_SPEECH_MODEL_ID)
            ?: MediaCatalogKeys.DEFAULT_SPEECH_MODEL_ID,
        speechVoice = prefs.getString(KEY_SPEECH_VOICE, MediaCatalogKeys.DEFAULT_SPEECH_VOICE)
            ?: MediaCatalogKeys.DEFAULT_SPEECH_VOICE,
        transcriptionModelId = prefs.getString(
            KEY_TRANSCRIPTION_MODEL,
            MediaCatalogKeys.DEFAULT_TRANSCRIPTION_MODEL_ID
        ) ?: MediaCatalogKeys.DEFAULT_TRANSCRIPTION_MODEL_ID
    )

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.name).apply()
        _settings.value = _settings.value.copy(themeMode = mode)
    }

    fun setSystemPrompt(prompt: String) {
        prefs.edit().putString(KEY_SYSTEM_PROMPT, prompt).apply()
        _settings.value = _settings.value.copy(systemPrompt = prompt)
    }

    fun setDefaultModelId(modelId: String) {
        prefs.edit().putString(KEY_DEFAULT_MODEL, modelId).apply()
        _settings.value = _settings.value.copy(defaultModelId = modelId)
    }

    fun setDefaultImageModelId(modelId: String) {
        prefs.edit().putString(KEY_DEFAULT_IMAGE_MODEL, modelId).apply()
        _settings.value = _settings.value.copy(defaultImageModelId = modelId)
    }

    fun setImageOptions(options: ImageGenerationOptions) {
        prefs.edit()
            .putString(KEY_IMAGE_ASPECT, options.aspectRatio)
            .putString(KEY_IMAGE_SIZE, options.size)
            .putString(KEY_IMAGE_QUALITY, options.quality)
            .apply()
        _settings.value = _settings.value.copy(imageOptions = options)
    }

    fun setSpeechSettings(modelId: String, voice: String) {
        prefs.edit()
            .putString(KEY_SPEECH_MODEL, modelId)
            .putString(KEY_SPEECH_VOICE, voice)
            .apply()
        _settings.value = _settings.value.copy(speechModelId = modelId, speechVoice = voice)
    }

    fun setTranscriptionModelId(modelId: String) {
        prefs.edit().putString(KEY_TRANSCRIPTION_MODEL, modelId).apply()
        _settings.value = _settings.value.copy(transcriptionModelId = modelId)
    }

    fun getCachedCatalog(): List<com.opencodego.chat.data.model.ModelInfo> {
        val raw = prefs.getString(KEY_CATALOG_CACHE, null) ?: return emptyList()
        return runCatching {
            AppJson.decodeFromString<List<com.opencodego.chat.data.model.ModelInfo>>(raw)
        }.getOrDefault(emptyList())
    }

    fun setCachedCatalog(catalog: List<com.opencodego.chat.data.model.ModelInfo>) {
        prefs.edit().putString(KEY_CATALOG_CACHE, AppJson.encodeToString(catalog)).apply()
    }

    fun getCachedMediaCatalog(): List<MediaModel> {
        val raw = prefs.getString(KEY_MEDIA_CATALOG_CACHE, null) ?: return emptyList()
        return runCatching {
            AppJson.decodeFromString<List<MediaModel>>(raw)
        }.getOrDefault(emptyList())
    }

    fun setCachedMediaCatalog(catalog: List<MediaModel>) {
        prefs.edit().putString(KEY_MEDIA_CATALOG_CACHE, AppJson.encodeToString(catalog)).apply()
    }

    companion object {
        const val KEY_THEME = "theme_mode"
        const val KEY_SYSTEM_PROMPT = "system_prompt"
        const val KEY_DEFAULT_MODEL = "default_model_id"
        const val KEY_CATALOG_CACHE = "model_catalog_cache"
        const val KEY_DEFAULT_IMAGE_MODEL = "default_image_model_id"
        const val KEY_IMAGE_ASPECT = "image_aspect_ratio"
        const val KEY_IMAGE_SIZE = "image_size"
        const val KEY_IMAGE_QUALITY = "image_quality"
        const val KEY_SPEECH_MODEL = "speech_model_id"
        const val KEY_SPEECH_VOICE = "speech_voice"
        const val KEY_TRANSCRIPTION_MODEL = "transcription_model_id"
        const val KEY_MEDIA_CATALOG_CACHE = "media_catalog_cache"
    }
}
