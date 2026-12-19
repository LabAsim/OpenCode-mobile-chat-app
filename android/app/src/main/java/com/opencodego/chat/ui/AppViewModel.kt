package com.opencodego.chat.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.opencodego.chat.AppContainer
import com.opencodego.chat.data.files.DownloadResult
import com.opencodego.chat.data.files.mimeTypeForFileName
import com.opencodego.chat.data.files.sanitizeDownloadFileName
import com.opencodego.chat.data.local.ConversationEntity
import com.opencodego.chat.data.local.MessageEntity
import com.opencodego.chat.data.local.MessageRole
import com.opencodego.chat.data.local.MessageStatus
import com.opencodego.chat.data.model.ApiException
import com.opencodego.chat.data.model.ApiProtocol
import com.opencodego.chat.data.model.Attachment
import com.opencodego.chat.data.model.AttachmentKind
import com.opencodego.chat.data.model.ImageGenerationOptions
import com.opencodego.chat.data.model.ImageGenerationResult
import com.opencodego.chat.data.model.ImageReference
import com.opencodego.chat.data.model.MediaCatalogKeys
import com.opencodego.chat.data.model.MediaKind
import com.opencodego.chat.data.model.MediaModel
import com.opencodego.chat.data.model.ModelCatalogKeys
import com.opencodego.chat.data.model.ModelInfo
import com.opencodego.chat.data.model.SpeechFormat
import com.opencodego.chat.data.model.StreamEvent
import com.opencodego.chat.data.model.UsageMeters
import com.opencodego.chat.data.model.UsageStats
import com.opencodego.chat.data.model.UserFacingException
import com.opencodego.chat.data.model.normalizedFor
import com.opencodego.chat.data.prefs.AppSettings
import com.opencodego.chat.data.prefs.SecureKeyStore
import com.opencodego.chat.data.prefs.ThemeMode
import com.opencodego.chat.data.repo.PromptBuilder
import com.opencodego.chat.data.repo.makeConversationTitle
import com.opencodego.chat.data.speech.SpeechText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class ComposerMode { CHAT, IMAGE }

data class ImageGenerationState(
    val conversationId: String,
    val assistantMessageId: String,
    val modelId: String,
    val prompt: String = "",
    val startedAt: Long
)

sealed interface SpeechUiState {
    data object Idle : SpeechUiState

    data class Loading(
        val messageId: String,
        val modelName: String,
        val voice: String,
        val startedAt: Long
    ) : SpeechUiState

    data class Active(
        val messageId: String,
        val modelName: String,
        val voice: String,
        val audioFile: File,
        val fileName: String,
        val mimeType: String,
        val durationMs: Int = 0,
        val positionMs: Int = 0,
        val isPlaying: Boolean = true
    ) : SpeechUiState
}

sealed interface DictationState {
    data object Idle : DictationState
    data class Recording(val startedAt: Long, val elapsedMs: Long = 0L) : DictationState
    data object Transcribing : DictationState
}

data class StreamingState(
    val conversationId: String,
    val messageId: String,
    val modelId: String,
    val content: String = "",
    val reasoning: String = "",
    val startedAt: Long
)

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object Checking : ConnectionState
    data object Connected : ConnectionState
    data class Error(val message: String) : ConnectionState
}

sealed interface UsageUiState {
    data object Idle : UsageUiState
    data object Loading : UsageUiState
    data class Success(val usage: UsageMeters) : UsageUiState
    data class Error(val message: String) : UsageUiState
}

sealed interface AppEvent {
    data class ShowSnackbar(val message: String) : AppEvent
    data object OpenSettings : AppEvent
    data class RequestSaveLocation(val fileName: String, val mimeType: String) : AppEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(private val container: AppContainer) : ViewModel() {
    private val dao = container.dao
    private val db = container.db
    private val settingsStore = container.settingsStore
    private val secureKeyStore = container.secureKeyStore
    private val attachmentStore = container.attachmentStore
    private val catalogRepository = container.catalogRepository
    private val mediaCatalogRepository = container.mediaCatalogRepository
    private val chatRepository = container.chatRepository
    private val api = container.api
    private val audioPlayer = container.audioPlayer
    private val audioRecorder = container.audioRecorder
    private val downloadSaver = container.downloadSaver
    private val appContext = container.appContext
    private val speechDir = File(appContext.cacheDir, "speech").apply { mkdirs() }

    // Settings and connection ------------------------------------------------
    val settings: StateFlow<AppSettings> = settingsStore.settings
    val apiKey: StateFlow<String> = secureKeyStore.apiKey
    val catalog: StateFlow<List<ModelInfo>> = catalogRepository.catalog
    val catalogRefreshing: StateFlow<Boolean> = catalogRepository.refreshing
    val catalogError: StateFlow<String?> = catalogRepository.error
    val mediaCatalog: StateFlow<List<MediaModel>> = mediaCatalogRepository.catalog
    val mediaCatalogRefreshing: StateFlow<Boolean> = mediaCatalogRepository.refreshing
    val mediaCatalogError: StateFlow<String?> = mediaCatalogRepository.error

    private val _connectionState = MutableStateFlow<ConnectionState>(
        if (secureKeyStore.hasKey) ConnectionState.Checking else ConnectionState.Disconnected
    )
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _usageState = MutableStateFlow<UsageUiState>(UsageUiState.Idle)
    val usageState: StateFlow<UsageUiState> = _usageState.asStateFlow()

    // Conversations and messages --------------------------------------------
    val conversations: StateFlow<List<ConversationEntity>> = dao.observeConversations()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _selectedConversationId = MutableStateFlow<String?>(null)
    val selectedConversationId: StateFlow<String?> = _selectedConversationId.asStateFlow()

