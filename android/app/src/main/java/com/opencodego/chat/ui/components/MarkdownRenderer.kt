package com.opencodego.chat.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opencodego.chat.ui.markdown.InlinePalette
import com.opencodego.chat.ui.markdown.MarkdownBlock
import com.opencodego.chat.ui.markdown.MarkdownParser
import com.opencodego.chat.ui.markdown.TableAlign
import com.opencodego.chat.ui.markdown.buildMarkdownInline
import com.opencodego.chat.ui.theme.LocalExtraColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MarkdownContent(
    text: String,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    onDownloadCode: ((fileName: String, content: String) -> Unit)? = null
) {
    val blocks = remember(text) { MarkdownParser.parse(text) }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        for (block in blocks) {
            when (block) {
                is MarkdownBlock.Paragraph -> InlineMarkdownText(
                    text = block.text,
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp),
                    color = textColor
                )

                is MarkdownBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge.copy(
                            fontSize = 23.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold
                        )

                        2 -> MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold
                        )

                        3 -> MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold
                        )

                        else -> MaterialTheme.typography.titleSmall.copy(
                            fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold
                        )
                    }
                    InlineMarkdownText(
                        text = block.text,
                        style = style,
                        color = textColor,
                        modifier = Modifier.padding(top = if (block.level <= 2) 4.dp else 2.dp)
                    )
                }

                is MarkdownBlock.Code -> CodeBlock(
                    language = block.language,
                    code = block.code,
                    fileName = block.fileName,
                    onDownloadCode = onDownloadCode
                )
                is MarkdownBlock.BulletList -> BulletList(block.items, textColor)
                is MarkdownBlock.OrderedList -> OrderedList(block.start, block.items, textColor)
                is MarkdownBlock.Quote -> QuoteBlock(block.text, textColor)
                is MarkdownBlock.Table -> TableBlock(block, textColor)
                MarkdownBlock.Divider -> HorizontalDivider(
                    modifier = Modifier.padding(vertical = 2.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
            }
        }
    }
}

@Composable
fun InlineMarkdownText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null
) {
    val extras = LocalExtraColors.current
    val scheme = MaterialTheme.colorScheme
    val palette = InlinePalette(
        codeText = extras.inlineCodeText,
        codeBackground = extras.inlineCodeBackground,
        linkColor = scheme.primary
    )
    val annotated = remember(text, palette) { buildMarkdownInline(text, palette) }
    val resolvedColor = when {
        color != Color.Unspecified -> color
        style.color != Color.Unspecified -> style.color
        else -> scheme.onSurface
    }
    Text(
        text = annotated,
        modifier = modifier,
        color = resolvedColor,
        style = style,
        textAlign = textAlign
    )
}

@Composable
private fun CodeBlock(
    language: String?,
    code: String,
    fileName: String? = null,
    onDownloadCode: ((fileName: String, content: String) -> Unit)? = null
) {
    val extras = LocalExtraColors.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var copied by remember(code) { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val suggestedName = remember(language, fileName) { MarkdownParser.suggestedFileName(language, fileName) }
    val headerLabel = fileName?.takeIf { it.isNotBlank() }
        ?: (language?.takeIf { it.isNotBlank() } ?: "code").uppercase()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(extras.codeBackground)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(extras.codeHeader)
                .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = headerLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = 0.8.sp,
                    fontFamily = FontFamily.Monospace
                ),
                color = extras.codeText.copy(alpha = 0.65f),
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            if (onDownloadCode != null) {
                IconButton(
                    onClick = { onDownloadCode(suggestedName, code) },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = "Download code file",
                        tint = extras.codeText.copy(alpha = 0.72f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            IconButton(
                onClick = {
                    clipboard.setText(AnnotatedString(code))
                    copied = true
                    scope.launch {
                        delay(1600)
                        copied = false
                    }
                },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = if (copied) "Code copied" else "Copy code",
                    tint = if (copied) extras.brandStart else extras.codeText.copy(alpha = 0.72f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            Text(
                text = code,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                style = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp
                ),
                color = extras.codeText,
                softWrap = false
            )
        }
    }
}

@Composable
private fun BulletList(items: List<com.opencodego.chat.ui.markdown.ListItem>, textColor: Color) {
    val bullets = listOf("•", "◦", "▪")
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        items.forEach { item ->
            val level = item.level.coerceAtMost(5)
            Row(modifier = Modifier.padding(start = (level * 16).dp)) {
                if (item.checked != null) {
                    Icon(
                        imageVector = if (item.checked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                        contentDescription = if (item.checked) "Checked" else "Unchecked",
                        tint = if (item.checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(19.dp)
                    )
                } else {
                    Text(
                        text = bullets[level % bullets.size],
                        modifier = Modifier.width(20.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(6.dp))
                InlineMarkdownText(
                    text = item.text,
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
                    color = textColor,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun OrderedList(start: Int, items: List<com.opencodego.chat.ui.markdown.ListItem>, textColor: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        items.forEachIndexed { index, item ->
            val level = item.level.coerceAtMost(5)
            Row(modifier = Modifier.padding(start = (level * 16).dp)) {
                Text(
                    text = "${start + index}.",
                    modifier = Modifier.widthIn(min = 24.dp).padding(start = 2.dp, end = 6.dp),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                InlineMarkdownText(
                    text = item.text,
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
                    color = textColor,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun QuoteBlock(text: String, textColor: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
        )
        Spacer(Modifier.width(11.dp))
        InlineMarkdownText(
            text = text,
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun TableBlock(table: MarkdownBlock.Table, textColor: Color) {
    val scheme = MaterialTheme.colorScheme
    val widths = remember(table) {
        table.headers.indices.map { column ->
            val maxLength = (listOf(table.headers[column]) + table.rows.map { it.getOrElse(column) { "" } })
                .maxOfOrNull { it.length } ?: 8
            (maxLength.coerceIn(8, 26) * 8 + 24).dp
        }
    }
    val shape = RoundedCornerShape(12.dp)

    Column(
        modifier = Modifier
            .horizontalScroll(rememberScrollState())
            .clip(shape)
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant, shape)
    ) {
        Row(modifier = Modifier.background(scheme.surfaceContainerHigh)) {
            table.headers.forEachIndexed { column, header ->
                val align = table.alignments.getOrElse(column) { TableAlign.LEFT }
                InlineMarkdownText(
                    text = header,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = textColor,
                    textAlign = align.toTextAlign(),
                    modifier = Modifier
                        .width(widths.getOrElse(column) { 140.dp })
                        .padding(horizontal = 10.dp, vertical = 9.dp)
                )
            }
        }
        table.rows.forEachIndexed { rowIndex, row ->
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.75f))
            Row(
                modifier = Modifier.background(
                    if (rowIndex % 2 == 1) scheme.surfaceContainerLowest.copy(alpha = 0.6f) else Color.Transparent
                )
            ) {
                table.headers.indices.forEach { column ->
                    val align = table.alignments.getOrElse(column) { TableAlign.LEFT }
                    InlineMarkdownText(
                        text = row.getOrElse(column) { "" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = textColor,
                        textAlign = align.toTextAlign(),
                        modifier = Modifier
                            .width(widths.getOrElse(column) { 140.dp })
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

private fun TableAlign.toTextAlign(): TextAlign = when (this) {
    TableAlign.LEFT -> TextAlign.Start
    TableAlign.CENTER -> TextAlign.Center
    TableAlign.RIGHT -> TextAlign.End
}
