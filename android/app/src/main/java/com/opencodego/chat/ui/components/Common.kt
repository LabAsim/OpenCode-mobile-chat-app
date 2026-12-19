package com.opencodego.chat.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.opencodego.chat.ui.theme.LocalExtraColors
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max

@Composable
fun BrandMark(modifier: Modifier = Modifier, size: Dp = 36.dp, cornerFraction: Float = 0.3f) {
    val extras = LocalExtraColors.current
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * cornerFraction))
            .background(extras.brandGradient),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(size * 0.56f)
        )
    }
}

@Composable
fun AssistantAvatar(size: Dp = 26.dp) {
    BrandMark(size = size, cornerFraction = 0.5f)
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
}

fun formatTokenCount(tokens: Int): String {
    val digits = tokens.toString()
    val builder = StringBuilder()
    for ((index, ch) in digits.withIndex()) {
        if (index > 0 && (digits.length - index) % 3 == 0) builder.append(',')
        builder.append(ch)
    }
    return builder.toString()
}

fun formatLatency(ms: Long): String {
    return when {
        ms < 1000 -> "${ms}ms"
        ms < 60_000 -> String.format(Locale.US, "%.1fs", ms / 1000.0)
        else -> {
            val totalSeconds = ms / 1000
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            "${minutes}m ${seconds}s"
        }
    }
}

fun relativeTime(epochMs: Long, now: Long = System.currentTimeMillis()): String {
    val zone = ZoneId.systemDefault()
    val date = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val diff = (now - epochMs).coerceAtLeast(0)
    val days = ChronoUnit.DAYS.between(date, today)
    return when {
        days == 0L && diff < 60_000 -> "Just now"
        days == 0L && diff < 3_600_000 -> "${diff / 60_000}m ago"
        days == 0L -> "${diff / 3_600_000}h ago"
        days == 1L -> "Yesterday"
        days in 2..6 -> "${days}d ago"
        date.year == today.year -> date.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
        else -> date.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US))
    }
}

enum class ConversationGroup(val label: String) {
    PINNED("Pinned"),
    TODAY("Today"),
    YESTERDAY("Yesterday"),
    PREVIOUS_7_DAYS("Previous 7 days"),
    OLDER("Older")
}

fun conversationGroup(updatedAt: Long, now: Long = System.currentTimeMillis(), pinned: Boolean = false): ConversationGroup {
    if (pinned) return ConversationGroup.PINNED
    val zone = ZoneId.systemDefault()
    val date: LocalDate = Instant.ofEpochMilli(updatedAt).atZone(zone).toLocalDate()
    val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(date, today)
    return when {
        days <= 0 -> ConversationGroup.TODAY
        days == 1L -> ConversationGroup.YESTERDAY
        days in 2..7 -> ConversationGroup.PREVIOUS_7_DAYS
        else -> ConversationGroup.OLDER
    }
}

/** Formats an ISO-8601 reset timestamp as a short relative or calendar time. */
fun formatResetTime(iso: String?, now: Instant = Instant.now()): String? {
    if (iso.isNullOrBlank()) return null
    val reset = runCatching { Instant.parse(iso) }.getOrNull() ?: return null
    val duration = Duration.between(now, reset)
    if (duration.isNegative) return "Resetting now"
    val totalMinutes = duration.toMinutes()
    return when {
        totalMinutes < 1 -> "Resets in under a minute"
        totalMinutes < 60 -> "Resets in ${totalMinutes}m"
        totalMinutes < 24 * 60 -> {
            val hours = totalMinutes / 60
            val minutes = totalMinutes % 60
            "Resets in ${hours}h ${minutes}m"
        }

        else -> "Resets " + reset.atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US))
    }
}

fun usagePercentLabel(percent: Double): String =
    if (percent % 1.0 == 0.0) "${percent.toInt()}%" else String.format(Locale.US, "%.1f%%", percent)

fun clampPercent(percent: Double): Float = max(0.0, minOf(percent, 100.0)).toFloat() / 100f