    val selectedConversation: StateFlow<ConversationEntity?> = combine(
        conversations, _selectedConversationId
    ) { all, id ->
        if (id == null) null else all.firstOrNull { it.id == id }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val messages: StateFlow<List<MessageEntity>> = _selectedConversationId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else dao.observeMessages(id)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // Composer and streaming ------------------------------------------------
    private val _draftModelId = MutableStateFlow(initialDraftModel())
    val draftModelId: StateFlow<String> = _draftModelId.asStateFlow()

    private val _draftInput = MutableStateFlow("")
    val draftInput: StateFlow<String> = _draftInput.asStateFlow()

    private val _draftAttachments = MutableStateFlow<List<Attachment>>(emptyList())
    val draftAttachments: StateFlow<List<Attachment>> = _draftAttachments.asStateFlow()

    private val _isImportingAttachments = MutableStateFlow(false)
    val isImportingAttachments: StateFlow<Boolean> = _isImportingAttachments.asStateFlow()

    private val _streaming = MutableStateFlow<StreamingState?>(null)
    val streaming: StateFlow<StreamingState?> = _streaming.asStateFlow()

    private val _composerMode = MutableStateFlow(ComposerMode.CHAT)
    val composerMode: StateFlow<ComposerMode> = _composerMode.asStateFlow()

    private val _imageGeneration = MutableStateFlow<ImageGenerationState?>(null)
    val imageGeneration: StateFlow<ImageGenerationState?> = _imageGeneration.asStateFlow()

    private val _speechState = MutableStateFlow<SpeechUiState>(SpeechUiState.Idle)
    val speechState: StateFlow<SpeechUiState> = _speechState.asStateFlow()

    private val _dictationState = MutableStateFlow<DictationState>(DictationState.Idle)
    val dictationState: StateFlow<DictationState> = _dictationState.asStateFlow()

    private val eventChannel = Channel<AppEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    private var generationJob: Job? = null
    private var importJob: Job? = null
    private var connectionJob: Job? = null
    private var speechJob: Job? = null
    private var speechPollJob: Job? = null
    private var dictationJob: Job? = null
    private var dictationTimerJob: Job? = null
    private var pendingDownload: PendingDownload? = null
    private var draftEpoch = 0
    private var streamingEpoch = 0
    private var dictationEpoch = 0
    private var dictationStarting = false

    private data class PendingDownload(
        val fileName: String,
        val mimeType: String,
        val bytes: ByteArray
    )

    init {
        connectionJob = viewModelScope.launch {
            if (secureKeyStore.hasKey) {
                _connectionState.value = ConnectionState.Checking
                checkConnectionInternal(showSnackbarOnFailure = false)
            } else {
                catalogRepository.refresh(null)
            }
        }
    }

    private fun initialDraftModel(): String {
        val list = catalogRepository.catalog.value
        val preferred = settingsStore.settings.value.defaultModelId
        return if (list.any { it.id == preferred }) preferred
        else (list.firstOrNull { it.featured } ?: list.firstOrNull())?.id ?: preferred
    }

    // ------------------------------------------------------------- Connection

    fun saveApiKey(rawKey: String) {
        val cleaned = SecureKeyStore.cleanKey(rawKey)
        if (cleaned.isBlank()) {
            eventChannel.trySend(AppEvent.ShowSnackbar("Enter an OpenCode Go API key first."))
            return
        }
        secureKeyStore.save(cleaned)
        eventChannel.trySend(AppEvent.ShowSnackbar("API key saved. Checking your connection…"))
        launchConnectionCheck(showSnackbarOnFailure = true)
    }

    fun removeApiKey() {
        connectionJob?.cancel()
        connectionJob = null
        secureKeyStore.clear()
        _connectionState.value = ConnectionState.Disconnected
        _usageState.value = UsageUiState.Idle
        eventChannel.trySend(AppEvent.ShowSnackbar("API key removed from this device."))
        viewModelScope.launch { catalogRepository.refresh(null) }
    }

    fun checkConnection(showSnackbarOnFailure: Boolean = false) {
        launchConnectionCheck(showSnackbarOnFailure)
    }

    private fun launchConnectionCheck(showSnackbarOnFailure: Boolean) {
        connectionJob?.cancel()
        connectionJob = viewModelScope.launch {
            checkConnectionInternal(showSnackbarOnFailure)
        }
    }

    private suspend fun checkConnectionInternal(showSnackbarOnFailure: Boolean) {
        val key = secureKeyStore.apiKey.value
        if (key.isBlank()) {
            _connectionState.value = ConnectionState.Disconnected
            _usageState.value = UsageUiState.Idle
            return
        }
        _connectionState.value = ConnectionState.Checking
        _usageState.value = UsageUiState.Loading
        try {
            val usage = api.fetchUsage(key)
            if (secureKeyStore.apiKey.value != key) return
            _usageState.value = UsageUiState.Success(usage.usage)
            _connectionState.value = ConnectionState.Connected
            catalogRepository.refresh(key)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (secureKeyStore.apiKey.value != key) return
            val message = (e as? ApiException)?.message ?: "Couldn't verify your connection."
            _connectionState.value = ConnectionState.Error(message)
            _usageState.value = UsageUiState.Error(message)
            if (showSnackbarOnFailure) {
                eventChannel.trySend(AppEvent.ShowSnackbar(message))
            }
            // Keep the model catalog populated even if the key can't be verified.
            catalogRepository.refresh(null)
        }
    }

    fun refreshCatalog() {
        viewModelScope.launch {
            catalogRepository.refresh(secureKeyStore.apiKey.value.takeIf { it.isNotBlank() })
        }
    }

    fun showMessage(message: String) {
        eventChannel.trySend(AppEvent.ShowSnackbar(message))
    }

    // --------------------------------------------------------------- Settings

    fun setThemeMode(mode: ThemeMode) {
        settingsStore.setThemeMode(mode)
    }

    fun updateSystemPrompt(prompt: String) {
        settingsStore.setSystemPrompt(prompt.trim())
        eventChannel.trySend(AppEvent.ShowSnackbar("Custom instructions saved."))
    }

    fun setDefaultModel(modelId: String) {
        if (catalogRepository.findModel(modelId) == null) return
        _draftModelId.value = modelId
        settingsStore.setDefaultModelId(modelId)
    }

    /** Selects the model for the open conversation (if any) and remembers it as the default. */
    fun selectModel(modelId: String) {
        val model = catalogRepository.findModel(modelId) ?: return
        _draftModelId.value = model.id
        settingsStore.setDefaultModelId(model.id)
        val conversationId = _selectedConversationId.value
        if (conversationId != null) {
            viewModelScope.launch {
                dao.setConversationModel(conversationId, model.id)
            }
        }
    }

    // ------------------------------------------------------- Image & speech settings

    fun refreshMediaCatalog() {
        viewModelScope.launch {
            mediaCatalogRepository.refresh(secureKeyStore.apiKey.value.takeIf { it.isNotBlank() })
        }
    }

    fun selectImageModel(modelId: String) {
        val model = mediaCatalogRepository.findModel(modelId) ?: return
        if (model.kind != MediaKind.IMAGE) return
        settingsStore.setDefaultImageModelId(model.id)
        val current = settingsStore.settings.value.imageOptions
        val normalized = current.normalizedFor(model)
        if (normalized != current) settingsStore.setImageOptions(normalized)
    }

    fun setImageOptions(options: ImageGenerationOptions) {
        val model = currentImageModel()
        settingsStore.setImageOptions(options.normalizedFor(model))
    }

    fun setSpeechSettings(modelId: String, voice: String) {
        val model = mediaCatalogRepository.findModel(modelId)?.takeIf { it.kind == MediaKind.SPEECH }
            ?: currentSpeechModel()
        val resolvedVoice = model.resolveVoice(voice)
        settingsStore.setSpeechSettings(model.id, resolvedVoice)
        eventChannel.trySend(AppEvent.ShowSnackbar("Read-aloud voice saved."))
    }

    fun setTranscriptionModel(modelId: String) {
        val model = mediaCatalogRepository.findModel(modelId) ?: return
        if (model.kind != MediaKind.TRANSCRIPTION) return
        settingsStore.setTranscriptionModelId(model.id)
    }

    // -------------------------------------------------------- Navigation

    fun newChat() {
        viewModelScope.launch {
            cancelGenerationAndWait()
            closeSpeech()
            _selectedConversationId.value = null
            discardDraft()
        }
    }

    fun openConversation(conversationId: String) {
        if (_selectedConversationId.value == conversationId) return
        viewModelScope.launch {
            cancelGenerationAndWait()
            closeSpeech()
            if (dao.getConversation(conversationId) == null) {
                eventChannel.trySend(AppEvent.ShowSnackbar("That conversation no longer exists."))
                return@launch
            }
            _selectedConversationId.value = conversationId
            discardDraft()
        }
    }

    fun renameConversation(conversationId: String, newTitle: String) {
        val title = newTitle.trim().replace(Regex("\\s+"), " ").take(80).ifEmpty { "Untitled chat" }
        viewModelScope.launch { dao.renameConversation(conversationId, title) }
    }

    fun togglePinned(conversationId: String, pinned: Boolean) {
        viewModelScope.launch { dao.setPinned(conversationId, pinned) }
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            if (streaming.value?.conversationId == conversationId ||
                imageGeneration.value?.conversationId == conversationId ||
                _selectedConversationId.value == conversationId
            ) {
                cancelGenerationAndWait()
            }
            val speechMessageId = when (val speech = _speechState.value) {
                is SpeechUiState.Active -> speech.messageId
                is SpeechUiState.Loading -> speech.messageId
                SpeechUiState.Idle -> null
            }
            if (speechMessageId != null && dao.getMessage(speechMessageId)?.conversationId == conversationId) {
                closeSpeech()
            }
            chatRepository.deleteConversation(conversationId)
            if (_selectedConversationId.value == conversationId) {
                _selectedConversationId.value = null
                discardDraft()
            }
            eventChannel.trySend(AppEvent.ShowSnackbar("Conversation deleted."))
        }
    }

