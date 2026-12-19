package com.opencodego.chat.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.compose.rememberAsyncImagePainter
import com.opencodego.chat.data.model.Attachment
import com.opencodego.chat.data.model.AttachmentKind
import java.io.File

fun attachmentFile(context: android.content.Context, attachment: Attachment): File =
    File(context.filesDir, attachment.localPath)

fun attachmentKindLabel(attachment: Attachment): String = when (attachment.kind) {
    AttachmentKind.IMAGE -> "Image"
    AttachmentKind.PDF -> "PDF"
    AttachmentKind.DOCX -> "Word document"
    AttachmentKind.TEXT -> attachment.fileName.substringAfterLast('.', "Text").uppercase() + " file"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UserAttachments(
    attachments: List<Attachment>,
    onImageClick: (Attachment) -> Unit,
    modifier: Modifier = Modifier,
    onDownloadAttachment: ((Attachment) -> Unit)? = null
) {
    if (attachments.isEmpty()) return
    val context = LocalContext.current
    val images = attachments.filter { it.kind == AttachmentKind.IMAGE }
    val files = attachments.filter { it.kind != AttachmentKind.IMAGE }
    val imageSize = if (images.size == 1) 210.dp else 104.dp
    val imageHeight = if (images.size == 1) 160.dp else 104.dp

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (images.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (image in images) {
                    Box(
                        modifier = Modifier
                            .width(imageSize)
                            .height(imageHeight)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { onImageClick(image) }
                    ) {
                        AsyncImage(
                            model = attachmentFile(context, image),
                            contentDescription = "Attached photo ${image.fileName}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (onDownloadAttachment != null) {
                            DownloadBadge(
                                contentDescription = "Download ${image.fileName}",
                                onClick = { onDownloadAttachment(image) },
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(6.dp)
                            )
                        }
                    }
                }
            }
        }
        if (files.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (file in files) {
                    AttachmentFileChip(
                        attachment = file,
                        onDownload = onDownloadAttachment?.let { download -> { download(file) } }
                    )
                }
            }
        }
    }
}

/** Image attachments generated by an image model, shown under the assistant reply. */
@Composable
fun AssistantAttachments(
    attachments: List<Attachment>,
    onImageClick: (Attachment) -> Unit,
    onDownloadAttachment: (Attachment) -> Unit,
    modifier: Modifier = Modifier
) {
    val images = attachments.filter { it.kind == AttachmentKind.IMAGE }
    if (images.isEmpty()) return
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (image in images) {
            GeneratedImageCard(
                attachment = image,
                onImageClick = { onImageClick(image) },
                onDownload = { onDownloadAttachment(image) }
            )
        }
    }
}

@Composable
private fun GeneratedImageCard(
    attachment: Attachment,
    onImageClick: () -> Unit,
    onDownload: () -> Unit
) {
    val context = LocalContext.current
    val file = remember(attachment.localPath) { attachmentFile(context, attachment) }
    val painter = rememberAsyncImagePainter(model = file)
    val intrinsic = painter.intrinsicSize
    val ratio = if (
        intrinsic != Size.Unspecified &&
        intrinsic.width.isFinite() && intrinsic.height.isFinite() &&
        intrinsic.width > 0f && intrinsic.height > 0f
    ) {
        (intrinsic.width / intrinsic.height).coerceIn(0.62f, 2.2f)
    } else {
        1f
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onImageClick)
    ) {
        AsyncImage(
            model = file,
            contentDescription = "Generated image ${attachment.fileName}",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
        DownloadBadge(
            contentDescription = "Download ${attachment.fileName}",
            onClick = onDownload,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp)
        )
    }
}

@Composable
fun DownloadBadge(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.58f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Download,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
fun AttachmentFileChip(
    attachment: Attachment,
    modifier: Modifier = Modifier,
    onRemove: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null
) {
    Surface(
        modifier = modifier.widthIn(max = 248.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.padding(
                start = 10.dp,
                end = if (onRemove != null || onDownload != null) 4.dp else 12.dp,
                top = 8.dp,
                bottom = 8.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AttachmentKindIcon(attachment, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = attachment.fileName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${attachmentKindLabel(attachment)} · ${formatBytes(attachment.sizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            if (onDownload != null) {
                IconButton(onClick = onDownload, modifier = Modifier.size(30.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = "Download ${attachment.fileName}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
            if (onRemove != null) {
                IconButton(onClick = onRemove, modifier = Modifier.size(30.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Remove ${attachment.fileName}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun AttachmentKindIcon(attachment: Attachment, modifier: Modifier = Modifier) {
    val icon: ImageVector = when (attachment.kind) {
        AttachmentKind.IMAGE -> Icons.Rounded.Image
        AttachmentKind.PDF -> Icons.Rounded.PictureAsPdf
        AttachmentKind.DOCX -> Icons.Rounded.Description
        AttachmentKind.TEXT -> Icons.Rounded.Code
    }
    Icon(
        imageVector = icon,
        contentDescription = attachmentKindLabel(attachment),
        tint = MaterialTheme.colorScheme.primary,
        modifier = modifier
    )
}

@Composable
fun DraftImageThumbnail(
    attachment: Attachment,
    onRemove: () -> Unit,
    size: Dp = 64.dp
) {
    val context = LocalContext.current
    Box(modifier = Modifier.size(size)) {
        AsyncImage(
            model = attachmentFile(context, attachment),
            contentDescription = "Attached photo ${attachment.fileName}",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(2.dp)
                .size(22.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.88f))
                .clickable { onRemove() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Remove ${attachment.fileName}",
                tint = MaterialTheme.colorScheme.inverseOnSurface,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@Composable
fun FullScreenImageViewer(
    attachment: Attachment,
    onDismiss: () -> Unit,
    onDownload: (() -> Unit)? = null
) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        ) {
            AsyncImage(
                model = attachmentFile(context, attachment),
                contentDescription = attachment.fileName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 56.dp, bottom = 48.dp)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close photo",
                    tint = Color.White
                )
            }
            Text(
                text = attachment.fileName,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.82f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 18.dp, end = 150.dp, top = 14.dp, bottom = 14.dp)
            )
            if (onDownload != null) {
                Surface(
                    onClick = onDownload,
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.16f),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 12.dp, top = 8.dp, bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Download ${attachment.fileName}",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Download",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}
