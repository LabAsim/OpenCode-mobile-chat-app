package com.opencodego.chat.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.opencodego.chat.data.model.Attachment
import com.opencodego.chat.data.model.AttachmentKind
import com.opencodego.chat.ui.ComposerMode
import com.opencodego.chat.ui.DictationState
import com.opencodego.chat.ui.theme.LocalExtraColors
import java.util.Locale

@Composable
fun Composer(
    value: String,
    attachments: List<Attachment>,
    isImporting: Boolean,
    isStreaming: Boolean,
    focusRequester: FocusRequester,
    onValueChange: (String) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onAttachClick: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    mode: ComposerMode = ComposerMode.CHAT,
    imageOptionsSummary: String? = null,
    dictationState: DictationState = DictationState.Idle,
    onModeChange: (ComposerMode) -> Unit = {},
    onImageOptionsClick: () -> Unit = {},
    onMicClick: () -> Unit = {},
    onCancelDictation: () -> Unit = {}
) {
    val scheme = MaterialTheme.colorScheme
    val extras = LocalExtraColors.current
    val dictating = dictationState !is DictationState.Idle
    val canSend = when (mode) {
        ComposerMode.CHAT -> (value.isNotBlank() || attachments.isNotEmpty()) && !isImporting && !dictating
        ComposerMode.IMAGE -> value.isNotBlank() && !isImporting && !dictating
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = extras.composerBackground,
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.75f)),
            shadowElevation = 2.dp
        ) {
            Column(
                modifier = Modifier.padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 6.dp)
            ) {
                ComposerModeRow(
                    mode = mode,
                    imageOptionsSummary = imageOptionsSummary,
                    enabled = !isStreaming && !dictating && !isImporting,
                    onModeChange = onModeChange,
                    onImageOptionsClick = onImageOptionsClick
                )
                Spacer(Modifier.height(6.dp))
                if (dictationState is DictationState.Recording) {
                    DictationStrip(
                        state = dictationState,
                        onCancel = onCancelDictation
                    )
                } else if (dictationState is DictationState.Transcribing) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = scheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Transcribing your recording…",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
                if (attachments.isNotEmpty() || isImporting) {
                    DraftAttachmentStrip(
                        attachments = attachments,
                        isImporting = isImporting,
                        onRemove = onRemoveAttachment
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp, max = 148.dp)
                        .focusRequester(focusRequester)
                        .testTag("composer_input"),
                    enabled = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary),
                    maxLines = 8,
                    decorationBox = { innerTextField ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (value.isEmpty()) {
                                Text(
                                    text = if (mode == ComposerMode.IMAGE) {
                                        "Describe the image you want to create…"
                                    } else {
                                        "Message OpenCode Go…"
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = scheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                            }
                            innerTextField()
                        }
                    }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onAttachClick,
                        enabled = !isImporting && !isStreaming && !dictating
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AttachFile,
                            contentDescription = if (mode == ComposerMode.IMAGE) {
                                "Add reference photos"
                            } else {
                                "Add photos or files"
                            },
                            tint = if (isImporting || isStreaming || dictating) {
                                scheme.onSurfaceVariant.copy(alpha = 0.35f)
                            } else {
                                scheme.onSurfaceVariant
                            }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    when (dictationState) {
                        is DictationState.Recording -> {
                            IconButton(
                                onClick = onMicClick,
                                modifier = Modifier.testTag("dictation_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Stop,
                                    contentDescription = "Stop recording",
                                    tint = scheme.error
                                )
                            }
                        }

                        DictationState.Transcribing -> {
                            Box(
                                modifier = Modifier.size(48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = scheme.primary
                                )
                            }
                        }

                        DictationState.Idle -> {
                            IconButton(
                                onClick = onMicClick,
                                enabled = !isStreaming && !isImporting,
                                modifier = Modifier.testTag("dictation_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Mic,
                                    contentDescription = "Dictate message",
                                    tint = if (isStreaming || isImporting) {
                                        scheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    } else {
                                        scheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                    if (isStreaming) {
                        FilledIconButton(
                            onClick = onStop,
                            modifier = Modifier.size(40.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = scheme.surfaceContainerHighest,
                                contentColor = scheme.onSurface
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = "Stop generating",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else {
                        FilledIconButton(
                            onClick = onSend,
                            enabled = canSend,
                            modifier = Modifier.size(40.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = scheme.primary,
                                contentColor = scheme.onPrimary,
                                disabledContainerColor = scheme.surfaceContainerHighest,
                                disabledContentColor = scheme.onSurfaceVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowUpward,
                                contentDescription = "Send message",
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComposerModeRow(
    mode: ComposerMode,
    imageOptionsSummary: String?,
    enabled: Boolean,
    onModeChange: (ComposerMode) -> Unit,
    onImageOptionsClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ModePill(
            label = "Chat",
            selected = mode == ComposerMode.CHAT,
            enabled = enabled,
            icon = null,
            onClick = { onModeChange(ComposerMode.CHAT) },
            modifier = Modifier.testTag("mode_chat")
        )
        ModePill(
            label = "Image",
            selected = mode == ComposerMode.IMAGE,
            enabled = enabled,
            icon = Icons.Rounded.Image,
            onClick = { onModeChange(ComposerMode.IMAGE) },
            modifier = Modifier.testTag("mode_image")
        )
        Spacer(Modifier.weight(1f))
        if (mode == ComposerMode.IMAGE && !imageOptionsSummary.isNullOrBlank()) {
            Surface(
                onClick = onImageOptionsClick,
                enabled = enabled,
                shape = RoundedCornerShape(50),
                color = scheme.surfaceContainerHigh,
                modifier = Modifier.testTag("image_options_button")
            ) {
                Row(
                    modifier = Modifier.padding(start = 9.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Image options",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = imageOptionsSummary,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ModePill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val alpha = if (enabled) 1f else 0.45f
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        color = if (selected) scheme.primaryContainer.copy(alpha = alpha) else scheme.surfaceContainerHigh.copy(alpha = alpha),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DictationStrip(
    state: DictationState.Recording,
    onCancel: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = scheme.errorContainer.copy(alpha = 0.6f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(scheme.error, CircleShape)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Recording ${formatElapsed(state.elapsedMs)} · tap stop to transcribe",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onCancel, modifier = Modifier.size(30.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Cancel recording",
                    tint = scheme.onErrorContainer,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

private fun formatElapsed(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
}

@Composable
private fun DraftAttachmentStrip(
    attachments: List<Attachment>,
    isImporting: Boolean,
    onRemove: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 2.dp, end = 2.dp, top = 2.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (attachments.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (attachment in attachments) {
                    if (attachment.kind == AttachmentKind.IMAGE) {
                        DraftImageThumbnail(
                            attachment = attachment,
                            onRemove = { onRemove(attachment.id) }
                        )
                    } else {
                        AttachmentFileChip(
                            attachment = attachment,
                            onRemove = { onRemove(attachment.id) }
                        )
                    }
                }
            }
        }
        if (isImporting) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Adding attachment…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachmentOptionsSheet(
    onDismiss: () -> Unit,
    onCamera: () -> Unit,
    onPhotos: () -> Unit,
    onFiles: () -> Unit,
    referenceOnly: Boolean = false
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp)
        ) {
            Text(
                text = if (referenceOnly) "Add reference photos" else "Add to your message",
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (referenceOnly) {
                    "Reference images guide image generation or editing. Up to 4 per prompt."
                } else {
                    "Photos, PDFs, Word documents, and text or code files are supported."
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))
            AttachmentOptionRow(
                icon = Icons.Rounded.PhotoCamera,
                title = "Take a photo",
                subtitle = if (referenceOnly) "Capture a reference with your camera" else "Capture with your camera",
                onClick = onCamera
            )
            AttachmentOptionRow(
                icon = Icons.Rounded.PhotoLibrary,
                title = "Photo library",
                subtitle = if (referenceOnly) "Choose reference photos from your device" else "Choose photos from your device",
                onClick = onPhotos
            )
            if (!referenceOnly) {
                AttachmentOptionRow(
                    icon = Icons.Rounded.FolderOpen,
                    title = "Files",
                    subtitle = "PDFs, Word docs, code and text files",
                    onClick = onFiles
                )
            }
        }
    }
}

@Composable
private fun AttachmentOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .background(scheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = scheme.onPrimaryContainer,
                modifier = Modifier.size(21.dp)
            )
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}