    fun clearAllConversations() {
        viewModelScope.launch {
            cancelGenerationAndWait()
            closeSpeech()
            chatRepository.deleteAllConversations()
            _selectedConversationId.value = null
            discardDraft()
            withContext(Dispatchers.IO) {
                speechDir.listFiles()?.forEach { runCatching { it.delete() } }
            }
            eventChannel.trySend(AppEvent.ShowSnackbar("All conversations cleared."))
        }
    }

    // ---------------------------------------------------------------- Composer

    fun setComposerMode(mode: ComposerMode) {
        if (_composerMode.value == mode) return
        _composerMode.value = mode
        if (mode == ComposerMode.IMAGE) {
            val removed = _draftAttachments.value.filter { it.kind != AttachmentKind.IMAGE }
            if (removed.isNotEmpty()) {
                val removedIds = removed.map { it.id }.toSet()
                _draftAttachments.value = _draftAttachments.value.filterNot { it.id in removedIds }
                viewModelScope.launch(Dispatchers.IO) { attachmentStore.deleteFiles(removed) }
            }
        }
    }

    fun updateDraftInput(text: String) {
        _draftInput.value = text
    }

    private fun maxDraftAttachments(): Int =
        if (_composerMode.value == ComposerMode.IMAGE) MAX_IMAGE_REFERENCE_ATTACHMENTS
        else PromptBuilder.MAX_ATTACHMENTS

    fun removeDraftAttachment(attachmentId: String) {
        val attachment = _draftAttachments.value.firstOrNull { it.id == attachmentId } ?: return
        _draftAttachments.value = _draftAttachments.value.filterNot { it.id == attachmentId }
        viewModelScope.launch(Dispatchers.IO) {
            attachmentStore.deleteFiles(listOf(attachment))
        }
    }

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val epoch = draftEpoch
        importJob?.cancel()
        importJob = viewModelScope.launch {
            _isImportingAttachments.value = true
            val errors = mutableListOf<String>()
            val maxItems = maxDraftAttachments()
            try {
                for (uri in uris) {
                    if (_draftAttachments.value.size >= maxItems) {
                        errors += if (_composerMode.value == ComposerMode.IMAGE) {
                            "You can attach up to $maxItems reference images."
                        } else {
                            "You can attach up to ${PromptBuilder.MAX_ATTACHMENTS} files per message."
                        }
                        break
                    }
                    try {
                        val attachment = attachmentStore.importFromUri(uri)
                        if (epoch != draftEpoch) {
                            attachmentStore.deleteFiles(listOf(attachment))
                            break
                        }
                        _draftAttachments.value = _draftAttachments.value + attachment
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errors += (e as? UserFacingException)?.message ?: "Couldn't attach that file."
                    }
                }
            } finally {
                if (epoch == draftEpoch) {
                    _isImportingAttachments.value = false
                }
            }
            if (errors.isNotEmpty() && epoch == draftEpoch) {
                eventChannel.trySend(AppEvent.ShowSnackbar(errors.distinct().joinToString("\n")))
            }
        }
    }

    fun importCameraPhoto(tempFile: File) {
        val epoch = draftEpoch
        if (_draftAttachments.value.size >= maxDraftAttachments()) {
            tempFile.delete()
            eventChannel.trySend(
                AppEvent.ShowSnackbar(
                    if (_composerMode.value == ComposerMode.IMAGE) {
                        "You can attach up to $MAX_IMAGE_REFERENCE_ATTACHMENTS reference images."
                    } else {
                        "You can attach up to ${PromptBuilder.MAX_ATTACHMENTS} files per message."
                    }
                )
            )
            return
        }
        viewModelScope.launch {
            _isImportingAttachments.value = true
            try {
                val attachment = attachmentStore.importCameraPhoto(tempFile)
                if (epoch != draftEpoch) {
                    attachmentStore.deleteFiles(listOf(attachment))
                } else {
                    _draftAttachments.value = _draftAttachments.value + attachment
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (epoch == draftEpoch) {
                    eventChannel.trySend(
                        AppEvent.ShowSnackbar(
                            (e as? UserFacingException)?.message ?: "Couldn't add that photo."
                        )
                    )
                }
            } finally {
                tempFile.delete()
                if (epoch == draftEpoch) {
                    _isImportingAttachments.value = false
                }
            }
        }
    }

    private fun discardDraft() {
        _draftInput.value = ""
        val removed = _draftAttachments.value
        _draftAttachments.value = emptyList()
        draftEpoch++
        importJob?.cancel()
        importJob = null
        _isImportingAttachments.value = false
        cancelDictation()
        if (removed.isNotEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                attachmentStore.deleteFiles(removed)
            }
        }
    }

    // ------------------------------------------------------------- Send / retry

