package com.opencodego.chat.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class CommonFormattingTest {

    @Test
    fun bytesAreFormattedReadably() {
        assertEquals("0 B", formatBytes(0))
        assertEquals("512 B", formatBytes(512))
        assertEquals("1.5 KB", formatBytes(1536))
        assertEquals("2.5 MB", formatBytes((2.5 * 1024 * 1024).toLong()))
    }

    @Test
    fun tokenCountsUseThousandsSeparators() {
        assertEquals("0", formatTokenCount(0))
        assertEquals("999", formatTokenCount(999))
        assertEquals("1,234", formatTokenCount(1234))
        assertEquals("1,234,567", formatTokenCount(1234567))
    }

    @Test
    fun latencyIsFormattedByMagnitude() {
        assertEquals("950ms", formatLatency(950))
        assertEquals("1.5s", formatLatency(1500))
        assertEquals("59.0s", formatLatency(59_000))
        assertEquals("1m 5s", formatLatency(65_000))
    }

    @Test
    fun usagePercentAndClamp() {
        assertEquals("30%", usagePercentLabel(30.0))
        assertEquals("30.5%", usagePercentLabel(30.5))
        assertEquals(0f, clampPercent(-10.0), 0.0001f)
        assertEquals(0.5f, clampPercent(50.0), 0.0001f)
        assertEquals(1f, clampPercent(140.0), 0.0001f)
    }

    private fun epochAt(year: Int, month: Int, day: Int, hour: Int): Long {
        val zone = ZoneId.systemDefault()
        return LocalDate.of(year, month, day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    }

    @Test
    fun relativeTimeDescribesRecentChats() {
        val now = epochAt(2026, 12, 19, 15)
        assertEquals("Just now", relativeTime(now - 20_000, now))
        assertEquals("5m ago", relativeTime(now - 5 * 60_000, now))
        assertEquals("3h ago", relativeTime(epochAt(2026, 12, 19, 12), now))
        assertEquals("Yesterday", relativeTime(epochAt(2026, 12, 18, 12), now))
        assertEquals("4d ago", relativeTime(epochAt(2026, 12, 15, 12), now))
        assertEquals("Dec 9", relativeTime(epochAt(2026, 12, 9, 12), now))
        assertEquals("Dec 20, 2025", relativeTime(epochAt(2025, 12, 20, 12), now))
    }

    @Test
    fun conversationGroupsBucketByDayAndPin() {
        val now = epochAt(2026, 12, 19, 15)
        assertEquals(ConversationGroup.PINNED, conversationGroup(epochAt(2026, 1, 1, 12), now, pinned = true))
        assertEquals(ConversationGroup.TODAY, conversationGroup(epochAt(2026, 12, 19, 9), now))
        assertEquals(ConversationGroup.YESTERDAY, conversationGroup(epochAt(2026, 12, 18, 23), now))
        assertEquals(ConversationGroup.PREVIOUS_7_DAYS, conversationGroup(epochAt(2026, 12, 14, 12), now))
        assertEquals(ConversationGroup.PREVIOUS_7_DAYS, conversationGroup(epochAt(2026, 12, 12, 12), now))
        assertEquals(ConversationGroup.OLDER, conversationGroup(epochAt(2026, 12, 11, 12), now))
        assertNotEquals(ConversationGroup.PINNED, conversationGroup(epochAt(2026, 12, 19, 9), now, pinned = false))
    }

    @Test
    fun resetTimesAreFormattedRelativeToNow() {
        val now = Instant.parse("2026-12-19T10:00:00Z")
        assertNull(formatResetTime(null, now))
        assertNull(formatResetTime("not-a-date", now))
        assertEquals("Resetting now", formatResetTime("2026-12-19T09:59:00Z", now))
        assertEquals("Resets in under a minute", formatResetTime("2026-12-19T10:00:30Z", now))
        assertEquals("Resets in 1m", formatResetTime("2026-12-19T10:01:00Z", now))
        assertEquals("Resets in 30m", formatResetTime("2026-12-19T10:30:00Z", now))
        assertEquals("Resets in 2h 30m", formatResetTime("2026-12-19T12:30:00Z", now))
        val daysAway = formatResetTime("2026-12-22T10:00:00Z", now)!!
        assertTrue(daysAway.startsWith("Resets "))
        assertTrue(!daysAway.contains(" in "))
    }
}
