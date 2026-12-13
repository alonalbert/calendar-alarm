package com.calendaralarm.domain

import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * Parsed per-event alarm overrides extracted from an `Alarm ...` line in an event description.
 * Null fields inherit the corresponding [com.calendaralarm.data.settings.GlobalSettings] default.
 */
data class ParsedAlarmDirective(
    val leadTime: Duration? = null,
    val preAlarmNotification: Duration? = null,
    val ringtoneName: String? = null,
    val snoozeDuration: Duration? = null,
)

/**
 * Parses event descriptions for an explicit `Alarm` directive line.
 *
 * Supported syntax (case-insensitive):
 * ```
 * Alarm [lead-time] [key value]...
 * ```
 * Examples:
 * - `Alarm`
 * - `Alarm 5m`
 * - `Alarm 5m Notification 1h Ringtone Blue Moon`
 * - `Alarm: 15m, notify=off, tone "Blue Moon"`
 *
 * Lines with unrecognized prose (e.g., `"Alarm system inspection"`) are ignored to avoid false positives.
 */
class DescriptionAlarmParser {

    fun parse(description: String): ParsedAlarmDirective? {
        if (description.isBlank()) return null

        val plainText = normalizeHtml(description)
        for (rawLine in plainText.lineSequence()) {
            val parsed = parseLine(rawLine)
            if (parsed != null) return parsed
        }
        return null
    }

    internal fun parseLine(rawLine: String): ParsedAlarmDirective? {
        val line = rawLine.trim()
        if (line.isEmpty()) return null

        val match = ALARM_PREFIX_REGEX.find(line) ?: return null
        val remainder = line.substring(match.range.last + 1).trim()
        if (remainder.isEmpty()) {
            return ParsedAlarmDirective()
        }

        val tokens = tokenize(remainder) ?: return null
        return parseTokens(tokens)
    }

    private fun parseTokens(tokens: List<Token>): ParsedAlarmDirective? {
        var leadTime: Duration? = null
        var preAlarmNotification: Duration? = null
        var ringtoneName: String? = null
        var snoozeDuration: Duration? = null
        var parsedAnySetting = false

        var i = 0
        while (i < tokens.size) {
            val token = tokens[i]
            if (token is Token.Separator) {
                i++
                continue
            }

            if (token !is Token.Word) return null

            if (!parsedAnySetting) {
                val positionalLead = parseDuration(token.value)
                if (positionalLead != null) {
                    leadTime = positionalLead
                    parsedAnySetting = true
                    i++
                    continue
                }
            }

            when (token.value.lowercase()) {
                in LEAD_KEYWORDS -> {
                    i++
                    val valueToken = tokens.getOrNull(i) as? Token.Word ?: return null
                    val duration = parseDuration(valueToken.value) ?: return null
                    leadTime = duration
                    parsedAnySetting = true
                    i++
                }
                in NOTIFICATION_KEYWORDS -> {
                    i++
                    val valueToken = tokens.getOrNull(i) as? Token.Word ?: return null
                    val duration = parseNotificationValue(valueToken.value) ?: return null
                    preAlarmNotification = duration
                    parsedAnySetting = true
                    i++
                }
                in SNOOZE_KEYWORDS -> {
                    i++
                    val valueToken = tokens.getOrNull(i) as? Token.Word ?: return null
                    val duration = parseDuration(valueToken.value)?.takeIf { it > Duration.ZERO } ?: return null
                    snoozeDuration = duration
                    parsedAnySetting = true
                    i++
                }
                in RINGTONE_KEYWORDS -> {
                    i++
                    val next = tokens.getOrNull(i) ?: return null
                    if (next is Token.Quoted) {
                        val name = next.value.trim()
                        if (name.isEmpty()) return null
                        ringtoneName = name
                        parsedAnySetting = true
                        i++
                    } else if (next is Token.Word) {
                        val parts = mutableListOf<String>()
                        while (i < tokens.size) {
                            val current = tokens[i] as? Token.Word ?: break
                            if (parts.isNotEmpty() && isNonRingtoneKeyword(current.value)) break
                            parts.add(current.value)
                            i++
                        }
                        if (parts.isEmpty()) return null
                        ringtoneName = parts.joinToString(" ")
                        parsedAnySetting = true
                    } else {
                        return null
                    }
                }
                else -> return null
            }
        }

        return ParsedAlarmDirective(
            leadTime = leadTime,
            preAlarmNotification = preAlarmNotification,
            ringtoneName = ringtoneName,
            snoozeDuration = snoozeDuration,
        )
    }