    fun sendMessage() {
        if (generationJob?.isActive == true) return
        if (_dictationState.value is DictationState.Transcribing) {
            eventChannel.trySend(AppEvent.ShowSnackbar("Your recording is still being transcribed. One moment…"))
            return
        }
        if (_isImportingAttachments.value) {
            eventChannel.trySend(AppEvent.ShowSnackbar("Attachments are still being added. One moment…"))
            return
        }
        if (_composerMode.value == ComposerMode.IMAGE) {
            sendImageMessage()
            return
        }
        val text = _draftInput.value.trim()
        val attachments = _draftAttachments.value.toList()
        if (text.isEmpty() && attachments.isEmpty()) return

        if (secureKeyStore.apiKey.value.isBlank()) {
            eventChannel.trySend(AppEvent.ShowSnackbar("Add your OpenCode Go API key to start chatting."))
            eventChannel.trySend(AppEvent.OpenSettings)
            return
        }
        val model = currentComposerModel()
        if (!validateAttachmentsForModel(attachments, model)) return

        // Consume the composer immediately so new typing isn't overwritten.
        _draftInput.value = ""
        _draftAttachments.value = emptyList()
        draftEpoch++

        generationJob = viewModelScope.launch {
            var userMessageSaved = false
            try {
                val now = System.currentTimeMillis()
                val existing = _selectedConversationId.value?.let { dao.getConversation(it) }
                val conversationId: String
                if (existing == null) {
                    conversationId = UUID.randomUUID().toString()
                    val conversation = ConversationEntity(
                        id = conversationId,
                        title = makeConversationTitle(text, attachments),
                        modelId = model.id,
                        createdAt = now,
                        updatedAt = now
                    )
                    db.withTransaction {
                        dao.upsertConversation(conversation)
                        val message = MessageEntity(
                            id = UUID.randomUUID().toString(),
                            conversationId = conversationId,
                            position = 0,
                            role = MessageRole.USER,
                            content = text,
                            attachments = attachments,
                            createdAt = now
                        )
                        dao.upsertMessage(message)
                    }
                    _selectedConversationId.value = conversationId
                } else {
                    conversationId = existing.id
                    db.withTransaction {
                        dao.updateConversationForSend(conversationId, model.id, now)
                        val position = (dao.maxPosition(conversationId) ?: -1) + 1
                        val message = MessageEntity(
                            id = UUID.randomUUID().toString(),
                            conversationId = conversationId,
                            position = position,
                            role = MessageRole.USER,
                            content = text,
                            attachments = attachments,
                            createdAt = now
                        )
                        dao.upsertMessage(message)
                    }
                }
                userMessageSaved = true
                val history = dao.getMessages(conversationId)
                generateAssistantReply(conversationId, model, history)
            } catch (e: CancellationException) {
                if (!userMessageSaved) {
                    // Cancelled before anything was stored (for example by quickly starting a new chat).
                    // Restore the draft; a caller such as newChat() will clear and clean it up afterward.
                    if (_draftInput.value.isBlank()) _draftInput.value = text
                    if (_draftAttachments.value.isEmpty()) _draftAttachments.value = attachments
                }
                throw e
            } catch (e: Exception) {
                if (!userMessageSaved) {
                    // Restore the draft if the message could not be stored.
                    if (_draftInput.value.isBlank()) _draftInput.value = text
                    if (_draftAttachments.value.isEmpty()) _draftAttachments.value = attachments
                    eventChannel.trySend(
                        AppEvent.ShowSnackbar(
                            (e as? UserFacingException)?.message ?: "Couldn't send your message. Please try again."
                        )
                    )
                }
            }
        }
    }

    private fun sendImageMessage() {
        val prompt = _draftInput.value.trim()
        val references = _draftAttachments.value.toList()
        if (prompt.isEmpty()) {
            eventChannel.trySend(AppEvent.ShowSnackbar("Describe the image you want to create."))
            return
        }
        if (references.any { it.kind != AttachmentKind.IMAGE }) {
            eventChannel.trySend(
                AppEvent.ShowSnackbar("Image generation only accepts photos as references. Remove other files first.")
            )
            return
        }
        if (secureKeyStore.apiKey.value.isBlank()) {
            eventChannel.trySend(AppEvent.ShowSnackbar("Add your OpenCode API key to generate images."))
            eventChannel.trySend(AppEvent.OpenSettings)
            return
        }
        val imageModel = currentImageModel()
        if (!validateImageReferences(references, imageModel)) return

        // Consume the composer immediately so new typing isn't overwritten.
        _draftInput.value = ""
        _draftAttachments.value = emptyList()
        draftEpoch++

        generationJob = viewModelScope.launch {
            var userMessageSaved = false
            try {
                val now = System.currentTimeMillis()
                val chatModel = currentComposerModel()
                val existing = _selectedConversationId.value?.let { dao.getConversation(it) }
                val conversationId: String
                if (existing == null) {
                    conversationId = UUID.randomUUID().toString()
                    val conversation = ConversationEntity(
                        id = conversationId,
                        title = makeConversationTitle(prompt, references),
                        modelId = chatModel.id,
                        createdAt = now,
                        updatedAt = now
                    )
                    db.withTransaction {
                        dao.upsertConversation(conversation)
                        dao.upsertMessage(
                            MessageEntity(
                                id = UUID.randomUUID().toString(),
                                conversationId = conversationId,
                                position = 0,
                                role = MessageRole.USER,
                                content = prompt,
                                attachments = references,
                                createdAt = now
                            )
                        )
                    }
                    _selectedConversationId.value = conversationId
                } else {
                    conversationId = existing.id
                    db.withTransaction {
                        dao.updateConversationForSend(conversationId, chatModel.id, now)
                        val position = (dao.maxPosition(conversationId) ?: -1) + 1
                        dao.upsertMessage(
                            MessageEntity(
                                id = UUID.randomUUID().toString(),
                                conversationId = conversationId,
                                position = position,
                                role = MessageRole.USER,
                                content = prompt,
                                attachments = references,
                                createdAt = now
                            )
                        )
                    }
                }
                userMessageSaved = true
                generateImageAssistant(conversationId, imageModel, prompt, references)
            } catch (e: CancellationException) {
                if (!userMessageSaved) {
                    if (_draftInput.value.isBlank()) _draftInput.value = prompt
                    if (_draftAttachments.value.isEmpty()) _draftAttachments.value = references
                }
                throw e
            } catch (e: Exception) {
                if (!userMessageSaved) {
                    if (_draftInput.value.isBlank()) _draftInput.value = prompt
                    if (_draftAttachments.value.isEmpty()) _draftAttachments.value = references
                    eventChannel.trySend(
                        AppEvent.ShowSnackbar(
                            (e as? UserFacingException)?.message
                                ?: "Couldn't send your image request. Please try again."
                        )
                    )
                }
            }
        }
    }

    private fun validateImageReferences(references: List<Attachment>, model: MediaModel): Boolean {
        if (references.isEmpty()) return true
        if (!model.supportsImageReferences) {
            eventChannel.trySend(
                AppEvent.ShowSnackbar(
                    "${model.name} can't use reference images. Remove them or choose another image model."
                )
            )
            return false
        }
        if (references.size > model.maxReferenceImages) {
            eventChannel.trySend(
                AppEvent.ShowSnackbar("${model.name} accepts up to ${model.maxReferenceImages} reference images.")
            )
            return false
        }
        return true
    }

