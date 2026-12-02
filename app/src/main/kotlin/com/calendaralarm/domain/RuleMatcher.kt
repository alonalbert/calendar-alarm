package com.calendaralarm.domain

import com.calendaralarm.data.db.AlarmRuleEntity
import com.calendaralarm.data.db.MatchType
import com.calendaralarm.data.settings.GlobalSettings

data class ResolvedAlarmConfig(
    val rule: AlarmRuleEntity,
    val leadTimeMinutes: Int,
    val ringtoneUri: String?,
    val preAlarmNotificationMinutes: Int,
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
            MatchType.CONTAINS -> title.contains(pattern, ignoreCase = !rule.caseSensitive)
            MatchType.STARTS_WITH -> title.startsWith(pattern, ignoreCase = !rule.caseSensitive)
            MatchType.EXACT -> title.equals(pattern, ignoreCase = !rule.caseSensitive)
            MatchType.REGEX -> matchesRegex(title, pattern, rule.caseSensitive)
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
            leadTimeMinutes = (matchedRule.leadTimeMinutes ?: settings.defaultLeadTimeMinutes).coerceAtLeast(0),
            ringtoneUri = matchedRule.ringtoneUri ?: settings.defaultRingtoneUri,
            preAlarmNotificationMinutes = (
                matchedRule.preAlarmNotificationMinutes ?: settings.defaultPreAlarmNotificationMinutes
                ).coerceAtLeast(0),
        )
    }

    /**
     * Validates a regex pattern for live UI feedback. Returns null if valid, or an error message if invalid.
     */
    fun validatePattern(pattern: String, matchType: MatchType): String? {
        if (pattern.isBlank()) return "Pattern cannot be empty"
        if (matchType == MatchType.REGEX) {
            return try {
                Regex(pattern)
                null
            } catch (e: Exception) {
                e.message ?: "Invalid regular expression"
            }
        }
        return null
    }

    private fun matchesRegex(title: String, pattern: String, caseSensitive: Boolean): Boolean {
        return try {
            val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            Regex(pattern, options).containsMatchIn(title)
        } catch (_: Exception) {
            // Malformed regex never crashes sync
            false
        }
    }
}
