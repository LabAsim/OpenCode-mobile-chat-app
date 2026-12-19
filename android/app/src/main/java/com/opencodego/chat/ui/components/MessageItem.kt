package com.opencodego.chat.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.opencodego.chat.data.local.MessageEntity
import com.opencodego.chat.data.local.MessageRole
import com.opencodego.chat.data.local.MessageStatus
import com.opencodego.chat.data.model.Attachment
import com.opencodego.chat.ui.SpeechUiState
import com.opencodego.chat.ui.StreamingState
import com.opencodego.chat.ui.theme.LocalExtraColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun UserMessageItem(
    message: MessageEntity,
    isStreaming: Boolean,
    onFork: () -> Unit,
    onImageClick: (Attachment) -> Unit,
    onDownloadAttachment: (Attachment) -> Unit = {}
) {
    val extras = LocalExtraColors.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var copied by remember(message.id) { mutableStateOf(false) }
    val hasText = message.content.isNotBlank()
    val hasAttachments = message.attachments.isNotEmpty()

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End
    ) {
        Column(
            modifier = Modifier.widthIn(max = 358.dp),
            horizontalAlignment = Alignment.End
        ) {
            Surface(
                shape = RoundedCornerShape(
                    topStart = 20.dp,
                    topEnd = 20.dp,
                    bottomStart = 20.dp,
                    bottomEnd = 6.dp
                ),
                color = extras.userBubble
            ) {
                Column(modifier = Modifier.padding(if (hasAttachments) 6.dp else 0.dp)) {
                    if (hasAttachments) {
                        UserAttachments(
                            attachments = message.attachments,
                            onImageClick = onImageClick,
                            onDownloadAttachment = onDownloadAttachment,
                            modifier = Modifier.padding(2.dp)
                        )
                    }
                    if (hasText) {
                        SelectionContainer {
                            Text(
                                text = message.content,
                                modifier = Modifier.padding(
                                    horizontal = if (hasAttachments) 9.dp else 14.dp,
                                    vertical = if (hasAttachments) 8.dp else 10.dp
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                                color = extras.onUserBubble
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.padding(top = 2.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hasText) {
                    MessageActionButton(
                        icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = if (copied) "Message copied" else "Copy message",
                        tint = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        enabled = true,
                        onClick = {
                            clipboard.setText(AnnotatedString(message.content))
                            copied = true
                            scope.launch {
                                delay(1500)
                                copied = false
                            }
                        }
                    )
                }
                MessageActionButton(
                    icon = Icons.AutoMirrored.Rounded.CallSplit,
                    contentDescription = "Fork chat from this message",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    enabled = !isStreaming,
                    onClick = onFork
                )
            }
        }
    }
}

@Composable
fun StreamingAssistantMessage(
    state: StreamingState,
    modelName: String
) {
    AssistantMessageLayout(
        messageId = state.messageId,
        modelName = modelName,
        content = state.content,
        reasoning = state.reasoning,
        attachments = emptyList(),
        isStreaming = true,
        status = MessageStatus.COMPLETE,
        errorMessage = null,
        metaText = null,
        isLast = true,
        actionsEnabled = false,
        speechState = SpeechUiState.Idle,
        onImageClick = {},
        onDownloadAttachment = {},
        onDownloadCode = null,
        onSpeak = null,
        onToggleSpeechPlayback = null,
        onCloseSpeech = null,
        onDownloadSpeech = null,
        onCopy = null,
        onFork = null,
        onRegenerate = null
    )
}

@Composable
fun AssistantMessageItem(
    message: MessageEntity,
    modelName: String,
    isLast: Boolean,
    actionsEnabled: Boolean,
    onFork: () -> Unit,
    onRegenerate: () -> Unit,
    speechState: SpeechUiState = SpeechUiState.Idle,
    onImageClick: (Attachment) -> Unit = {},
    onDownloadAttachment: (Attachment) -> Unit = {},
    onDownloadCode: (String, String) -> Unit = { _, _ -> },
    onSpeak: () -> Unit = {},
    onToggleSpeechPlayback: () -> Unit = {},
    onCloseSpeech: () -> Unit = {},
    onDownloadSpeech: () -> Unit = {}
) {
    val meta = buildMessageMeta(message)
    AssistantMessageLayout(
        messageId = message.id,
        modelName = modelName,
        content = message.content,
        reasoning = message.reasoning,
        attachments = message.attachments,
        isStreaming = false,
        status = message.status,
        errorMessage = message.errorMessage,
        metaText = meta,
        isLast = isLast,
        actionsEnabled = actionsEnabled,
        speechState = speechState,
        onImageClick = onImageClick,
        onDownloadAttachment = onDownloadAttachment,
        onDownloadCode = onDownloadCode,
        onSpeak = onSpeak,
        onToggleSpeechPlayback = onToggleSpeechPlayback,
        onCloseSpeech = onCloseSpeech,
        onDownloadSpeech = onDownloadSpeech,
        onCopy = if (message.content.isNotBlank()) ({ message.content }) else null,
        onFork = onFork,
        onRegenerate = onRegenerate
    )
}

@Composable
private fun AssistantMessageLayout(
    messageId: String,
    modelName: String,
    content: String,
    reasoning: String,
    attachments: List<Attachment>,
    isStreaming: Boolean,
    status: String,
    errorMessage: String?,
    metaText: String?,
    isLast: Boolean,
    actionsEnabled: Boolean,
    speechState: SpeechUiState,
    onImageClick: (Attachment) -> Unit,
    onDownloadAttachment: (Attachment) -> Unit,
    onDownloadCode: ((String, String) -> Unit)?,
    onSpeak: (() -> Unit)?,
    onToggleSpeechPlayback: (() -> Unit)?,
    onCloseSpeech: (() -> Unit)?,
    onDownloadSpeech: (() -> Unit)?,
    onCopy: (() -> String)?,
    onFork: (() -> Unit)?,
    onRegenerate: (() -> Unit)?
) {
    val scheme = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var copied by remember(messageId) { mutableStateOf(false) }
    val hasAttachments = attachments.isNotEmpty()
    val isEmptyStopped = status == MessageStatus.STOPPED && content.isBlank() && reasoning.isBlank() &&
        errorMessage == null && !hasAttachments
    val hasBody = content.isNotBlank() || reasoning.isNotBlank() || errorMessage != null || isEmptyStopped || hasAttachments
    val showActionRow = !isStreaming && (hasBody || onFork != null)
    val speechForMessage: SpeechUiState? = when {
        isStreaming -> null
        speechState is SpeechUiState.Loading && speechState.messageId == messageId -> speechState
        speechState is SpeechUiState.Active && speechState.messageId == messageId -> speechState
        else -> null
    }
    val speechActive = speechForMessage != null

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AssistantAvatar(size = 24.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = modelName,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Column(modifier = Modifier.padding(start = 32.dp, top = 8.dp)) {
            if (reasoning.isNotBlank()) {
                ReasoningBlock(
                    messageId = messageId,
                    reasoning = reasoning,
                    isStreaming = isStreaming,
                    awaitingContent = content.isBlank() && !hasAttachments
                )
                if (content.isNotBlank() || errorMessage != null || hasAttachments) Spacer(Modifier.height(10.dp))
            }

            if (hasAttachments) {
                AssistantAttachments(
                    attachments = attachments,
                    onImageClick = onImageClick,
                    onDownloadAttachment = onDownloadAttachment
                )
                if (content.isNotBlank()) Spacer(Modifier.height(10.dp))
            }

            if (content.isNotBlank()) {
                SelectionContainer {
                    MarkdownContent(
                        text = content,
                        textColor = scheme.onSurface,
                        onDownloadCode = if (isStreaming) null else onDownloadCode
                    )
                }
            } else if (isStreaming && reasoning.isBlank()) {
                Row(
                    modifier = Modifier.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TypingDots()
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Thinking…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                }
            }

            if (isEmptyStopped) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.surfaceContainerLow
                ) {
                    Text(
                        text = "Response stopped.",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                }
            }

            if (errorMessage != null) {
                if (content.isNotBlank() || hasAttachments) Spacer(Modifier.height(10.dp))
                ErrorCard(
                    message = errorMessage,
                    onRetry = if (isLast && onRegenerate != null) onRegenerate else null
                )
            }

            if (speechForMessage != null) {
                Spacer(Modifier.height(8.dp))
                SpeechPlaybackBar(
                    state = speechForMessage,
                    onTogglePlayback = onToggleSpeechPlayback,
                    onClose = onCloseSpeech,
                    onDownload = onDownloadSpeech
                )
            }

            if (showActionRow) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onCopy != null) {
                        MessageActionButton(
                            icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = if (copied) "Response copied" else "Copy response",
                            tint = if (copied) scheme.primary else scheme.onSurfaceVariant,
                            enabled = actionsEnabled,
                            onClick = {
                                clipboard.setText(AnnotatedString(onCopy()))
                                copied = true
                                scope.launch {
                                    delay(1500)
                                    copied = false
                                }
                            }
                        )
                    }
                    if (onSpeak != null && content.isNotBlank()) {
                        MessageActionButton(
                            icon = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = "Read response aloud",
                            tint = if (speechActive) scheme.primary else scheme.onSurfaceVariant,
                            enabled = actionsEnabled,
                            onClick = onSpeak
                        )
                    }
                    if (onFork != null) {
                        MessageActionButton(
                            icon = Icons.AutoMirrored.Rounded.CallSplit,
                            contentDescription = "Fork chat from this message",
                            tint = scheme.onSurfaceVariant,
                            enabled = actionsEnabled,
                            onClick = onFork
                        )
                    }
                    if (isLast && onRegenerate != null && errorMessage == null) {
                        MessageActionButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Regenerate response",
                            tint = scheme.onSurfaceVariant,
                            enabled = actionsEnabled,
                            onClick = onRegenerate
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (!metaText.isNullOrBlank()) {
                        Text(
                            text = metaText,
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeechPlaybackBar(
    state: SpeechUiState,
    onTogglePlayback: (() -> Unit)?,
    onClose: (() -> Unit)?,
    onDownload: (() -> Unit)?
) {
    val scheme = MaterialTheme.colorScheme
    when (state) {
        SpeechUiState.Idle -> Unit
        is SpeechUiState.Loading -> {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = scheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = scheme.primary
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Preparing audio…",
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.onSurface
                        )
                        Text(
                            text = "${state.modelName} · ${state.voice}",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { onClose?.invoke() }, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Hide audio player",
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        is SpeechUiState.Active -> {
            val progress = if (state.durationMs > 0) {
                (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = scheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { onTogglePlayback?.invoke() },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.isPlaying) "Pause audio" else "Resume audio",
                                tint = scheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Read aloud · ${state.voice}",
                                style = MaterialTheme.typography.labelLarge,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${state.modelName} · ${formatAudioTime(state.positionMs)} / ${formatAudioTime(state.durationMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onDownload?.invoke() },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Download audio",
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = { onClose?.invoke() },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Hide audio player",
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(50)),
                        color = scheme.primary,
                        trackColor = scheme.surfaceContainerHighest
                    )
                }
            }
        }
    }
}

private fun formatAudioTime(ms: Int): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
}

@Composable
private fun ReasoningBlock(
    messageId: String,
    reasoning: String,
    isStreaming: Boolean,
    awaitingContent: Boolean
) {
    val extras = LocalExtraColors.current
    val scheme = MaterialTheme.colorScheme
    var expanded by remember(messageId) { mutableStateOf(false) }

    LaunchedEffect(isStreaming, awaitingContent, reasoning.isNotEmpty()) {
        if (isStreaming && awaitingContent && reasoning.isNotEmpty()) {
            expanded = true
        } else if (isStreaming && !awaitingContent) {
            expanded = false
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = extras.reasoningBackground
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Psychology,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = if (isStreaming && awaitingContent) "Thinking…" else "Reasoning",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (isStreaming && awaitingContent) {
                    TypingDots(modifier = Modifier.padding(end = 6.dp))
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Hide reasoning" else "Show reasoning",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            if (expanded) {
                SelectionContainer {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                    ) {
                        MarkdownContent(
                            text = reasoning,
                            textColor = scheme.onSurfaceVariant.copy(alpha = 0.92f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorCard(message: String, onRetry: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = scheme.errorContainer
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 11.dp, bottom = 6.dp)) {
            Row {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = scheme.onErrorContainer,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Response failed",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.onErrorContainer
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onErrorContainer
                    )
                }
            }
            if (onRetry != null) {
                TextButton(
                    onClick = onRetry,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = scheme.onErrorContainer
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(text = "Retry", color = scheme.onErrorContainer)
                }
            }
        }
    }
}

@Composable
fun MessageActionButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(36.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint.copy(alpha = 0.88f) else tint.copy(alpha = 0.32f),
            modifier = Modifier.size(17.dp)
        )
    }
}

@Composable
fun TypingDots(
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary
) {
    val transition = rememberInfiniteTransition(label = "typing")
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (index in 0..2) {
            val alpha by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 550, delayMillis = index * 160, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "dot$index"
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .alpha(alpha)
                    .clip(CircleShape)
                    .background(tint)
            )
        }
    }
}

private fun buildMessageMeta(message: MessageEntity): String? {
    val parts = mutableListOf<String>()
    message.latencyMs?.let { if (it > 0) parts += formatLatency(it) }
    val totalTokens = (message.inputTokens ?: 0) + (message.outputTokens ?: 0)
    if (totalTokens > 0) parts += "${formatTokenCount(totalTokens)} tokens"
    val cost = message.costUsd
    if (cost != null && cost > 0.00005) parts += String.format(Locale.US, "$%.4f", cost)
    if (message.status == MessageStatus.STOPPED) parts += "Stopped"
    if (message.status == MessageStatus.ERROR) parts += "Failed"
    return parts.joinToString(" · ").ifBlank { null }
}