    /** Regenerates the trailing assistant reply, or answers a trailing user message. */
    fun regenerateLast() {
        if (generationJob?.isActive == true) return
        val conversationId = _selectedConversationId.value ?: return
        generationJob = viewModelScope.launch {
            try {
                val conversation = dao.getConversation(conversationId) ?: return@launch
                val model = modelForConversation(conversation)
                val allMessages = dao.getMessages(conversationId)
                if (allMessages.isEmpty()) return@launch
                val last = allMessages.last()
                val targetUser = if (last.role == MessageRole.ASSISTANT) {
                    allMessages.dropLast(1).lastOrNull { it.role == MessageRole.USER } ?: return@launch
                } else {
                    last
                }

                // Generated-image replies are regenerated with the same image model.
                val lastImageModel = if (last.role == MessageRole.ASSISTANT) {
                    last.modelId?.let { mediaCatalogRepository.findModel(it) }
                        ?.takeIf { it.kind == MediaKind.IMAGE }
                } else {
                    null
                }
                if (lastImageModel != null && last.role == MessageRole.ASSISTANT) {
                    if (targetUser.content.isBlank()) return@launch
                    if (!validateImageReferences(targetUser.attachments, lastImageModel)) return@launch
                    dao.deleteMessage(last.id)
                    generateImageAssistant(
                        conversationId = conversationId,
                        model = lastImageModel,
                        prompt = targetUser.content,
                        references = targetUser.attachments
                    )
                    return@launch
                }
                if (last.role == MessageRole.USER && _composerMode.value == ComposerMode.IMAGE) {
                    val imageModel = currentImageModel()
                    if (last.content.isBlank()) return@launch
                    if (!validateImageReferences(last.attachments, imageModel)) return@launch
                    generateImageAssistant(conversationId, imageModel, last.content.trim(), last.attachments)
                    return@launch
                }

                if (!validateAttachmentsForModel(targetUser.attachments, model)) return@launch

                val history: List<MessageEntity>
                if (last.role == MessageRole.ASSISTANT) {
                    dao.deleteMessage(last.id)
                    history = allMessages.dropLast(1)
                } else {
                    history = allMessages
                }
                generateAssistantReply(conversationId, model, history)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                eventChannel.trySend(AppEvent.ShowSnackbar("Couldn't regenerate that reply. Please try again."))
            }
        }
    }

    fun stopGeneration() {
        generationJob?.cancel()
    }

