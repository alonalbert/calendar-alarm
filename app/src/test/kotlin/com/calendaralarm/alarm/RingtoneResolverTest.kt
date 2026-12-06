package com.calendaralarm.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RingtoneResolverTest {

    private val ringtones = listOf(
        "Blue Moon" to "content://alarm/blue_moon",
        "Moon" to "content://alarm/moon",
        "Moonlight" to "content://alarm/moonlight",
        "Morning Dew" to "content://alarm/morning_dew",
        "Morning Sun" to "content://alarm/morning_sun",
    )

    @Test
    fun matchesExactCaseInsensitiveFirst() {
        assertEquals("content://alarm/blue_moon", AndroidRingtoneResolver.matchRingtoneUri("blue moon", ringtones))
        assertEquals("content://alarm/moon", AndroidRingtoneResolver.matchRingtoneUri("MOON", ringtones))
    }

    @Test
    fun matchesUniquePrefixWhenNoExactMatch() {
        assertEquals("content://alarm/blue_moon", AndroidRingtoneResolver.matchRingtoneUri("blue", ringtones))
    }

    @Test
    fun returnsNullForAmbiguousPrefix() {
        assertNull(AndroidRingtoneResolver.matchRingtoneUri("Morning", ringtones))
    }

    @Test
    fun matchesUniqueContainsWhenNoPrefixMatch() {
        assertEquals("content://alarm/morning_dew", AndroidRingtoneResolver.matchRingtoneUri("Dew", ringtones))
    }

    @Test
    fun returnsNullForBlankOrUnmatchedQuery() {
        assertNull(AndroidRingtoneResolver.matchRingtoneUri("", ringtones))
        assertNull(AndroidRingtoneResolver.matchRingtoneUri("   ", ringtones))
        assertNull(AndroidRingtoneResolver.matchRingtoneUri("Nonexistent", ringtones))
    }
}
