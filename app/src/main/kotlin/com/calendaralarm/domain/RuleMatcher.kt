package com.calendaralarm.domain

import com.calendaralarm.data.db.AlarmRuleEntity
import com.calendaralarm.data.db.MatchType
import com.calendaralarm.data.db.MatchType.CONTAINS
import com.calendaralarm.data.db.MatchType.EXACT
import com.calendaralarm.data.db.MatchType.REGEX
import com.calendaralarm.data.db.MatchType.STARTS_WITH
import com.calendaralarm.data.settings.GlobalSettings
import kotlin.text.RegexOption.IGNORE_CASE
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

data class ResolvedAlarmConfig(
    val rule: AlarmRuleEntity,
    val leadTime: Duration,
    val ringtoneUri: String?,
    val preAlarmNotification: Duration,
    val snoozeDuration: Duration? = null,
)

/**
 * Evaluates event titles against user-configured rules.
 * When multiple rules match, the highest-priority enabled rule (first in ordered list) wins.
 */
class RuleMatcher {

    fun matches(title: String, rule: AlarmRuleEntity): Boolean {
        if (!rule.enabled) return false
        val pattern = rule.pattern
        if (pattern.isEmpty()) return false

        return when (rule.matchType) {
            CONTAINS -> title.contains(pattern, ignoreCase = !rule.caseSensitive)
            STARTS_WITH -> title.startsWith(pattern, ignoreCase = !rule.caseSensitive)
            EXACT -> title.equals(pattern, ignoreCase = !rule.caseSensitive)
            REGEX -> matchesRegex(title, pattern, rule.caseSensitive)
        }
    }

    fun findBestMatch(
        title: String,
        orderedRules: List<AlarmRuleEntity>,
        settings: GlobalSettings,
    ): ResolvedAlarmConfig? {
        val matchedRule = orderedRules
            .asSequence()
            .filter { it.enabled }
            .sortedWith(compareBy<AlarmRuleEntity> { it.priority }.thenBy { it.id })
            .firstOrNull { matches(title, it) }
            ?: return null

        return ResolvedAlarmConfig(
            rule = matchedRule,
            leadTime = (matchedRule.leadTime ?: settings.defaultLeadTime).coerceAtLeast(Duration.ZERO),
            ringtoneUri = matchedRule.ringtoneUri ?: settings.defaultRingtoneUri,
            preAlarmNotification = (
                matchedRule.preAlarmNotification ?: settings.defaultPreAlarmNotification
                ).coerceAtLeast(Duration.ZERO),
            snoozeDuration = matchedRule.snoozeDuration?.coerceAtLeast(1.minutes),
        )
    }

    /**
     * Validates a regex pattern for live UI feedback. Returns null if valid, or an error message if invalid.
     */
    fun validatePattern(pattern: String, matchType: MatchType): String? {
        if (pattern.isBlank()) return "Pattern cannot be empty"
        if (matchType == REGEX) {
            return try {
                Regex(pattern)
                null
            } catch (e: Exception) {
                e.message ?: "Invalid regular expression"
            }
        }
        return null
    }

    /**
     * Returns up to [maxResults] matching event titles for autocomplete suggestions while typing.
     * Prefix matches are prioritized ahead of substring matches, preserving input order within each group.
     */
    fun autocompleteTitles(
        titles: List<String>,
        query: String,
        matchType: MatchType,
        caseSensitive: Boolean,
        maxResults: Int = DEFAULT_MAX_AUTOCOMPLETE_RESULTS,
    ): List<String> {
        if (query.isBlank() || maxResults <= 0) return emptyList()
        val matched = when (matchType) {
            REGEX -> {
                val tempRule = AlarmRuleEntity(
                    pattern = query,
                    matchType = REGEX,
                    caseSensitive = caseSensitive,
                    enabled = true,
                )
                titles.filter { matches(it, tempRule) }
            }
            STARTS_WITH -> titles.filter { it.startsWith(query, ignoreCase = !caseSensitive) }
            CONTAINS, EXACT -> titles.filter { it.contains(query, ignoreCase = !caseSensitive) }
        }
        val (prefixMatches, otherMatches) = matched.partition {
            it.startsWith(query, ignoreCase = !caseSensitive)
        }
        return (prefixMatches + otherMatches).take(maxResults)
    }

    private fun matchesRegex(title: String, pattern: String, caseSensitive: Boolean): Boolean {
        return try {
            val options = if (caseSensitive) emptySet() else setOf(IGNORE_CASE)
            Regex(pattern, options).containsMatchIn(title)
        } catch (_: Exception) {
            // Malformed regex never crashes sync
            false
        }
    }

    companion object {
        const val DEFAULT_MAX_AUTOCOMPLETE_RESULTS = 8
    }
}