    fun forkFromMessage(messageId: String) {
        val sourceId = _selectedConversationId.value ?: return
        viewModelScope.launch {
            cancelGenerationAndWait()
            val result = try {
                chatRepository.forkConversation(sourceId, messageId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (result == null) {
                eventChannel.trySend(AppEvent.ShowSnackbar("Couldn't fork from that message."))
                return@launch
            }
            discardDraft()
            _selectedConversationId.value = result.conversationId
            if (result.endsWithUserMessage) {
                eventChannel.trySend(
                    AppEvent.ShowSnackbar("Forked into a new chat. Generating a fresh reply…")
                )
                generationJob = viewModelScope.launch {
                    generateFromExistingConversation(result.conversationId)
                }
            } else {
                eventChannel.trySend(AppEvent.ShowSnackbar("Forked into a new chat."))
            }
        }
    }

    private suspend fun generateFromExistingConversation(conversationId: String) {
        try {
            val conversation = dao.getConversation(conversationId) ?: return
            val model = modelForConversation(conversation)
            val messages = dao.getMessages(conversationId)
            val lastUser = messages.lastOrNull { it.role == MessageRole.USER } ?: return
            if (!validateAttachmentsForModel(lastUser.attachments, model)) return
            generateAssistantReply(conversationId, model, messages)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            eventChannel.trySend(AppEvent.ShowSnackbar("Couldn't generate a reply. Tap Regenerate to retry."))
        }
    }

    // -------------------------------------------------- Image reply generation

    private suspend fun generateImageAssistant(
        conversationId: String,
        model: MediaModel,
        prompt: String,
        references: List<Attachment>
    ) {
        val assistantId = UUID.randomUUID().toString()
        val position = (dao.maxPosition(conversationId) ?: -1) + 1
        val startedAt = System.currentTimeMillis()
        _imageGeneration.value = ImageGenerationState(
            conversationId = conversationId,
            assistantMessageId = assistantId,
            modelId = model.id,
            prompt = prompt,
            startedAt = startedAt
        )
        val savedAttachments = mutableListOf<Attachment>()
        try {
            val apiKey = secureKeyStore.apiKey.value
            if (apiKey.isBlank()) {
                throw ApiException("Add your OpenCode API key in Settings to generate images.")
            }
            val imageReferences = withContext(Dispatchers.IO) {
                references.mapIndexed { index, attachment ->
                    val file = attachmentStore.resolve(attachment)
                    if (!file.exists()) {
                        throw UserFacingException("The reference image \"${attachment.fileName}\" is no longer available.")
                    }
                    val bytes = file.readBytes()
                    if (bytes.isEmpty()) {
                        throw UserFacingException("The reference image \"${attachment.fileName}\" couldn't be read.")
                    }
                    ImageReference(
                        bytes = bytes,
                        mimeType = attachment.mimeType.takeIf { it.startsWith("image/") } ?: "image/jpeg",
                        fileName = attachment.fileName.ifBlank { "reference_${index + 1}.jpg" }
                    )
                }
            }
            val options = settingsStore.settings.value.imageOptions.normalizedFor(model)
            val result = api.generateImage(
                apiKey = apiKey,
                model = model,
                prompt = prompt,
                options = options,
                references = imageReferences
            )
            if (result.images.isEmpty()) {
                throw ApiException("${model.name} didn't return an image. Try again or pick another image model.")
            }
            for ((index, image) in result.images.withIndex()) {
                savedAttachments += attachmentStore.saveGeneratedImage(
                    image = image,
                    index = index,
                    total = result.images.size
                )
            }
            val latency = System.currentTimeMillis() - startedAt
            withContext(NonCancellable) {
                finalizeAssistant(
                    conversationId = conversationId,
                    assistantId = assistantId,
                    position = position,
                    modelId = model.id,
                    content = result.text.trim(),
                    reasoning = "",
                    status = MessageStatus.COMPLETE,
                    errorMessage = null,
                    usage = UsageStats(costUsd = result.costUsd),
                    latencyMs = latency,
                    attachments = savedAttachments.toList()
                )
            }
        } catch (e: CancellationException) {
            savedAttachments.forEach { runCatching { attachmentStore.deleteFiles(listOf(it)) } }
            withContext(NonCancellable) {
                finalizeAssistant(
                    conversationId = conversationId,
                    assistantId = assistantId,
                    position = position,
                    modelId = model.id,
                    content = "",
                    reasoning = "",
                    status = MessageStatus.STOPPED,
                    errorMessage = null,
                    usage = UsageStats(),
                    latencyMs = System.currentTimeMillis() - startedAt
                )
            }
            throw e
        } catch (e: Exception) {
            savedAttachments.forEach { runCatching { attachmentStore.deleteFiles(listOf(it)) } }
            val message = userFacingError(e)
            withContext(NonCancellable) {
                finalizeAssistant(
                    conversationId = conversationId,
                    assistantId = assistantId,
                    position = position,
                    modelId = model.id,
                    content = "",
                    reasoning = "",
                    status = MessageStatus.ERROR,
                    errorMessage = message,
                    usage = UsageStats(),
                    latencyMs = System.currentTimeMillis() - startedAt
                )
            }
        } finally {
            if (_imageGeneration.value?.assistantMessageId == assistantId) {
                _imageGeneration.value = null
            }
        }
    }

    // ------------------------------------------------------- Reply generation

    private suspend fun generateAssistantReply(
        conversationId: String,
        model: ModelInfo,
        history: List<MessageEntity>
    ) {
        val assistantId = UUID.randomUUID().toString()
        val position = (history.maxOfOrNull { it.position } ?: -1) + 1
        val startedAt = System.currentTimeMillis()
        val epoch = ++streamingEpoch

        fun publish(content: String, reasoning: String) {
            if (epoch == streamingEpoch) {
                _streaming.value = StreamingState(
                    conversationId = conversationId,
                    messageId = assistantId,
                    modelId = model.id,
                    content = content,
                    reasoning = reasoning,
                    startedAt = startedAt
                )
            }
        }

        _streaming.value = StreamingState(
            conversationId = conversationId,
            messageId = assistantId,
            modelId = model.id,
            startedAt = startedAt
        )

        val content = StringBuilder()
        val reasoning = StringBuilder()
        var usage = UsageStats()
        val apiKey = secureKeyStore.apiKey.value

        try {
            if (apiKey.isBlank()) {
                throw ApiException("Add your OpenCode Go API key in Settings to continue.")
            }
            val prepared = chatRepository.prepareConversation(
                messages = history,
                model = model,
                systemPrompt = settingsStore.settings.value.systemPrompt
            )
            api.streamCompletion(
                apiKey = apiKey,
                model = model,
                conversation = prepared,
                sessionId = conversationId
            ).collect { event ->
                when (event) {
                    is StreamEvent.TextDelta -> {
                        content.append(event.text)
                        publish(content.toString(), reasoning.toString())
                    }

                    is StreamEvent.ReasoningDelta -> {
                        reasoning.append(event.text)
                        publish(content.toString(), reasoning.toString())
                    }

                    is StreamEvent.UsageUpdate -> {
                        usage = usage.merge(event.usage)
                    }

                    is StreamEvent.Finished -> Unit
                }
            }
            if (content.isBlank() && reasoning.isBlank()) {
                throw ApiException("The model returned an empty response. Try again or pick another model.")
            }
            withContext(NonCancellable) {
                finalizeAssistant(
                    conversationId = conversationId,
                    assistantId = assistantId,
                    position = position,
                    modelId = model.id,
                    content = content.toString(),
                    reasoning = reasoning.toString(),
                    status = MessageStatus.COMPLETE,
                    errorMessage = null,
                    usage = usage,
                    latencyMs = System.currentTimeMillis() - startedAt
                )
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                finalizeAssistant(
                    conversationId = conversationId,
                    assistantId = assistantId,
                    position = position,
                    modelId = model.id,
                    content = content.toString(),
                    reasoning = reasoning.toString(),
                    status = MessageStatus.STOPPED,
                    errorMessage = null,
                    usage = usage,
                    latencyMs = System.currentTimeMillis() - startedAt
                )
            }
            throw e
        } catch (e: Exception) {
            val message = userFacingError(e)
            withContext(NonCancellable) {
                finalizeAssistant(
                    conversationId = conversationId,
                    assistantId = assistantId,
                    position = position,
                    modelId = model.id,
                    content = content.toString(),
                    reasoning = reasoning.toString(),
                    status = MessageStatus.ERROR,
                    errorMessage = message,
                    usage = usage,
                    latencyMs = System.currentTimeMillis() - startedAt
                )
            }
        }
    }

    private suspend fun finalizeAssistant(
        conversationId: String,
        assistantId: String,
        position: Int,
        modelId: String,
        content: String,
        reasoning: String,
        status: String,
        errorMessage: String?,
        usage: UsageStats,
        latencyMs: Long,
        attachments: List<Attachment> = emptyList()
    ) {
        try {
            val now = System.currentTimeMillis()
            db.withTransaction {
                dao.upsertMessage(
                    MessageEntity(
                        id = assistantId,
                        conversationId = conversationId,
                        position = position,
                        role = MessageRole.ASSISTANT,
                        content = content,
                        reasoning = reasoning,
                        attachments = attachments,
                        status = status,
                        errorMessage = errorMessage,
                        modelId = modelId,
                        inputTokens = usage.inputTokens,
                        outputTokens = usage.outputTokens,
                        costUsd = usage.costUsd,
                        latencyMs = latencyMs,
                        createdAt = now
                    )
                )
                dao.touchConversation(conversationId, now)
            }
        } catch (_: Exception) {
            // The conversation may have been removed at the same moment; nothing to persist then.
        } finally {
            if (_streaming.value?.messageId == assistantId) {
                _streaming.value = null
            }
        }
    }

    private suspend fun cancelGenerationAndWait() {
        val job = generationJob ?: return
        generationJob = null
        job.cancel()
        job.join()
    }

    // ----------------------------------------------------------- Read aloud

    fun speakMessage(message: MessageEntity) {
        if (message.role != MessageRole.ASSISTANT) return
        val speechText = SpeechText.fromMarkdown(message.content)
        if (speechText.isBlank()) {
            eventChannel.trySend(AppEvent.ShowSnackbar("There's no text in this message to read aloud."))
            return
        }
        val current = _speechState.value
        if (current is SpeechUiState.Loading && current.messageId == message.id) return
        if (current is SpeechUiState.Active && current.messageId == message.id) {
            toggleSpeechPlayback()
            return
        }
        if (_dictationState.value !is DictationState.Idle) {
            cancelDictation()
        }
        val apiKey = secureKeyStore.apiKey.value
        if (apiKey.isBlank()) {
            eventChannel.trySend(AppEvent.ShowSnackbar("Add your OpenCode API key to use read aloud."))
            eventChannel.trySend(AppEvent.OpenSettings)
            return
        }
        val model = currentSpeechModel()
        val voice = voiceForSpeech(model)
        val format = model.preferredSpeechFormat()
        cancelSpeechJobs()
        audioPlayer.stop()
        _speechState.value = SpeechUiState.Loading(
            messageId = message.id,
            modelName = model.name,
            voice = voice,
            startedAt = System.currentTimeMillis()
        )
        speechJob = viewModelScope.launch {
            try {
                val digest = sha1("${model.id}|$voice|${format.requestName}|$speechText").take(16)
                val cacheFile = File(speechDir, "$digest.audio")
                if (!cacheFile.exists() || cacheFile.length() == 0L) {
                    val audio = api.synthesizeSpeech(
                        apiKey = apiKey,
                        model = model,
                        input = speechText,
                        voice = voice,
                        format = format
                    )
                    withContext(Dispatchers.IO) {
                        speechDir.mkdirs()
                        cacheFile.writeBytes(audio.bytes)
                    }
                }
                val stillLoading = (_speechState.value as? SpeechUiState.Loading)?.messageId == message.id
                if (!stillLoading) return@launch
                startSpeechPlayback(
                    messageId = message.id,
                    modelName = model.name,
                    voice = voice,
                    audioFile = cacheFile,
                    format = format
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if ((_speechState.value as? SpeechUiState.Loading)?.messageId == message.id) {
                    _speechState.value = SpeechUiState.Idle
                }
                eventChannel.trySend(AppEvent.ShowSnackbar(userFacingError(e)))
            }
        }
    }

    private fun startSpeechPlayback(
        messageId: String,
        modelName: String,
        voice: String,
        audioFile: File,
        format: SpeechFormat
    ) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val downloadName = "opencode_speech_$stamp.${format.extension}"
        audioPlayer.play(
            file = audioFile,
            onPrepared = { durationMs ->
                val loading = _speechState.value as? SpeechUiState.Loading
                if (loading?.messageId == messageId) {
                    _speechState.value = SpeechUiState.Active(
                        messageId = messageId,
                        modelName = modelName,
                        voice = voice,
                        audioFile = audioFile,
                        fileName = downloadName,
                        mimeType = format.mimeType,
                        durationMs = durationMs.coerceAtLeast(0),
                        positionMs = 0,
                        isPlaying = true
                    )
                    startSpeechPolling(messageId)
                }
            },
            onCompletion = {
                val active = _speechState.value
                if (active is SpeechUiState.Active && active.messageId == messageId) {
                    speechPollJob?.cancel()
                    speechPollJob = null
                    _speechState.value = SpeechUiState.Idle
                }
            },
            onError = {
                val state = _speechState.value
                val belongs = (state is SpeechUiState.Active && state.messageId == messageId) ||
                    (state is SpeechUiState.Loading && state.messageId == messageId)
                if (belongs) {
                    speechPollJob?.cancel()
                    speechPollJob = null
                    _speechState.value = SpeechUiState.Idle
                    eventChannel.trySend(
                        AppEvent.ShowSnackbar("Couldn't play the generated audio. Try again or pick another voice.")
                    )
                }
            }
        )
    }

    private fun startSpeechPolling(messageId: String) {
        speechPollJob?.cancel()
        speechPollJob = viewModelScope.launch {
            while (isActive) {
                delay(250)
                val active = _speechState.value as? SpeechUiState.Active ?: break
                if (active.messageId != messageId || !active.isPlaying) break
                val position = audioPlayer.currentPositionMs
                if (position != active.positionMs) {
                    _speechState.value = active.copy(positionMs = position)
                }
            }
        }
    }

    fun toggleSpeechPlayback() {
        val active = _speechState.value as? SpeechUiState.Active ?: return
        if (active.isPlaying) {
            audioPlayer.pause()
            speechPollJob?.cancel()
            speechPollJob = null
            val position = audioPlayer.currentPositionMs
            _speechState.value = active.copy(isPlaying = false, positionMs = position)
        } else {
            audioPlayer.resume()
            _speechState.value = active.copy(isPlaying = true)
            startSpeechPolling(active.messageId)
        }
    }

    fun closeSpeech() {
        cancelSpeechJobs()
        audioPlayer.stop()
        if (_speechState.value != SpeechUiState.Idle) {
            _speechState.value = SpeechUiState.Idle
        }
    }

    private fun cancelSpeechJobs() {
        speechJob?.cancel()
        speechJob = null
        speechPollJob?.cancel()
        speechPollJob = null
    }

    fun downloadSpeechAudio() {
        val active = _speechState.value as? SpeechUiState.Active ?: return
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { if (active.audioFile.exists()) active.audioFile.readBytes() else null }.getOrNull()
            }
            if (bytes == null || bytes.isEmpty()) {
                eventChannel.trySend(AppEvent.ShowSnackbar("The generated audio is no longer available."))
                return@launch
            }
            performDownload(active.fileName, active.mimeType, bytes)
        }
    }

