package com.opencodego.chat.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.opencodego.chat.data.local.ConversationEntity
import com.opencodego.chat.data.local.MessageEntity
import com.opencodego.chat.data.local.MessageRole
import com.opencodego.chat.data.model.Attachment
import com.opencodego.chat.data.model.AttachmentKind
import com.opencodego.chat.data.model.MediaKind
import com.opencodego.chat.data.model.MediaModel
import com.opencodego.chat.data.model.ModelInfo
import com.opencodego.chat.data.model.normalizedFor
import com.opencodego.chat.data.model.summaryFor
import com.opencodego.chat.ui.AppViewModel
import com.opencodego.chat.ui.ComposerMode
import com.opencodego.chat.ui.ConnectionState
import com.opencodego.chat.ui.DictationState
import com.opencodego.chat.ui.ImageGenerationState
import com.opencodego.chat.ui.SpeechUiState
import com.opencodego.chat.ui.StreamingState
import com.opencodego.chat.ui.components.AppDrawer
import com.opencodego.chat.ui.components.AssistantMessageItem
import com.opencodego.chat.ui.components.AttachmentOptionsSheet
import com.opencodego.chat.ui.components.BrandMark
import com.opencodego.chat.ui.components.Composer
import com.opencodego.chat.ui.components.FullScreenImageViewer
import com.opencodego.chat.ui.components.ImageGeneratingMessage
import com.opencodego.chat.ui.components.ImageOptionsSheet
import com.opencodego.chat.ui.components.MediaModelPickerSheet
import com.opencodego.chat.ui.components.ModelPickerSheet
import com.opencodego.chat.ui.components.StreamingAssistantMessage
import com.opencodego.chat.ui.components.UserMessageItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ChatScreen(
    vm: AppViewModel,
    onOpenSettings: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val conversations by vm.conversations.collectAsStateWithLifecycle()
    val selectedConversationId by vm.selectedConversationId.collectAsStateWithLifecycle()
    val selectedConversation by vm.selectedConversation.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val streaming by vm.streaming.collectAsStateWithLifecycle()
    val composerMode by vm.composerMode.collectAsStateWithLifecycle()
    val imageGeneration by vm.imageGeneration.collectAsStateWithLifecycle()
    val speechState by vm.speechState.collectAsStateWithLifecycle()
    val dictationState by vm.dictationState.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val draftModelId by vm.draftModelId.collectAsStateWithLifecycle()
    val draftInput by vm.draftInput.collectAsStateWithLifecycle()
    val draftAttachments by vm.draftAttachments.collectAsStateWithLifecycle()
    val isImporting by vm.isImportingAttachments.collectAsStateWithLifecycle()
    val catalog by vm.catalog.collectAsStateWithLifecycle()
    val catalogRefreshing by vm.catalogRefreshing.collectAsStateWithLifecycle()
    val catalogError by vm.catalogError.collectAsStateWithLifecycle()
    val mediaCatalog by vm.mediaCatalog.collectAsStateWithLifecycle()
    val mediaCatalogRefreshing by vm.mediaCatalogRefreshing.collectAsStateWithLifecycle()
    val mediaCatalogError by vm.mediaCatalogError.collectAsStateWithLifecycle()
    val apiKey by vm.apiKey.collectAsStateWithLifecycle()
    val connectionState by vm.connectionState.collectAsStateWithLifecycle()

    val currentModelId = selectedConversation?.modelId ?: draftModelId
    val currentModel = catalog.firstOrNull { it.id == currentModelId }
        ?: catalog.firstOrNull { it.id == draftModelId }
        ?: catalog.firstOrNull { it.featured }
        ?: catalog.firstOrNull()
    val currentModelName = currentModel?.name ?: currentModelId
    val imageModels = remember(mediaCatalog) { mediaCatalog.filter { it.kind == MediaKind.IMAGE } }
    val currentImageModel: MediaModel? = remember(imageModels, settings.defaultImageModelId) {
        imageModels.firstOrNull { it.id == settings.defaultImageModelId } ?: imageModels.firstOrNull()
    }
    val isImageMode = composerMode == ComposerMode.IMAGE
    val topBarModelName = if (isImageMode) {
        "Image · ${currentImageModel?.name ?: "Choose model"}"
    } else {
        currentModelName
    }

    val activeStreaming: StreamingState? = streaming?.takeIf { it.conversationId == selectedConversationId }
    val activeImageGeneration: ImageGenerationState? =
        imageGeneration?.takeIf { it.conversationId == selectedConversationId }
    val anyBusy = streaming != null || imageGeneration != null
    val visibleMessages: List<MessageEntity> = remember(messages, selectedConversationId) {
        if (selectedConversationId == null) emptyList()
        else messages.filter { it.conversationId == selectedConversationId }
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    var showAttachSheet by rememberSaveable { mutableStateOf(false) }
    var showModelPicker by rememberSaveable { mutableStateOf(false) }
    var showImagePicker by rememberSaveable { mutableStateOf(false) }
    var showImageOptions by rememberSaveable { mutableStateOf(false) }
    var previewAttachment by remember { mutableStateOf<Attachment?>(null) }
    var renameTarget by remember { mutableStateOf<ConversationEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<ConversationEntity?>(null) }
    var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(10)
    ) { uris: List<Uri> ->
        vm.importUris(uris)
    }
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        vm.importUris(uris)
    }
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        val path = cameraPath
        cameraPath = null
        if (path != null) {
            val file = File(path)
            if (success && file.exists() && file.length() > 0L) {
                vm.importCameraPhoto(file)
            } else {
                runCatching { file.delete() }
            }
        }
    }

    val launchCamera: () -> Unit = {
        try {
            val dir = File(context.cacheDir, "camera").apply { mkdirs() }
            val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
            dir.listFiles()?.forEach { old ->
                if (old.isFile && old.lastModified() < cutoff) runCatching { old.delete() }
            }
            val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            cameraPath = file.absolutePath
            cameraLauncher.launch(uri)
        } catch (e: Exception) {
            cameraPath?.let { runCatching { File(it).delete() } }
            cameraPath = null
            vm.showMessage("Couldn't open the camera on this device.")
        }
    }

    val launchPhotoPicker: () -> Unit = {
        try {
            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (e: Exception) {
            vm.showMessage("Couldn't open the photo picker on this device.")
        }
    }
    val launchFilePicker: () -> Unit = {
        try {
            filePicker.launch(arrayOf("*/*"))
        } catch (e: Exception) {
            vm.showMessage("Couldn't open the file picker on this device.")
        }
    }

    val recordPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            vm.startDictation()
        } else {
            vm.showMessage("Microphone permission is needed for dictation.")
        }
    }
    val onMicClick: () -> Unit = {
        when (dictationState) {
            is DictationState.Recording -> vm.stopDictation()
            DictationState.Idle -> {
                if (apiKey.isBlank()) {
                    // Let the ViewModel explain that a key is needed before asking for mic access.
                    vm.startDictation()
                } else {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        vm.startDictation()
                    } else {
                        runCatching { recordPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                            .onFailure { vm.showMessage("Couldn't request microphone permission.") }
                    }
                }
            }

            DictationState.Transcribing -> Unit
        }
    }

    fun focusComposer() {
        scope.launch {
            delay(100)
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
        }
    }

    val connectionOk = connectionState is ConnectionState.Connected
    val connectionLabel = when {
        apiKey.isBlank() -> "Not connected"
        connectionState is ConnectionState.Checking -> "Checking connection…"
        connectionState is ConnectionState.Connected -> "Connected"
        connectionState is ConnectionState.Error -> "Connection issue"
        else -> "Not connected"
    }
    val modelNameFor: (String) -> String = { id ->
        catalog.firstOrNull { it.id == id }?.name
            ?: mediaCatalog.firstOrNull { it.id == id }?.name
            ?: id
    }
    val imageOptionsSummary = currentImageModel?.let { model ->
        settings.imageOptions.normalizedFor(model).summaryFor(model)
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            AppDrawer(
                conversations = conversations,
                selectedConversationId = selectedConversationId,
                streamingConversationId = streaming?.conversationId ?: imageGeneration?.conversationId,
                modelNameFor = modelNameFor,
                connectionOk = connectionOk,
                connectionLabel = connectionLabel,
                onNewChat = {
                    scope.launch { drawerState.close() }
                    vm.newChat()
                },
                onOpenConversation = { id ->
                    scope.launch { drawerState.close() }
                    vm.openConversation(id)
                },
                onRename = { renameTarget = it },
                onDelete = { deleteTarget = it },
                onTogglePin = { vm.togglePinned(it.id, !it.pinned) },
                onOpenSettings = {
                    scope.launch { drawerState.close() }
                    onOpenSettings()
                }
            )
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scheme.background)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                ChatTopBar(
                    title = selectedConversation?.title ?: "New chat",
                    modelName = topBarModelName,
                    isForked = selectedConversation?.forkedFromConversationId != null,
                    onMenuClick = { scope.launch { drawerState.open() } },
                    onModelClick = {
                        if (isImageMode) showImagePicker = true else showModelPicker = true
                    },
                    onNewChat = { vm.newChat() }
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    val showEmptyState = selectedConversationId == null &&
                        activeStreaming == null && activeImageGeneration == null
                    if (showEmptyState) {
                        EmptyChatState(
                            hasApiKey = apiKey.isNotBlank(),
                            mode = composerMode,
                            currentModel = currentModel,
                            imageModel = currentImageModel,
                            onConnect = onOpenSettings,
                            onSuggestionPrompt = { prompt ->
                                vm.updateDraftInput(prompt)
                                focusComposer()
                            },
                            onPickDocument = launchFilePicker,
                            onPickPhoto = { showAttachSheet = true },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (visibleMessages.isNotEmpty() || activeStreaming != null || activeImageGeneration != null) {
                        ChatMessageList(
                            conversationKey = selectedConversationId ?: "draft",
                            messages = visibleMessages,
                            streaming = activeStreaming,
                            imageGeneration = activeImageGeneration,
                            anyBusy = anyBusy,
                            modelNameFor = modelNameFor,
                            speechState = speechState,
                            onFork = { messageId -> vm.forkFromMessage(messageId) },
                            onRegenerate = { vm.regenerateLast() },
                            onImageClick = { previewAttachment = it },
                            onDownloadAttachment = { attachment -> vm.downloadAttachment(attachment) },
                            onDownloadCode = { fileName, content -> vm.downloadTextFile(fileName, content) },
                            onSpeak = { message -> vm.speakMessage(message) },
                            onToggleSpeechPlayback = { vm.toggleSpeechPlayback() },
                            onCloseSpeech = { vm.closeSpeech() },
                            onDownloadSpeech = { vm.downloadSpeechAudio() }
                        )
                    }
                }

                Composer(
                    value = draftInput,
                    attachments = draftAttachments,
                    isImporting = isImporting,
                    isStreaming = activeStreaming != null || activeImageGeneration != null,
                    focusRequester = focusRequester,
                    onValueChange = vm::updateDraftInput,
                    onRemoveAttachment = vm::removeDraftAttachment,
                    onAttachClick = { showAttachSheet = true },
                    onSend = { vm.sendMessage() },
                    onStop = { vm.stopGeneration() },
                    mode = composerMode,
                    imageOptionsSummary = imageOptionsSummary,
                    dictationState = dictationState,
                    onModeChange = { mode ->
                        vm.setComposerMode(mode)
                        showModelPicker = false
                        showImagePicker = false
                    },
                    onImageOptionsClick = { if (currentImageModel != null) showImageOptions = true },
                    onMicClick = onMicClick,
                    onCancelDictation = { vm.cancelDictation() }
                )
            }
        }
    }

    if (showAttachSheet) {
        AttachmentOptionsSheet(
            onDismiss = { showAttachSheet = false },
            onCamera = {
                showAttachSheet = false
                launchCamera()
            },
            onPhotos = {
                showAttachSheet = false
                launchPhotoPicker()
            },
            onFiles = {
                showAttachSheet = false
                launchFilePicker()
            },
            referenceOnly = isImageMode
        )
    }

    if (showModelPicker) {
        ModelPickerSheet(
            models = catalog,
            selectedModelId = currentModelId,
            refreshing = catalogRefreshing,
            error = catalogError,
            onSelect = { modelId -> vm.selectModel(modelId) },
            onRetry = { vm.refreshCatalog() },
            onDismiss = { showModelPicker = false }
        )
    }

    if (showImagePicker) {
        MediaModelPickerSheet(
            title = "Choose an image model",
            subtitle = "${imageModels.size} image models · billed to your OpenCode Console balance",
            models = imageModels,
            selectedModelId = currentImageModel?.id.orEmpty(),
            refreshing = mediaCatalogRefreshing,
            error = mediaCatalogError,
            onSelect = { modelId -> vm.selectImageModel(modelId) },
            onRetry = { vm.refreshMediaCatalog() },
            onDismiss = { showImagePicker = false },
            tagPrefix = "image_model",
            sortByName = true
        )
    }

    if (showImageOptions && currentImageModel != null) {
        ImageOptionsSheet(
            model = currentImageModel,
            options = settings.imageOptions,
            onChange = { vm.setImageOptions(it) },
            onDismiss = { showImageOptions = false }
        )
    }

    previewAttachment?.let { attachment ->
        FullScreenImageViewer(
            attachment = attachment,
            onDismiss = { previewAttachment = null },
            onDownload = { vm.downloadAttachment(attachment) }
        )
    }

    renameTarget?.let { target ->
        var value by remember(target.id) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = scheme.surfaceContainerHigh,
            title = { Text("Rename chat") },
            text = {
                OutlinedTextField(
                    value = value,
                    onValueChange = { if (it.length <= 80) value = it },
                    singleLine = true,
                    placeholder = { Text("Chat title") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val newTitle = value.trim()
                        renameTarget = null
                        if (newTitle.isNotEmpty()) vm.renameConversation(target.id, newTitle)
                    },
                    enabled = value.isNotBlank()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = scheme.surfaceContainerHigh,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = null,
                    tint = scheme.error
                )
            },
            title = { Text("Delete conversation?") },
            text = {
                Text("“${target.title}” and its messages will be permanently deleted from this device.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteTarget = null
                        vm.deleteConversation(target.id)
                    }
                ) {
                    Text("Delete", color = scheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ChatTopBar(
    title: String,
    modelName: String,
    isForked: Boolean,
    onMenuClick: () -> Unit,
    onModelClick: () -> Unit,
    onNewChat: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onMenuClick) {
            Icon(
                imageVector = Icons.Rounded.Menu,
                contentDescription = "Open chat history",
                tint = scheme.onSurface
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isForked) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.CallSplit,
                        contentDescription = "Forked conversation",
                        tint = scheme.primary,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .size(16.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(3.dp))
            Surface(
                onClick = onModelClick,
                shape = RoundedCornerShape(50),
                color = scheme.surfaceContainerHigh,
                modifier = Modifier.testTag("model_selector")
            ) {
                Row(
                    modifier = Modifier.padding(start = 9.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(scheme.primary, CircleShape)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = modelName,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = "Change model",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
        IconButton(onClick = onNewChat) {
            Icon(
                imageVector = Icons.Rounded.AddComment,
                contentDescription = "New chat",
                tint = scheme.onSurface
            )
        }
    }
}

@Composable
private fun EmptyChatState(
    hasApiKey: Boolean,
    mode: ComposerMode,
    currentModel: ModelInfo?,
    imageModel: MediaModel?,
    onConnect: () -> Unit,
    onSuggestionPrompt: (String) -> Unit,
    onPickDocument: () -> Unit,
    onPickPhoto: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val imageMode = mode == ComposerMode.IMAGE
    BoxWithConstraints(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            BrandMark(size = 62.dp, cornerFraction = 0.32f)
            Spacer(Modifier.height(16.dp))
            Text(
                text = when {
                    !hasApiKey -> "Connect to OpenCode Go"
                    imageMode -> "What should we create?"
                    else -> "How can I help you today?"
                },
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = when {
                    !hasApiKey ->
                        "Add your OpenCode API key to chat with DeepSeek, Kimi, Claude, GPT, Gemini and more."

                    imageMode ->
                        "Generating with ${imageModel?.name ?: "an image model"}. Image models bill your OpenCode Console balance — Go plans don't cover them."

                    else ->
                        "Chatting with ${currentModel?.name ?: "OpenCode Go"}. Switch models anytime from the pill above."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 336.dp)
            )

            if (!hasApiKey) {
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = onConnect,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Add API key")
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "Encrypted on this device with Android Keystore",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant
                    )
                }
            } else if (imageMode) {
                Spacer(Modifier.height(22.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SuggestionCard(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "Dream a scene",
                        subtitle = "Floating islands at sunset",
                        onClick = {
                            onSuggestionPrompt(
                                "A serene floating island at golden hour, waterfalls cascading into clouds, cinematic lighting, highly detailed"
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                    SuggestionCard(
                        icon = Icons.Rounded.Edit,
                        title = "Design a logo",
                        subtitle = "Clean vector mark",
                        onClick = {
                            onSuggestionPrompt(
                                "A minimalist logo of a paper plane inside a hexagon, flat vector style, teal gradient on a white background"
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SuggestionCard(
                        icon = Icons.Rounded.Image,
                        title = "Stylized portrait",
                        subtitle = "Editorial studio look",
                        onClick = {
                            onSuggestionPrompt(
                                "Editorial portrait of an astronomer in a warm studio, soft rim light, shallow depth of field, 85mm lens"
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                    SuggestionCard(
                        icon = Icons.Rounded.PhotoCamera,
                        title = "Edit a photo",
                        subtitle = "Attach a reference first",
                        onClick = onPickPhoto,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Image,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Describe your image, add a reference photo, then tap send",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                Spacer(Modifier.height(22.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SuggestionCard(
                        icon = Icons.Rounded.Lightbulb,
                        title = "Explain a concept",
                        subtitle = "Break down a tricky idea",
                        onClick = {
                            onSuggestionPrompt("Explain how large language models work, in simple terms.")
                        },
                        modifier = Modifier.weight(1f)
                    )
                    SuggestionCard(
                        icon = Icons.Rounded.BugReport,
                        title = "Debug some code",
                        subtitle = "Find and fix a bug",
                        onClick = {
                            onSuggestionPrompt("Help me find and fix a bug in this code:\n\n")
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SuggestionCard(
                        icon = Icons.Rounded.Description,
                        title = "Analyze a document",
                        subtitle = "PDF, Word, text or code",
                        onClick = onPickDocument,
                        modifier = Modifier.weight(1f)
                    )
                    SuggestionCard(
                        icon = Icons.Rounded.PhotoCamera,
                        title = "Describe a photo",
                        subtitle = "Snap a photo or pick one",
                        onClick = onPickPhoto,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.AttachFile,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Attach files with the paperclip · tap the speaker on replies to listen",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SuggestionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 124.dp),
        shape = RoundedCornerShape(18.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.7f))
    ) {
        Column(
            modifier = Modifier.padding(13.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .background(scheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = scheme.onPrimaryContainer,
                    modifier = Modifier.size(17.dp)
                )
            }
            Spacer(Modifier.height(9.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ChatMessageList(
    conversationKey: String,
    messages: List<MessageEntity>,
    streaming: StreamingState?,
    imageGeneration: ImageGenerationState?,
    anyBusy: Boolean,
    modelNameFor: (String) -> String,
    speechState: SpeechUiState,
    onFork: (String) -> Unit,
    onRegenerate: () -> Unit,
    onImageClick: (Attachment) -> Unit,
    onDownloadAttachment: (Attachment) -> Unit,
    onDownloadCode: (String, String) -> Unit,
    onSpeak: (MessageEntity) -> Unit,
    onToggleSpeechPlayback: () -> Unit,
    onCloseSpeech: () -> Unit,
    onDownloadSpeech: () -> Unit
) {
    val listState = rememberLazyListState()
    val lastUser = messages.lastOrNull()?.role == MessageRole.USER
    val showGenerateButton = streaming == null && imageGeneration == null && lastUser
    val extraItems = (if (streaming != null) 1 else 0) +
        (if (imageGeneration != null) 1 else 0) +
        (if (showGenerateButton) 1 else 0)
    val itemCount = messages.size + extraItems
    var lastScrolledConversation by remember { mutableStateOf<String?>(null) }
    val loadedKey = messages.firstOrNull()?.conversationId ?: conversationKey

    LaunchedEffect(itemCount, loadedKey, messages.lastOrNull()?.id) {
        if (itemCount > 0) {
            val target = itemCount - 1
            if (lastScrolledConversation != loadedKey) {
                listState.scrollToItem(target)
                lastScrolledConversation = loadedKey
            } else {
                listState.animateScrollToItem(target)
            }
        }
    }

    LaunchedEffect(streaming?.content?.length ?: 0, streaming?.reasoning?.length ?: 0) {
        if (streaming != null) {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
            if (total > 0 && (lastVisible == null || lastVisible >= total - 2)) {
                listState.scrollToItem(total - 1)
            }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        itemsIndexed(messages, key = { _, message -> message.id }) { index, message ->
            if (message.role == MessageRole.USER) {
                UserMessageItem(
                    message = message,
                    isStreaming = anyBusy,
                    onFork = { onFork(message.id) },
                    onImageClick = onImageClick,
                    onDownloadAttachment = onDownloadAttachment
                )
            } else {
                val isLast = index == messages.lastIndex && streaming == null && imageGeneration == null
                AssistantMessageItem(
                    message = message,
                    modelName = modelNameFor(message.modelId ?: ""),
                    isLast = isLast,
                    actionsEnabled = !anyBusy,
                    onFork = { onFork(message.id) },
                    onRegenerate = onRegenerate,
                    speechState = speechState,
                    onImageClick = onImageClick,
                    onDownloadAttachment = onDownloadAttachment,
                    onDownloadCode = onDownloadCode,
                    onSpeak = { onSpeak(message) },
                    onToggleSpeechPlayback = onToggleSpeechPlayback,
                    onCloseSpeech = onCloseSpeech,
                    onDownloadSpeech = onDownloadSpeech
                )
            }
        }

        if (streaming != null) {
            item(key = streaming.messageId) {
                StreamingAssistantMessage(
                    state = streaming,
                    modelName = modelNameFor(streaming.modelId)
                )
            }
        }

        if (imageGeneration != null) {
            item(key = imageGeneration.assistantMessageId) {
                ImageGeneratingMessage(
                    state = imageGeneration,
                    modelName = modelNameFor(imageGeneration.modelId)
                )
            }
        }

        if (showGenerateButton) {
            item(key = "generate-reply") {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        onClick = onRegenerate,
                        enabled = !anyBusy,
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Generate reply",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        }
    }
}
