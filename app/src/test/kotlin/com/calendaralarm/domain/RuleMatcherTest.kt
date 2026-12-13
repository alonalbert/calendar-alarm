package com.calendaralarm.domain

import com.calendaralarm.data.db.AlarmRuleEntity
import com.calendaralarm.data.db.MatchType.CONTAINS
import com.calendaralarm.data.db.MatchType.EXACT
import com.calendaralarm.data.db.MatchType.REGEX
import com.calendaralarm.data.db.MatchType.STARTS_WITH
import com.calendaralarm.data.settings.GlobalSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

class RuleMatcherTest {

    private val matcher = RuleMatcher()
    private val defaultSettings = GlobalSettings(
        defaultLeadTime = 10.minutes,
        defaultRingtoneUri = "content://alarm/default",
        defaultPreAlarmNotification = 15.minutes,
    )

    @Test
    fun containsMatchRespectsCaseSensitivity() {
        val insensitive = AlarmRuleEntity(id = 1, pattern = "standup", matchType = CONTAINS, caseSensitive = false)
        val sensitive = AlarmRuleEntity(id = 2, pattern = "standup", matchType = CONTAINS, caseSensitive = true)

        assertTrue(matcher.matches("Daily Standup", insensitive))
        assertFalse(matcher.matches("Daily Standup", sensitive))
        assertTrue(matcher.matches("daily standup", sensitive))
    }

    @Test
    fun regexStartsWithAndExactModesWork() {
        val regexRule = AlarmRuleEntity(id = 1, pattern = "^Flight\\s+[A-Z]{2}\\d+", matchType = REGEX)
        val startsWithRule = AlarmRuleEntity(id = 2, pattern = "1:1", matchType = STARTS_WITH)
        val exactRule = AlarmRuleEntity(id = 3, pattern = "Dentist", matchType = EXACT)

        assertTrue(matcher.matches("Flight UA123 to SFO", regexRule))
        assertFalse(matcher.matches("My Flight to NYC", regexRule))

        assertTrue(matcher.matches("1:1 with Alex", startsWithRule))
        assertFalse(matcher.matches("Weekly 1:1", startsWithRule))

        assertTrue(matcher.matches("dentist", exactRule))
        assertFalse(matcher.matches("Dentist Appointment", exactRule))
    }

    @Test
    fun invalidRegexReturnsFalseWithoutThrowing() {
        val badRegex = AlarmRuleEntity(id = 1, pattern = "[unclosed(", matchType = REGEX)
        assertFalse(matcher.matches("Anything", badRegex))
        assertNotNull(matcher.validatePattern("[unclosed(", REGEX))
        assertNull(matcher.validatePattern("^Standup$", REGEX))
    }

    @Test
    fun highestPriorityRuleWinsAndResolvesOverridesVsDefaults() {
        val lowPriority = AlarmRuleEntity(
            id = 1,
            name = "General",
            pattern = "Meeting",
            priority = 2,
            leadTimeMinutes = 5,
            ringtoneUri = "content://alarm/low",
            preAlarmNotificationMinutes = 5,
        )
        val highPriority = AlarmRuleEntity(
            id = 2,
            name = "Urgent",
            pattern = "Urgent",
            priority = 0,
            leadTimeMinutes = 30,
            ringtoneUri = null, // inherit global default
            preAlarmNotificationMinutes = 0, // explicitly disable pre-alarm
            snoozeDurationMinutes = 12,
        )
        val disabledHighest = AlarmRuleEntity(
            id = 3,
            name = "Disabled",
            pattern = "Urgent",
            priority = -1,
            enabled = false,
            leadTimeMinutes = 60,
        )

        val resolved = matcher.findBestMatch(
            title = "Urgent Architecture Meeting",
            orderedRules = listOf(lowPriority, highPriority, disabledHighest),
            settings = defaultSettings,
        )

        assertNotNull(resolved)
        assertEquals(2L, resolved!!.rule.id)
        assertEquals(30.minutes, resolved.leadTime)
        assertEquals("content://alarm/default", resolved.ringtoneUri)
        assertEquals(Duration.ZERO, resolved.preAlarmNotification)
        assertEquals(12.minutes, resolved.snoozeDuration)
    }

    @Test
    fun ruleWithoutOverridesInheritsAllGlobalDefaults() {
        val rule = AlarmRuleEntity(id = 1, pattern = "Standup")
        val resolved = matcher.findBestMatch("Team Standup", listOf(rule), defaultSettings)

        assertNotNull(resolved)
        assertEquals(10.minutes, resolved!!.leadTime)
        assertEquals("content://alarm/default", resolved.ringtoneUri)
        assertEquals(15.minutes, resolved.preAlarmNotification)
        assertNull(resolved.snoozeDuration)
    }

    @Test
    fun autocompletePrioritizesPrefixMatchesAndRespectsCaseSensitivity() {
        val titles = listOf(
            "Daily Standup",
            "Standup - Engineering",
            "standup notes",
            "Team Lunch",
        )

        assertEquals(
            listOf("Standup - Engineering", "standup notes", "Daily Standup"),
            matcher.autocompleteTitles(titles, "stand", CONTAINS, caseSensitive = false),
        )
        assertEquals(
            listOf("Standup - Engineering", "Daily Standup"),
            matcher.autocompleteTitles(titles, "Stand", CONTAINS, caseSensitive = true),
        )
        assertEquals(
            emptyList<String>(),
            matcher.autocompleteTitles(titles, "   ", CONTAINS, caseSensitive = false),
        )
    }

    @Test
    fun autocompleteSupportsExactStartsWithAndRegexModes() {
        val titles = listOf(
            "Daily Standup",
            "Standup Sync",
            "Flight UA123",
            "My Flight",
        )

        // EXACT suggests partial substring matches so users can pick a full title
        assertEquals(
            listOf("Standup Sync", "Daily Standup"),
            matcher.autocompleteTitles(titles, "Stand", EXACT, caseSensitive = false),
        )
        // STARTS_WITH only suggests prefix matches
        assertEquals(
            listOf("Standup Sync"),
            matcher.autocompleteTitles(titles, "Stand", STARTS_WITH, caseSensitive = false),
        )
        // REGEX matches valid regex and safely returns empty for incomplete/invalid regex
        assertEquals(
            listOf("Flight UA123"),
            matcher.autocompleteTitles(titles, "^Flight\\s+UA\\d+", REGEX, caseSensitive = false),
        )
        assertEquals(
            emptyList<String>(),
            matcher.autocompleteTitles(titles, "[unclosed(", REGEX, caseSensitive = false),
        )
    }

    @Test
    fun autocompleteRespectsMaxResultsLimit() {
        val titles = (1..20).map { "Meeting $it" }
        val results = matcher.autocompleteTitles(titles, "Meeting", CONTAINS, caseSensitive = false, maxResults = 5)
        assertEquals(5, results.size)
        assertEquals(listOf("Meeting 1", "Meeting 2", "Meeting 3", "Meeting 4", "Meeting 5"), results)
    }
}
