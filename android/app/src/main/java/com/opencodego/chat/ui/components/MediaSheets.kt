package com.opencodego.chat.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.opencodego.chat.data.model.ImageGenerationOptions
import com.opencodego.chat.data.model.ImageOptionChoices
import com.opencodego.chat.data.model.MediaModel
import com.opencodego.chat.data.model.normalizedFor
import com.opencodego.chat.data.model.summaryFor
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaModelPickerSheet(
    title: String,
    subtitle: String,
    models: List<MediaModel>,
    selectedModelId: String,
    refreshing: Boolean,
    error: String?,
    onSelect: (String) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    tagPrefix: String,
    sortByName: Boolean = false
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scheme = MaterialTheme.colorScheme
    val shown = remember(models, sortByName) {
        if (sortByName) models.sortedBy { it.name.lowercase(Locale.US) } else models
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = scheme.onSurface
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                if (refreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = scheme.primary
                    )
                } else {
                    IconButton(onClick = onRetry) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh models",
                            tint = scheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (!error.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Couldn't refresh. Showing the saved models.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onRetry) { Text("Retry") }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (shown.isEmpty()) {
                    item {
                        Text(
                            text = "No models available right now. Tap refresh to try again.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 28.dp)
                        )
                    }
                } else {
                    items(shown, key = { it.id }) { model ->
                        MediaModelRow(
                            model = model,
                            selected = model.id == selectedModelId,
                            onClick = {
                                onSelect(model.id)
                                onDismiss()
                            },
                            testTag = "${tagPrefix}_option_${model.id}"
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaModelRow(
    model: MediaModel,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) scheme.primaryContainer.copy(alpha = 0.62f) else Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 11.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = model.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = model.id,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (model.description.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = model.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(7.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (model.priceLabel.isNotBlank()) {
                        MediaTag(model.priceLabel, highlighted = true)
                    }
                    if (model.supportsImageReferences) {
                        MediaTag("Up to ${model.maxReferenceImages} references")
                    }
                    if (model.kind == com.opencodego.chat.data.model.MediaKind.SPEECH) {
                        MediaTag(model.outputMimeTypes.joinToString("/") { it.substringAfter('/').uppercase(Locale.US) }.take(28))
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (selected) "Selected model" else "Select ${model.name}",
                tint = if (selected) scheme.primary else scheme.outline,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(22.dp)
            )
        }
    }
}

@Composable
private fun MediaTag(text: String, highlighted: Boolean = false) {
    if (text.isBlank()) return
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(50),
        color = if (highlighted) scheme.primaryContainer else scheme.surfaceContainerHigh
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlighted) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ImageOptionsSheet(
    model: MediaModel,
    options: ImageGenerationOptions,
    onChange: (ImageGenerationOptions) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scheme = MaterialTheme.colorScheme
    val normalized = remember(model, options) { options.normalizedFor(model) }
    val choices: ImageOptionChoices = remember(model) { model.imageOptionChoices() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Image options",
                style = MaterialTheme.typography.titleLarge,
                color = scheme.onSurface
            )
            Text(
                text = "${model.name} · ${normalized.summaryFor(model)}",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            if (choices.aspectRatios.isNotEmpty()) {
                OptionSectionLabel("Aspect ratio")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (ratio in choices.aspectRatios) {
                        OptionChip(
                            label = ratio,
                            selected = normalized.aspectRatio == ratio,
                            testTag = "image_aspect_$ratio",
                            onClick = { onChange(normalized.copy(aspectRatio = ratio)) }
                        )
                    }
                }
            }
            if (choices.sizes.isNotEmpty()) {
                OptionSectionLabel(if (model.imageFamily == com.opencodego.chat.data.model.ImageApiFamily.OPENAI) "Size" else "Resolution")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (size in choices.sizes) {
                        OptionChip(
                            label = size,
                            selected = normalized.size == size,
                            testTag = "image_size_$size",
                            onClick = { onChange(normalized.copy(size = size)) }
                        )
                    }
                }
            }
            if (choices.qualities.isNotEmpty()) {
                OptionSectionLabel("Quality")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (quality in choices.qualities) {
                        OptionChip(
                            label = quality.replaceFirstChar { it.uppercase() },
                            selected = normalized.quality == quality,
                            testTag = "image_quality_$quality",
                            onClick = { onChange(normalized.copy(quality = quality)) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Image generation bills your OpenCode Console balance at opencode.ai — Go plans don't cover it.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.align(Alignment.End)
            ) {
                Text("Done")
            }
        }
    }
}

@Composable
private fun OptionSectionLabel(text: String) {
    Text(
        text = text.uppercase(Locale.US),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun OptionChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh,
        border = if (selected) BorderStroke(1.dp, scheme.primary.copy(alpha = 0.55f)) else null,
        modifier = Modifier.testTag(testTag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpeechSettingsSheet(
    models: List<MediaModel>,
    selectedModelId: String,
    voice: String,
    refreshing: Boolean,
    error: String?,
    onApply: (modelId: String, voice: String) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scheme = MaterialTheme.colorScheme
    var chosenModelId by rememberSaveable(selectedModelId) { mutableStateOf(selectedModelId) }
    var voiceInput by rememberSaveable(selectedModelId, voice) { mutableStateOf(voice) }
    val chosenModel = models.firstOrNull { it.id == chosenModelId } ?: models.firstOrNull()
    val suggestions = remember(chosenModel) { chosenModel?.voiceSuggestions().orEmpty() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Read aloud",
                        style = MaterialTheme.typography.titleLarge,
                        color = scheme.onSurface
                    )
                    Text(
                        text = "Choose a speech model and voice. Speech is billed to your OpenCode Console balance.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                if (refreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = scheme.primary
                    )
                } else {
                    IconButton(onClick = onRetry) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh speech models",
                            tint = scheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (!error.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Couldn't refresh. Showing the saved speech models.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.error
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OptionSectionLabel("Speech model")
                for (model in models) {
                    val selected = model.id == chosenModel?.id
                    Surface(
                        onClick = {
                            chosenModelId = model.id
                            voiceInput = model.recommendedVoice()
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) scheme.primaryContainer.copy(alpha = 0.62f) else Color.Transparent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("speech_model_${model.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = model.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = listOf(model.priceLabel, model.id).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = if (selected) "Selected speech model" else "Select ${model.name}",
                                tint = if (selected) scheme.primary else scheme.outline,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                OptionSectionLabel("Voice")
                OutlinedTextField(
                    value = voiceInput,
                    onValueChange = { voiceInput = it.take(120) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("speech_voice_input"),
                    label = { Text("Voice name or ID") },
                    placeholder = {
                        Text(chosenModel?.recommendedVoice()?.takeIf { it.isNotBlank() } ?: "Provider default")
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    supportingText = {
                        Text("Leave blank to use the default voice for ${chosenModel?.name ?: "the model"}.")
                    }
                )
                if (suggestions.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        for (suggestion in suggestions) {
                            OptionChip(
                                label = suggestion,
                                selected = voiceInput.trim() == suggestion,
                                testTag = "speech_voice_suggestion_${suggestion.replace(' ', '_')}",
                                onClick = { voiceInput = suggestion }
                            )
                        }
                    }
                }
                Text(
                    text = "Voices are provider-specific: e.g. eve for Grok, Kore for Gemini, af_heart for Kokoro and en_paul_neutral for Voxtral.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                )
            }
            Button(
                onClick = {
                    val model = chosenModel
                    if (model != null) {
                        onApply(model.id, model.resolveVoice(voiceInput))
                    }
                    onDismiss()
                },
                enabled = chosenModel != null,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(vertical = 10.dp)
                    .testTag("speech_voice_save")
            ) {
                Text("Save voice")
            }
        }
    }
}