    // -------------------------------------------------------------- Dictation

    fun startDictation() {
        if (_dictationState.value !is DictationState.Idle || dictationStarting) return
        if (secureKeyStore.apiKey.value.isBlank()) {
            eventChannel.trySend(AppEvent.ShowSnackbar("Add your OpenCode API key to use dictation."))
            eventChannel.trySend(AppEvent.OpenSettings)
            return
        }
        closeSpeech()
        val epoch = ++dictationEpoch
        dictationStarting = true
        viewModelScope.launch {
            val started = withContext(Dispatchers.IO) { audioRecorder.start() }
            dictationStarting = false
            if (epoch != dictationEpoch) {
                withContext(Dispatchers.IO) { audioRecorder.cancel() }
                return@launch
            }
            if (!started) {
                eventChannel.trySend(
                    AppEvent.ShowSnackbar(
                        "Couldn't start recording. Check that the microphone is available and try again."
                    )
                )
                _dictationState.value = DictationState.Idle
                return@launch
            }
            val startedAt = System.currentTimeMillis()
            _dictationState.value = DictationState.Recording(startedAt = startedAt, elapsedMs = 0L)
            dictationTimerJob?.cancel()
            dictationTimerJob = viewModelScope.launch {
                while (isActive) {
                    delay(200)
                    val recording = _dictationState.value as? DictationState.Recording ?: break
                    val elapsed = System.currentTimeMillis() - recording.startedAt
                    if (elapsed >= MAX_DICTATION_MS) {
                        stopDictation()
                        break
                    }
                    _dictationState.value = recording.copy(elapsedMs = elapsed)
                }
            }
        }
    }

    fun stopDictation() {
        if (_dictationState.value !is DictationState.Recording) return
        // Stop the timer immediately and show the transcribing state so repeated taps are ignored.
        dictationTimerJob?.cancel()
        dictationTimerJob = null
        _dictationState.value = DictationState.Transcribing
        dictationJob?.cancel()
        dictationJob = viewModelScope.launch {
            var file: File? = null
            try {
                file = withContext(Dispatchers.IO) { audioRecorder.stop() }
                val recorded = file
                if (recorded == null || !recorded.exists() || recorded.length() <= 44L) {
                    runCatching { recorded?.delete() }
                    _dictationState.value = DictationState.Idle
                    eventChannel.trySend(AppEvent.ShowSnackbar("That recording was too short. Tap the mic and try again."))
                    return@launch
                }
                if (recorded.length() > MediaCatalogKeys.MAX_DICTATION_BYTES) {
                    runCatching { recorded.delete() }
                    _dictationState.value = DictationState.Idle
                    eventChannel.trySend(AppEvent.ShowSnackbar("That recording is too large to transcribe. Try a shorter clip."))
                    return@launch
                }
                val apiKey = secureKeyStore.apiKey.value
                if (apiKey.isBlank()) {
                    runCatching { recorded.delete() }
                    _dictationState.value = DictationState.Idle
                    eventChannel.trySend(AppEvent.ShowSnackbar("Add your OpenCode API key to use dictation."))
                    eventChannel.trySend(AppEvent.OpenSettings)
                    return@launch
                }
                val model = currentTranscriptionModel()
                val bytes = withContext(Dispatchers.IO) { recorded.readBytes() }
                val transcript = api.transcribeAudio(
                    apiKey = apiKey,
                    model = model,
                    audioBytes = bytes,
                    fileName = recorded.name,
                    mimeType = "audio/wav"
                )
                val existing = _draftInput.value
                val separator = if (existing.isBlank() || existing.last().isWhitespace()) "" else " "
                _draftInput.value = existing + separator + transcript
                _dictationState.value = DictationState.Idle
            } catch (e: CancellationException) {
                _dictationState.value = DictationState.Idle
                throw e
            } catch (e: Exception) {
                _dictationState.value = DictationState.Idle
                eventChannel.trySend(AppEvent.ShowSnackbar(userFacingError(e)))
            } finally {
                withContext(NonCancellable) {
                    file?.let { runCatching { it.delete() } }
                }
            }
        }
    }

    fun cancelDictation() {
        dictationEpoch++
        dictationTimerJob?.cancel()
        dictationTimerJob = null
        if (_dictationState.value is DictationState.Recording || dictationStarting) {
            runCatching { audioRecorder.cancel() }
        }
        dictationJob?.cancel()
        dictationJob = null
        if (_dictationState.value !is DictationState.Idle) {
            _dictationState.value = DictationState.Idle
        }
    }

    // ------------------------------------------------------------- Downloads