    private fun tokenize(input: String): List<Token>? {
        val rawTokens = mutableListOf<Token>()
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when {
                c.isWhitespace() -> i++
                c == ',' || c == ';' -> {
                    rawTokens.add(Token.Separator)
                    i++
                }
                c == '"' -> {
                    val closing = input.indexOf('"', startIndex = i + 1)
                    if (closing == -1) return null
                    rawTokens.add(Token.Quoted(input.substring(i + 1, closing)))
                    i = closing + 1
                }
                else -> {
                    val start = i
                    while (i < input.length &&
                        !input[i].isWhitespace() &&
                        input[i] != ',' &&
                        input[i] != ';' &&
                        input[i] != '"'
                    ) {
                        i++
                    }
                    val word = input.substring(start, i)
                    emitWordTokens(word, rawTokens)
                }
            }
        }
        return rawTokens
    }

    private fun emitWordTokens(word: String, out: MutableList<Token>) {
        val delimIndex = word.indexOfFirst { it == '=' || it == ':' }
        if (delimIndex > 0) {
            val prefix = word.substring(0, delimIndex)
            if (isKeyword(prefix)) {
                out.add(Token.Word(prefix))
                val suffix = word.substring(delimIndex + 1)
                if (suffix.isNotEmpty()) {
                    out.add(Token.Word(suffix))
                }
                return
            }
        }
        out.add(Token.Word(word))
    }

    private fun isKeyword(word: String): Boolean = word.lowercase() in ALL_KEYWORDS

    private fun isNonRingtoneKeyword(word: String): Boolean =
        word.lowercase() in LEAD_KEYWORDS ||
            word.lowercase() in NOTIFICATION_KEYWORDS ||
            word.lowercase() in SNOOZE_KEYWORDS

    private fun parseNotificationValue(raw: String): Duration? {
        if (raw.lowercase() in OFF_VALUES) return Duration.ZERO
        return parseDuration(raw)
    }

    internal fun parseDuration(raw: String): Duration? {
        val normalized = raw.trim().lowercase()
        if (normalized.isEmpty()) return null
        if (normalized == "0") return Duration.ZERO

        val match = DURATION_REGEX.matchEntire(normalized) ?: return null
        val daysStr = match.groupValues[1]
        val hoursStr = match.groupValues[2]
        val minutesStr = match.groupValues[3]
        if (daysStr.isEmpty() && hoursStr.isEmpty() && minutesStr.isEmpty()) return null

        val days = if (daysStr.isEmpty()) 0L else daysStr.toLongOrNull() ?: return null
        val hours = if (hoursStr.isEmpty()) 0L else hoursStr.toLongOrNull() ?: return null
        val minutes = if (minutesStr.isEmpty()) 0L else minutesStr.toLongOrNull() ?: return null
        return days.days + hours.hours + minutes.minutes
    }

    private fun normalizeHtml(input: String): String {
        if (!input.contains('<') && !input.contains('&')) return input
        return input
            .replace(HTML_BLOCK_BREAK_REGEX, "\n")
            .replace(HTML_TAG_REGEX, "")
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&#39;", "'")
            .replace("&apos;", "'", ignoreCase = true)
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
    }

    private sealed interface Token {
        data class Word(val value: String) : Token
        data class Quoted(val value: String) : Token
        data object Separator : Token
    }

    companion object {
        private val ALARM_PREFIX_REGEX = Regex("""^alarm(?:\s*[:,]|(?=\s|$))""", RegexOption.IGNORE_CASE)
        private val DURATION_REGEX = Regex("""^(?:(\d+)d)?(?:(\d+)h)?(?:(\d+)m)?$""")
        private val HTML_BLOCK_BREAK_REGEX = Regex(
            """<br\s*/?>|</?(?:p|div|li|tr|h[1-6])(?:\s[^>]*)?>""",
            RegexOption.IGNORE_CASE,
        )
        private val HTML_TAG_REGEX = Regex("""<[^>]+>""")

        private val LEAD_KEYWORDS = setOf("lead", "before")
        private val NOTIFICATION_KEYWORDS = setOf("notification", "notify", "notif", "pre")
        private val SNOOZE_KEYWORDS = setOf("snooze")
        private val RINGTONE_KEYWORDS = setOf("ringtone", "tone", "sound")
        private val ALL_KEYWORDS = LEAD_KEYWORDS + NOTIFICATION_KEYWORDS + SNOOZE_KEYWORDS + RINGTONE_KEYWORDS
        private val OFF_VALUES = setOf("off", "none")
    }
}
