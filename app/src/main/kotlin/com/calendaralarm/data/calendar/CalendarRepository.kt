package com.calendaralarm.data.calendar

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface CalendarRepository {
    fun hasCalendarPermission(): Boolean
    suspend fun getCalendars(): List<CalendarInfo>
    suspend fun getEventInstances(
        startMillis: Long,
        endMillis: Long,
        calendarIds: Set<Long>?,
    ): List<CalendarEventInstance>
}

class AndroidCalendarRepository(
    private val context: Context,
) : CalendarRepository {

    override fun hasCalendarPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED

    override suspend fun getCalendars(): List<CalendarInfo> = withContext(Dispatchers.IO) {
        if (!hasCalendarPermission()) return@withContext emptyList()

        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.OWNER_ACCOUNT,
            CalendarContract.Calendars.CALENDAR_COLOR,
            CalendarContract.Calendars.VISIBLE,
        )

        val calendars = mutableListOf<CalendarInfo>()
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                null,
                null,
                "${CalendarContract.Calendars.ACCOUNT_NAME} ASC, ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} ASC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
                val accountNameIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_NAME)
                val accountTypeIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_TYPE)
                val ownerIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.OWNER_ACCOUNT)
                val colorIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_COLOR)
                val visibleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.VISIBLE)

                while (cursor.moveToNext()) {
                    calendars.add(
                        CalendarInfo(
                            id = cursor.getLong(idIdx),
                            displayName = cursor.getString(nameIdx).orEmpty(),
                            accountName = cursor.getString(accountNameIdx).orEmpty(),
                            accountType = cursor.getString(accountTypeIdx).orEmpty(),
                            ownerAccount = cursor.getString(ownerIdx).orEmpty(),
                            color = cursor.getInt(colorIdx),
                            isVisible = cursor.getInt(visibleIdx) == 1,
                        ),
                    )
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "READ_CALENDAR permission missing while querying calendars", e)
        } catch (e: Exception) {
            Log.e(TAG, "Error querying device calendars", e)
        }
        calendars
    }

    override suspend fun getEventInstances(
        startMillis: Long,
        endMillis: Long,
        calendarIds: Set<Long>?,
    ): List<CalendarEventInstance> = withContext(Dispatchers.IO) {
        if (!hasCalendarPermission()) return@withContext emptyList()

        val effectiveCalendarIds = calendarIds ?: getCalendars()
            .filter { it.isGoogleCalendar && it.isVisible }
            .map { it.id }
            .toSet()

        if (effectiveCalendarIds.isEmpty()) return@withContext emptyList()

        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, startMillis)
        ContentUris.appendId(uriBuilder, endMillis)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS,
            CalendarContract.Instances.STATUS,
            CalendarContract.Instances.RRULE,
            CalendarContract.Instances.RDATE,
            CalendarContract.Instances.ORIGINAL_ID,
            CalendarContract.Instances.OWNER_ACCOUNT,
            CalendarContract.Instances.EVENT_LOCATION,
        )

        val placeholders = effectiveCalendarIds.joinToString(",") { "?" }
        val selection = "${CalendarContract.Instances.CALENDAR_ID} IN ($placeholders)"
        val selectionArgs = effectiveCalendarIds.map { it.toString() }.toTypedArray()

        val instances = mutableListOf<CalendarEventInstance>()
        val attendeeDeclinedCache = mutableMapOf<Pair<Long, String>, Boolean>()

        try {
            context.contentResolver.query(
                uriBuilder.build(),
                projection,
                selection,
                selectionArgs,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { cursor ->
                val eventIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
                val calendarIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_ID)
                val titleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                val beginIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                val endIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.END)
                val allDayIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
                val selfAttendeeIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.SELF_ATTENDEE_STATUS)
                val statusIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.STATUS)
                val rruleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.RRULE)
                val rdateIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.RDATE)
                val originalIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ORIGINAL_ID)
                val ownerIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.OWNER_ACCOUNT)
                val locationIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_LOCATION)

                while (cursor.moveToNext()) {
                    val eventId = cursor.getLong(eventIdIdx)
                    val selfAttendeeStatus = cursor.getInt(selfAttendeeIdx)
                    val ownerAccount = cursor.getString(ownerIdx).orEmpty()
                    val isDeclined = when (selfAttendeeStatus) {
                        CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED -> true
                        CalendarContract.Attendees.ATTENDEE_STATUS_NONE -> {
                            if (ownerAccount.isNotBlank()) {
                                attendeeDeclinedCache.getOrPut(eventId to ownerAccount) {
                                    isOwnerDeclinedInAttendees(eventId, ownerAccount)
                                }
                            } else {
                                false
                            }
                        }
                        else -> false
                    }

                    val rrule = cursor.getString(rruleIdx)
                    val rdate = cursor.getString(rdateIdx)
                    val originalId = cursor.getString(originalIdIdx)

                    instances.add(
                        CalendarEventInstance(
                            eventId = eventId,
                            calendarId = cursor.getLong(calendarIdIdx),
                            title = cursor.getString(titleIdx).orEmpty(),
                            startMillis = cursor.getLong(beginIdx),
                            endMillis = cursor.getLong(endIdx),
                            isAllDay = cursor.getInt(allDayIdx) == 1,
                            isDeclined = isDeclined,
                            isCancelled = cursor.getInt(statusIdx) == CalendarContract.Events.STATUS_CANCELED,
                            isRecurring = !rrule.isNullOrBlank() || !rdate.isNullOrBlank() || !originalId.isNullOrBlank(),
                            rrule = rrule,
                            location = cursor.getString(locationIdx),
                        ),
                    )
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "READ_CALENDAR permission missing while querying instances", e)
        } catch (e: Exception) {
            Log.e(TAG, "Error querying calendar instances", e)
        }

        instances
    }

    private fun isOwnerDeclinedInAttendees(eventId: Long, ownerEmail: String): Boolean {
        val projection = arrayOf(CalendarContract.Attendees.ATTENDEE_STATUS)
        val selection = "${CalendarContract.Attendees.EVENT_ID} = ? AND LOWER(${CalendarContract.Attendees.ATTENDEE_EMAIL}) = LOWER(?)"
        val selectionArgs = arrayOf(eventId.toString(), ownerEmail)

        return try {
            context.contentResolver.query(
                CalendarContract.Attendees.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null,
            )?.use { cursor ->
                val statusIdx = cursor.getColumnIndexOrThrow(CalendarContract.Attendees.ATTENDEE_STATUS)
                while (cursor.moveToNext()) {
                    if (cursor.getInt(statusIdx) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) {
                        return true
                    }
                }
                false
            } ?: false
        } catch (e: Exception) {
            Log.w(TAG, "Failed attendee lookup for event $eventId", e)
            false
        }
    }

    companion object {
        private const val TAG = "AndroidCalendarRepo"
    }
}