    fun downloadAttachment(attachment: Attachment) {
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    val file = attachmentStore.resolve(attachment)
                    if (file.exists()) file.readBytes() else null
                }.getOrNull()
            }
            if (bytes == null || bytes.isEmpty()) {
                eventChannel.trySend(
                    AppEvent.ShowSnackbar("\"${attachment.fileName}\" is no longer available on this device.")
                )
                return@launch
            }
            performDownload(attachment.fileName, attachment.mimeType, bytes)
        }
    }

    fun downloadTextFile(fileName: String, content: String) {
        val safeName = sanitizeDownloadFileName(fileName, "code.txt")
        performDownload(safeName, mimeTypeForFileName(safeName), content.toByteArray(Charsets.UTF_8))
    }

    private fun performDownload(fileName: String, mimeType: String, bytes: ByteArray) {
        val safeName = sanitizeDownloadFileName(fileName)
        val mime = mimeType.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: mimeTypeForFileName(safeName)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { downloadSaver.save(safeName, mime, bytes) }
            when (result) {
                is DownloadResult.Saved -> eventChannel.trySend(
                    AppEvent.ShowSnackbar("Saved $safeName to ${result.location}.")
                )

                is DownloadResult.Failed -> eventChannel.trySend(AppEvent.ShowSnackbar(result.message))
                DownloadResult.NeedsDestination -> {
                    pendingDownload = PendingDownload(safeName, mime, bytes)
                    eventChannel.trySend(AppEvent.RequestSaveLocation(safeName, mime))
                }
            }
        }
    }

    fun savePendingDownloadToUri(uri: Uri) {
        val pending = pendingDownload ?: return
        pendingDownload = null
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { downloadSaver.saveToUri(uri, pending.bytes) }
            eventChannel.trySend(
                AppEvent.ShowSnackbar(
                    if (ok) "Saved ${pending.fileName}." else "Couldn't save ${pending.fileName}."
                )
            )
        }
    }

    fun cancelPendingDownload() {
        pendingDownload = null
    }

    override fun onCleared() {
        cancelSpeechJobs()
        audioPlayer.release()
        audioRecorder.cancel()
        super.onCleared()
    }

    // ----------------------------------------------------------------- Helpers

    private fun currentComposerModel(): ModelInfo {
        val selected = selectedConversation.value
        val id = selected?.modelId ?: _draftModelId.value
        return catalogRepository.findModel(id)
            ?: catalogRepository.findModel(settingsStore.settings.value.defaultModelId)
            ?: catalogRepository.catalog.value.firstOrNull { it.featured }
            ?: catalogRepository.catalog.value.firstOrNull()
            ?: fallbackModel()
    }

    private fun modelForConversation(conversation: ConversationEntity?): ModelInfo {
        val id = conversation?.modelId
        return (id?.let { catalogRepository.findModel(it) })
            ?: catalogRepository.findModel(settingsStore.settings.value.defaultModelId)
            ?: catalogRepository.catalog.value.firstOrNull { it.featured }
            ?: catalogRepository.catalog.value.firstOrNull()
            ?: fallbackModel()
    }

    private fun fallbackModel(): ModelInfo = ModelInfo(
        id = ModelCatalogKeys.DEFAULT_MODEL_ID,
        name = "DeepSeek V4.1 Flash 1214",
        protocol = ApiProtocol.CHAT_COMPLETIONS,
        baseUrl = "${ModelCatalogKeys.GO_ROOT}/openai/v1",
        supportsImages = true,
        supportsReasoning = true,
        featured = true,
        goMonthlyLimit = 100.0
    )

    private fun currentImageModel(): MediaModel {
        val preferredId = settingsStore.settings.value.defaultImageModelId
        val images = mediaCatalogRepository.modelsOf(MediaKind.IMAGE)
        return images.firstOrNull { it.id == preferredId }
            ?: images.firstOrNull { it.id == MediaCatalogKeys.DEFAULT_IMAGE_MODEL_ID }
            ?: images.firstOrNull()
            ?: MediaModel(
                id = MediaCatalogKeys.DEFAULT_IMAGE_MODEL_ID,
                name = "Nano Banana 2.1",
                kind = MediaKind.IMAGE,
                baseUrl = "https://opencode.ai/inference/google/v1beta",
                outputMimeTypes = listOf("image/png", "image/jpeg"),
                supportsImageInput = true,
                maxReferenceImages = 10
            )
    }

    private fun currentSpeechModel(): MediaModel {
        val settings = settingsStore.settings.value
        val models = mediaCatalogRepository.modelsOf(MediaKind.SPEECH)
        return models.firstOrNull { it.id == settings.speechModelId }
            ?: models.firstOrNull { it.id == MediaCatalogKeys.DEFAULT_SPEECH_MODEL_ID }
            ?: models.firstOrNull()
            ?: MediaModel(
                id = MediaCatalogKeys.DEFAULT_SPEECH_MODEL_ID,
                name = "Grok Voice TTS 1.0",
                kind = MediaKind.SPEECH,
                baseUrl = "https://opencode.ai/inference/openai/v1",
                outputMimeTypes = listOf("audio/mpeg", "audio/wav")
            )
    }

    private fun voiceForSpeech(model: MediaModel): String {
        val settings = settingsStore.settings.value
        val configured = if (model.id == settings.speechModelId) settings.speechVoice else null
        return model.resolveVoice(configured)
    }

    private fun currentTranscriptionModel(): MediaModel {
        val settings = settingsStore.settings.value
        val models = mediaCatalogRepository.modelsOf(MediaKind.TRANSCRIPTION)
        return models.firstOrNull { it.id == settings.transcriptionModelId }
            ?: models.firstOrNull { it.id == MediaCatalogKeys.DEFAULT_TRANSCRIPTION_MODEL_ID }
            ?: models.firstOrNull()
            ?: MediaModel(
                id = MediaCatalogKeys.DEFAULT_TRANSCRIPTION_MODEL_ID,
                name = "Whisper Large v3 Turbo",
                kind = MediaKind.TRANSCRIPTION,
                baseUrl = "https://opencode.ai/inference/openai/v1"
            )
    }

    private fun sha1(value: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun validateAttachmentsForModel(attachments: List<Attachment>, model: ModelInfo): Boolean {
        if (attachments.size > PromptBuilder.MAX_ATTACHMENTS) {
            eventChannel.trySend(
                AppEvent.ShowSnackbar("You can attach up to ${PromptBuilder.MAX_ATTACHMENTS} files per message.")
            )
            return false
        }
        if (attachments.any { it.kind == AttachmentKind.IMAGE } && !model.supportsImages) {
            eventChannel.trySend(
                AppEvent.ShowSnackbar(
                    "${model.name} can't view images. Switch to a vision model or remove the photos."
                )
            )
            return false
        }
        return true
    }

    private fun userFacingError(error: Throwable): String = when (error) {
        is ApiException -> error.message ?: "The request failed."
        is UserFacingException -> error.message ?: "The request couldn't be completed."
        else -> error.message?.takeIf { it.isNotBlank() }?.take(400)
            ?: "Something went wrong while generating a response."
    }

    companion object {
        private const val MAX_IMAGE_REFERENCE_ATTACHMENTS = 4
        private const val MAX_DICTATION_MS = 5L * 60L * 1000L
    }
}

class AppViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return AppViewModel(container) as T
    }
}
