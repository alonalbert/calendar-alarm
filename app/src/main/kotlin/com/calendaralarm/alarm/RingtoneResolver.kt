package com.calendaralarm.alarm

import android.content.Context
import android.media.RingtoneManager
import android.media.RingtoneManager.TITLE_COLUMN_INDEX
import android.media.RingtoneManager.TYPE_ALARM
import android.util.Log

interface RingtoneResolver {
    /**
     * Resolves a human-readable alarm ringtone title (case-insensitive) to its content URI string,
     * or returns null if no matching ringtone is found.
     */
    fun resolveByName(name: String): String?
}

class AndroidRingtoneResolver(
    private val context: Context,
) : RingtoneResolver {

    override fun resolveByName(name: String): String? {
        val query = name.trim()
        if (query.isEmpty()) return null

        val available = loadAlarmRingtones()
        return matchRingtoneUri(query, available)
    }

    private fun loadAlarmRingtones(): List<Pair<String, String>> {
        val results = mutableListOf<Pair<String, String>>()
        try {
            val manager = RingtoneManager(context).apply {
                setType(TYPE_ALARM)
            }
            val cursor = manager.cursor ?: return emptyList()
            cursor.use {
                while (it.moveToNext()) {
                    val title = it.getString(TITLE_COLUMN_INDEX).orEmpty()
                    val uri = manager.getRingtoneUri(it.position)?.toString()
                    if (title.isNotBlank() && !uri.isNullOrBlank()) {
                        results.add(title to uri)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query alarm ringtones", e)
        }
        return results
    }

    companion object {
        private const val TAG = "AndroidRingtoneResolver"

        /**
         * Matches [query] against [available] `(title, uri)` pairs:
         * 1. Exact case-insensitive match.
         * 2. Unique prefix case-insensitive match.
         * 3. Unique substring case-insensitive match.
         */
        internal fun matchRingtoneUri(
            query: String,
            available: List<Pair<String, String>>,
        ): String? {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return null

            available.firstOrNull { (title, _) ->
                title.trim().equals(trimmed, ignoreCase = true)
            }?.let { return it.second }

            val prefixMatches = available.filter { (title, _) ->
                title.trim().startsWith(trimmed, ignoreCase = true)
            }
            if (prefixMatches.size == 1) return prefixMatches.first().second

            val containsMatches = available.filter { (title, _) ->
                title.contains(trimmed, ignoreCase = true)
            }
            if (containsMatches.size == 1) return containsMatches.first().second

            return null
        }
    }
}
