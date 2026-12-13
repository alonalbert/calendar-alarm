package com.calendaralarm.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class DescriptionAlarmParserTest {

    private val parser = DescriptionAlarmParser()

    @Test
    fun parsesBareAlarmLineCaseInsensitively() {
        assertEquals(ParsedAlarmDirective(), parser.parse("Alarm"))
        assertEquals(ParsedAlarmDirective(), parser.parse("alarm"))
        assertEquals(ParsedAlarmDirective(), parser.parse("ALARM:"))
        assertEquals(ParsedAlarmDirective(), parser.parse("   Alarm :  "))
    }

    @Test
    fun parsesUserExampleWithPositionalLeadNotificationAndMultiWordRingtone() {
        val result = parser.parse("Alarm 5m Notification 1h Ringtone Blue Moon")
        assertEquals(
            ParsedAlarmDirective(
                leadTime = 5.minutes,
                preAlarmNotification = 1.hours,
                ringtoneName = "Blue Moon",
            ),
            result,
        )
    }

    @Test
    fun parsesOrderIndependentKeysAndAliases() {
        val result = parser.parse("alarm ringtone Blue Moon notify 30m lead 15m")
        assertEquals(
            ParsedAlarmDirective(
                leadTime = 15.minutes,
                preAlarmNotification = 30.minutes,
                ringtoneName = "Blue Moon",
            ),
            result,
        )

        val result2 = parser.parse("Alarm before 1h30m pre 10m sound Cesium")
        assertEquals(
            ParsedAlarmDirective(
                leadTime = 1.hours + 30.minutes,
                preAlarmNotification = 10.minutes,
                ringtoneName = "Cesium",
            ),
            result2,
        )
    }

    @Test
    fun parsesOptionalSeparatorsAndEqualsOrColons() {
        val result = parser.parse("Alarm: 15m, notify=off, tone: Blue Moon")
        assertEquals(
            ParsedAlarmDirective(
                leadTime = 15.minutes,
                preAlarmNotification = Duration.ZERO,
                ringtoneName = "Blue Moon",
            ),
            result,
        )

        val compact = parser.parse("Alarm:5m; notif:1h; sound=\"Morning Alarm\"")
        assertEquals(
            ParsedAlarmDirective(
                leadTime = 5.minutes,
                preAlarmNotification = 1.hours,
                ringtoneName = "Morning Alarm",
            ),
            compact,
        )
    }

    @Test
    fun parsesZeroAndDisabledNotificationValues() {
        assertEquals(
            ParsedAlarmDirective(leadTime = Duration.ZERO, preAlarmNotification = Duration.ZERO),
            parser.parse("Alarm 0m notification none"),
        )
        assertEquals(
            ParsedAlarmDirective(leadTime = Duration.ZERO, preAlarmNotification = Duration.ZERO),
            parser.parse("Alarm 0 notify 0"),
        )
        assertEquals(
            ParsedAlarmDirective(preAlarmNotification = Duration.ZERO),
            parser.parse("Alarm notification off"),
        )
    }

    @Test
    fun parsesCompoundDurations() {
        val result = parser.parse("Alarm 1d2h30m notify 2h15m")
        assertEquals(
            ParsedAlarmDirective(
                leadTime = 1.days + 2.hours + 30.minutes,
                preAlarmNotification = 2.hours + 15.minutes,
            ),
            result,
        )
    }

    @Test
    fun parsesQuotedRingtoneContainingKeywordsOrCommas() {
        val result = parser.parse("Alarm ringtone \"Morning Notification, Soft\" notify 20m")
        assertEquals(
            ParsedAlarmDirective(
                preAlarmNotification = 20.minutes,
                ringtoneName = "Morning Notification, Soft",
            ),
            result,
        )
    }

    @Test
    fun preservesApostrophesInUnquotedRingtoneName() {
        val result = parser.parse("Alarm tone Bird's Song, notify 10m")
        assertEquals(
            ParsedAlarmDirective(
                preAlarmNotification = 10.minutes,
                ringtoneName = "Bird's Song",
            ),
            result,
        )
    }

    @Test
    fun allowsRingtoneNameContainingToneOrSoundWithoutQuotes() {
        val result = parser.parse("Alarm 15m ringtone Classic Sound notify 10m")
        assertEquals(
            ParsedAlarmDirective(
                leadTime = 15.minutes,
                preAlarmNotification = 10.minutes,
                ringtoneName = "Classic Sound",
            ),
            result,
        )
    }

    @Test
    fun findsAlarmLineInsideMultiLineDescription() {
        val description = """
            Weekly sync with the team.
            Agenda: Q3 roadmap
            Alarm 10m notify 30m
            Zoom link: https://example.com
        """.trimIndent()

        assertEquals(
            ParsedAlarmDirective(
                leadTime = 10.minutes,
                preAlarmNotification = 30.minutes,
            ),
            parser.parse(description),
        )
    }

    @Test
    fun usesFirstValidAlarmLineAndSkipsProseLinesStartingWithAlarm() {
        val description = """
            Alarm system inspection checklist
            Alarm 5m
            Alarm 30m
        """.trimIndent()

        assertEquals(
            ParsedAlarmDirective(leadTime = 5.minutes),
            parser.parse(description),
        )
    }

    @Test
    fun handlesHtmlFormattedDescriptionsFromGoogleCalendar() {
        val html = "<p>Bring passport &amp; ID</p><br><div>Alarm 1h Ringtone &quot;Blue&nbsp;Moon&quot;</div>"
        assertEquals(
            ParsedAlarmDirective(
                leadTime = 1.hours,
                ringtoneName = "Blue Moon",
            ),
            parser.parse(html),
        )
    }

    @Test
    fun parsesSnoozeOverrideInAnyOrderAndWithRingtone() {
        assertEquals(
            ParsedAlarmDirective(
                leadTime = 5.minutes,
                preAlarmNotification = 1.hours,
                ringtoneName = "Blue Moon",
                snoozeDuration = 10.minutes,
            ),
            parser.parse("Alarm 5m Notification 1h Ringtone Blue Moon Snooze 10m"),
        )
        assertEquals(
            ParsedAlarmDirective(snoozeDuration = 15.minutes),
            parser.parse("Alarm snooze=15m"),
        )
    }

    @Test
    fun ignoresProseAndInvalidDirectives() {
        assertNull(parser.parse(""))
        assertNull(parser.parse("   "))
        assertNull(parser.parse("Alarming situation at work"))
        assertNull(parser.parse("Alarm system inspection at 3pm"))
        assertNull(parser.parse("Alarm clock needs batteries"))
        assertNull(parser.parse("Don't forget Alarm 5m"))
        assertNull(parser.parse("Alarm 5m unknownToken"))
        assertNull(parser.parse("Alarm ringtone"))
        assertNull(parser.parse("Alarm ringtone \"unclosed quote"))
        assertNull(parser.parse("Alarm notify invalid"))
        assertNull(parser.parse("Alarm lead abc"))
        assertNull(parser.parse("Alarm snooze 0m"))
        assertNull(parser.parse("Alarm snooze invalid"))
    }
}
