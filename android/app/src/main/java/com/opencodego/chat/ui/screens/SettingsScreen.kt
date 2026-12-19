package com.opencodego.chat.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opencodego.chat.data.model.MediaKind
import com.opencodego.chat.data.model.MediaModel
import com.opencodego.chat.data.model.ModelInfo
import com.opencodego.chat.data.model.UsageMeter
import com.opencodego.chat.data.model.UsageMeters
import com.opencodego.chat.data.prefs.AppSettings
import com.opencodego.chat.data.prefs.ThemeMode
import com.opencodego.chat.ui.ConnectionState
import com.opencodego.chat.ui.UsageUiState
import com.opencodego.chat.ui.components.BrandMark
import com.opencodego.chat.ui.components.MediaModelPickerSheet
import com.opencodego.chat.ui.components.ModelPickerSheet
import com.opencodego.chat.ui.components.SpeechSettingsSheet
import com.opencodego.chat.ui.components.clampPercent
import com.opencodego.chat.ui.components.formatResetTime
import com.opencodego.chat.ui.components.usagePercentLabel
import com.opencodego.chat.ui.theme.LocalExtraColors
import java.time.Instant

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    apiKey: String,
    connectionState: ConnectionState,
    usageState: UsageUiState,
    settings: AppSettings,
    catalog: List<ModelInfo>,
    catalogRefreshing: Boolean,
    catalogError: String?,
    mediaCatalog: List<MediaModel>,
    mediaRefreshing: Boolean,
    mediaError: String?,
    onBack: () -> Unit,
    onSaveApiKey: (String) -> Unit,
    onRemoveApiKey: () -> Unit,
    onRefreshConnection: () -> Unit,
    onRefreshCatalog: () -> Unit,
    onRefreshMedia: () -> Unit,
    onUpdateSystemPrompt: (String) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDefaultModel: (String) -> Unit,
    onSetDefaultImageModel: (String) -> Unit,
    onSetSpeechSettings: (String, String) -> Unit,
    onSetTranscriptionModel: (String) -> Unit,
    onClearAllConversations: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var keyInput by rememberSaveable { mutableStateOf(apiKey) }
    var showKey by rememberSaveable { mutableStateOf(false) }
    var promptInput by rememberSaveable { mutableStateOf(settings.systemPrompt) }
    var showModelPicker by remember { mutableStateOf(false) }
    var showImagePicker by remember { mutableStateOf(false) }
    var showSpeechSheet by remember { mutableStateOf(false) }
    var showTranscriptionPicker by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    val imageModels = remember(mediaCatalog) {
        mediaCatalog.filter { it.kind == MediaKind.IMAGE }.sortedBy { it.name.lowercase() }
    }
    val speechModels = remember(mediaCatalog) { mediaCatalog.filter { it.kind == MediaKind.SPEECH } }
    val transcriptionModels = remember(mediaCatalog) {
        mediaCatalog.filter { it.kind == MediaKind.TRANSCRIPTION }
    }
    val selectedImageModel = imageModels.firstOrNull { it.id == settings.defaultImageModelId } ?: imageModels.firstOrNull()
    val selectedSpeechModel = speechModels.firstOrNull { it.id == settings.speechModelId } ?: speechModels.firstOrNull()
    val selectedTranscriptionModel = transcriptionModels.firstOrNull { it.id == settings.transcriptionModelId }
        ?: transcriptionModels.firstOrNull()
    val selectedSpeechVoice = selectedSpeechModel?.let { model ->
        if (model.id == settings.speechModelId) {
            model.resolveVoice(settings.speechVoice)
        } else {
            model.recommendedVoice().ifBlank { settings.speechVoice }
        }
    } ?: settings.speechVoice

    LaunchedEffect(apiKey) { keyInput = apiKey }
    LaunchedEffect(settings.systemPrompt) { promptInput = settings.systemPrompt }
    BackHandler(onBack = onBack)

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
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = scheme.onSurface
                    )
                }
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                BrandMark(size = 26.dp)
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SettingsSectionTitle("Connection")

                // Connection + API key + usage card
                SettingsCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .background(scheme.primaryContainer, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = scheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "OpenCode Go",
                                style = MaterialTheme.typography.titleMedium,
                                color = scheme.onSurface
                            )
                            ConnectionStatusLine(connectionState, apiKey.isNotBlank())
                        }
                    }

                    if (connectionState is ConnectionState.Error) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = scheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 6.dp)) {
                                Text(
                                    text = connectionState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onErrorContainer
                                )
                                TextButton(
                                    onClick = onRefreshConnection,
                                    modifier = Modifier.align(Alignment.End)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        tint = scheme.onErrorContainer,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text("Retry", color = scheme.onErrorContainer)
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = keyInput,
                        onValueChange = { keyInput = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("api_key_input"),
                        label = { Text("API key") },
                        placeholder = { Text("Paste your OpenCode Go key") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(
                                    imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showKey) "Hide API key" else "Show API key",
                                    tint = scheme.onSurfaceVariant
                                )
                            }
                        }
                    )

                    Text(
                        text = "Your key is encrypted with Android Keystore on this device and is only sent to opencode.ai.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Button(
                            onClick = { onSaveApiKey(keyInput) },
                            enabled = keyInput.isNotBlank() && connectionState !is ConnectionState.Checking,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(if (apiKey.isBlank()) "Save & connect" else "Save key")
                        }
                        OutlinedButton(
                            onClick = { onOpenUrl("https://opencode.ai/console") },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Get a key")
                        }
                        if (apiKey.isNotBlank()) {
                            TextButton(onClick = onRemoveApiKey) {
                                Text("Remove", color = scheme.error)
                            }
                        }
                    }

                    if (apiKey.isNotBlank() && usageState !is UsageUiState.Idle) {
                        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))
                        UsageSection(
                            usageState = usageState,
                            checking = connectionState is ConnectionState.Checking,
                            onRefresh = onRefreshConnection
                        )
                    }
                }

                SettingsSectionTitle("Chat")
                SettingsCard {
                    Text(
                        text = "Custom instructions",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface
                    )
                    Text(
                        text = "Sent with every request as the system prompt.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = promptInput,
                        onValueChange = { if (it.length <= 4000) promptInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("e.g. Be concise, use simple language, and show code examples.") },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(14.dp)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${promptInput.length}/4000",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { onUpdateSystemPrompt(promptInput) },
                            enabled = promptInput.trim() != settings.systemPrompt.trim(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Save instructions")
                        }
                    }

                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))

                    val defaultModel = catalog.firstOrNull { it.id == settings.defaultModelId }
                        ?: catalog.firstOrNull { it.featured }
                        ?: catalog.firstOrNull()
                    Surface(
                        onClick = { showModelPicker = true },
                        shape = RoundedCornerShape(14.dp),
                        color = scheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Default model for new chats",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = defaultModel?.name ?: settings.defaultModelId,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = defaultModel?.id ?: settings.defaultModelId,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Change default model",
                                tint = scheme.onSurfaceVariant
                            )
                        }
                    }

                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))

                    Text(
                        text = "Appearance",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThemeOption(
                            label = "System",
                            icon = Icons.Rounded.BrightnessAuto,
                            selected = settings.themeMode == ThemeMode.SYSTEM,
                            onClick = { onSetThemeMode(ThemeMode.SYSTEM) },
                            modifier = Modifier.weight(1f)
                        )
                        ThemeOption(
                            label = "Light",
                            icon = Icons.Rounded.LightMode,
                            selected = settings.themeMode == ThemeMode.LIGHT,
                            onClick = { onSetThemeMode(ThemeMode.LIGHT) },
                            modifier = Modifier.weight(1f)
                        )
                        ThemeOption(
                            label = "Dark",
                            icon = Icons.Rounded.DarkMode,
                            selected = settings.themeMode == ThemeMode.DARK,
                            onClick = { onSetThemeMode(ThemeMode.DARK) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                SettingsSectionTitle("Images & speech")
                SettingsCard {
                    MediaSettingRow(
                        icon = Icons.Rounded.Image,
                        label = "Default image model",
                        value = selectedImageModel?.name ?: settings.defaultImageModelId,
                        subtitle = selectedImageModel?.priceLabel?.takeIf { it.isNotBlank() },
                        contentDescription = "Change default image model",
                        onClick = { showImagePicker = true }
                    )
                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))
                    MediaSettingRow(
                        icon = Icons.Rounded.RecordVoiceOver,
                        label = "Read aloud",
                        value = "${selectedSpeechModel?.name ?: settings.speechModelId} · " +
                            selectedSpeechVoice.ifBlank { "provider default" },
                        subtitle = selectedSpeechModel?.priceLabel?.takeIf { it.isNotBlank() },
                        contentDescription = "Change read aloud model and voice",
                        onClick = { showSpeechSheet = true }
                    )
                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))
                    MediaSettingRow(
                        icon = Icons.Rounded.Mic,
                        label = "Dictation",
                        value = selectedTranscriptionModel?.name ?: settings.transcriptionModelId,
                        subtitle = selectedTranscriptionModel?.priceLabel?.takeIf { it.isNotBlank() },
                        contentDescription = "Change dictation model",
                        onClick = { showTranscriptionPicker = true }
                    )
                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))
                    Text(
                        text = "Image generation, read aloud, and dictation use OpenCode's inference media endpoints " +
                            "and bill your OpenCode Console balance at opencode.ai. Go plans don't cover them, and they " +
                            "need an API key for a workspace with Console credits.",
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                        color = scheme.onSurfaceVariant
                    )
                }

                SettingsSectionTitle("Data & privacy")
                SettingsCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Clear all conversations",
                                style = MaterialTheme.typography.titleSmall,
                                color = scheme.onSurface
                            )
                            Text(
                                text = "Delete every chat, message, and attachment on this device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { showClearConfirm = true }) {
                            Text("Clear", color = scheme.error)
                        }
                    }
                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))
                    Text(
                        text = "Conversations, attachments, and settings are stored locally on this device. " +
                            "When you send a message, its text and attachments are transmitted directly to OpenCode " +
                            "at opencode.ai. Nothing is sent anywhere else.",
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                        color = scheme.onSurfaceVariant
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BrandMark(size = 20.dp)
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = "Opencode Chat 1.1.0",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "Built for OpenCode Go · opencode.ai/inference/go",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }

    if (showModelPicker) {
        ModelPickerSheet(
            models = catalog,
            selectedModelId = settings.defaultModelId,
            refreshing = catalogRefreshing,
            error = catalogError,
            onSelect = onSetDefaultModel,
            onRetry = onRefreshCatalog,
            onDismiss = { showModelPicker = false }
        )
    }

    if (showImagePicker) {
        MediaModelPickerSheet(
            title = "Default image model",
            subtitle = "Billed to your OpenCode Console balance · Go plans don't cover image generation",
            models = imageModels,
            selectedModelId = selectedImageModel?.id ?: settings.defaultImageModelId,
            refreshing = mediaRefreshing,
            error = mediaError,
            onSelect = onSetDefaultImageModel,
            onRetry = onRefreshMedia,
            onDismiss = { showImagePicker = false },
            tagPrefix = "settings_image",
            sortByName = true
        )
    }

    if (showSpeechSheet) {
        SpeechSettingsSheet(
            models = speechModels,
            selectedModelId = selectedSpeechModel?.id ?: settings.speechModelId,
            voice = selectedSpeechVoice,
            refreshing = mediaRefreshing,
            error = mediaError,
            onApply = onSetSpeechSettings,
            onRetry = onRefreshMedia,
            onDismiss = { showSpeechSheet = false }
        )
    }

    if (showTranscriptionPicker) {
        MediaModelPickerSheet(
            title = "Dictation model",
            subtitle = "Transcribes microphone recordings · billed to your OpenCode Console balance",
            models = transcriptionModels,
            selectedModelId = selectedTranscriptionModel?.id ?: settings.transcriptionModelId,
            refreshing = mediaRefreshing,
            error = mediaError,
            onSelect = onSetTranscriptionModel,
            onRetry = onRefreshMedia,
            onDismiss = { showTranscriptionPicker = false },
            tagPrefix = "settings_transcription"
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = scheme.surfaceContainerHigh,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.DeleteSweep,
                    contentDescription = null,
                    tint = scheme.error
                )
            },
            title = { Text("Clear all conversations?") },
            text = {
                Text("This permanently deletes every chat, message, and attachment stored on this device. Your API key and settings are kept.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearAllConversations()
                    }
                ) {
                    Text("Delete all", color = scheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun MediaSettingRow(
    icon: ImageVector,
    label: String,
    value: String,
    subtitle: String?,
    contentDescription: String,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = scheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(scheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = scheme.onPrimaryContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = contentDescription,
                tint = scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SettingsSectionTitle(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.8.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 0.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun ConnectionStatusLine(state: ConnectionState, hasKey: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val extras = LocalExtraColors.current
    val (label, color) = when (state) {
        ConnectionState.Disconnected -> "Not connected" to scheme.outline
        ConnectionState.Checking -> "Checking connection…" to scheme.onSurfaceVariant
        ConnectionState.Connected -> "Connected" to extras.success
        is ConnectionState.Error -> "Connection issue" to scheme.error
    }
    Row(
        modifier = Modifier.padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (state is ConnectionState.Checking) {
            CircularProgressIndicator(
                modifier = Modifier.size(11.dp),
                strokeWidth = 1.6.dp,
                color = scheme.primary
            )
        } else {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(color, CircleShape)
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = if (!hasKey && state is ConnectionState.Disconnected) "Add your API key to connect" else label,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant
        )
    }
}

@Composable
private fun UsageSection(
    usageState: UsageUiState,
    checking: Boolean,
    onRefresh: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Go usage",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (checking) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = scheme.primary
                )
                Spacer(Modifier.width(8.dp))
            }
            IconButton(
                onClick = onRefresh,
                enabled = !checking,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Refresh usage",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        when (usageState) {
            UsageUiState.Idle -> Unit
            UsageUiState.Loading -> {
                Text(
                    text = "Checking your usage…",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }

            is UsageUiState.Error -> {
                Text(
                    text = "Usage isn't available right now.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }

            is UsageUiState.Success -> {
                val now = remember(usageState) { Instant.now() }
                UsageMeterBlock("5-hour limit", usageState.usage.rolling, now)
                UsageMeterBlock("Weekly limit", usageState.usage.weekly, now)
                UsageMeterBlock("Monthly limit", usageState.usage.monthly, now)
            }
        }
    }
}

@Composable
private fun UsageMeterBlock(label: String, meter: UsageMeter?, now: Instant) {
    val scheme = MaterialTheme.colorScheme
    val extras = LocalExtraColors.current
    if (meter == null) return
    val rateLimited = meter.status == "rate-limited"
    val barColor = when {
        rateLimited || meter.percent >= 95 -> scheme.error
        meter.percent >= 80 -> extras.warning
        else -> scheme.primary
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = usagePercentLabel(meter.percent),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (rateLimited) scheme.error else scheme.onSurface
            )
        }
        LinearProgressIndicator(
            progress = { clampPercent(meter.percent) },
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(50)),
            color = barColor,
            trackColor = scheme.surfaceContainerHighest
        )
        val resetText = formatResetTime(meter.resetsAt, now)
        if (resetText != null || rateLimited) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (rateLimited) {
                    Text(
                        text = "Limit reached",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.error,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (resetText != null) {
                    Text(
                        text = resetText,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeOption(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh,
        border = if (selected) BorderStroke(1.dp, scheme.primary.copy(alpha = 0.55f)) else null
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant
            )
        }
    }
}
