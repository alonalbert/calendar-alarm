package com.calendaralarm.data.calendar

import android.Manifest.permission.READ_CALENDAR
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Attendees.ATTENDEE_EMAIL
import android.provider.CalendarContract.Attendees.ATTENDEE_STATUS
import android.provider.CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED
import android.provider.CalendarContract.Attendees.ATTENDEE_STATUS_NONE
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Calendars.ACCOUNT_NAME
import android.provider.CalendarContract.Calendars.ACCOUNT_TYPE
import android.provider.CalendarContract.Calendars.CALENDAR_COLOR
import android.provider.CalendarContract.Calendars.CALENDAR_DISPLAY_NAME
import android.provider.CalendarContract.Calendars.CAL_ACCESS_OWNER
import android.provider.CalendarContract.Calendars.VISIBLE
import android.provider.CalendarContract.Calendars._ID
import android.provider.CalendarContract.Events.STATUS_CANCELED
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Instances.ALL_DAY
import android.provider.CalendarContract.Instances.BEGIN
import android.provider.CalendarContract.Instances.CALENDAR_ACCESS_LEVEL
import android.provider.CalendarContract.Instances.CALENDAR_ID
import android.provider.CalendarContract.Instances.DESCRIPTION
import android.provider.CalendarContract.Instances.END
import android.provider.CalendarContract.Instances.ORGANIZER
import android.provider.CalendarContract.Instances.ORIGINAL_ID
import android.provider.CalendarContract.Instances.RDATE
import android.provider.CalendarContract.Instances.RRULE
import android.provider.CalendarContract.Instances.SELF_ATTENDEE_STATUS
import android.provider.CalendarContract.Instances.STATUS
import android.provider.CalendarContract.Instances.TITLE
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
            READ_CALENDAR,
        ) == PERMISSION_GRANTED

    override suspend fun getCalendars(): List<CalendarInfo> = withContext(Dispatchers.IO) {
        if (!hasCalendarPermission()) return@withContext emptyList()

        val projection = arrayOf(
            _ID,
            CALENDAR_DISPLAY_NAME,
            ACCOUNT_NAME,
            ACCOUNT_TYPE,
            CALENDAR_COLOR,
            VISIBLE,
        )

        val calendars = mutableListOf<CalendarInfo>()
        try {
            context.contentResolver.query(
                Calendars.CONTENT_URI,
                projection,
                null,
                null,
                "$ACCOUNT_NAME ASC, $CALENDAR_DISPLAY_NAME ASC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(CALENDAR_DISPLAY_NAME)
                val accountNameIdx = cursor.getColumnIndexOrThrow(ACCOUNT_NAME)
                val accountTypeIdx = cursor.getColumnIndexOrThrow(ACCOUNT_TYPE)
                val colorIdx = cursor.getColumnIndexOrThrow(CALENDAR_COLOR)
                val visibleIdx = cursor.getColumnIndexOrThrow(VISIBLE)

                while (cursor.moveToNext()) {
                    calendars.add(
                        CalendarInfo(
                            id = cursor.getLong(idIdx),
                            displayName = cursor.getString(nameIdx).orEmpty(),
                            accountName = cursor.getString(accountNameIdx).orEmpty(),
                            accountType = cursor.getString(accountTypeIdx).orEmpty(),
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

        val uriBuilder = Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, startMillis)
        ContentUris.appendId(uriBuilder, endMillis)

        val projection = arrayOf(
            Instances.EVENT_ID,
            TITLE,
            DESCRIPTION,
            BEGIN,
            END,
            ALL_DAY,
            SELF_ATTENDEE_STATUS,
            STATUS,
            RRULE,
            RDATE,
            ORIGINAL_ID,
            Instances.OWNER_ACCOUNT,
            ACCOUNT_NAME,
            ORGANIZER,
            CALENDAR_ACCESS_LEVEL,
        )

        val placeholders = effectiveCalendarIds.joinToString(",") { "?" }
        val selection = "$CALENDAR_ID IN ($placeholders)"
        val selectionArgs = effectiveCalendarIds.map { it.toString() }.toTypedArray()

        val instances = mutableListOf<CalendarEventInstance>()
        val attendeeDeclinedCache = mutableMapOf<Pair<Long, String>, Boolean>()

        try {
            context.contentResolver.query(
                uriBuilder.build(),
                projection,
                selection,
                selectionArgs,
                "$BEGIN ASC",
            )?.use { cursor ->
                val eventIdIdx = cursor.getColumnIndexOrThrow(Instances.EVENT_ID)
                val titleIdx = cursor.getColumnIndexOrThrow(TITLE)
                val descriptionIdx = cursor.getColumnIndexOrThrow(DESCRIPTION)
                val beginIdx = cursor.getColumnIndexOrThrow(BEGIN)
                val endIdx = cursor.getColumnIndexOrThrow(END)
                val allDayIdx = cursor.getColumnIndexOrThrow(ALL_DAY)
                val selfAttendeeIdx = cursor.getColumnIndexOrThrow(SELF_ATTENDEE_STATUS)
                val statusIdx = cursor.getColumnIndexOrThrow(STATUS)
                val rruleIdx = cursor.getColumnIndexOrThrow(RRULE)
                val rdateIdx = cursor.getColumnIndexOrThrow(RDATE)
                val originalIdIdx = cursor.getColumnIndexOrThrow(ORIGINAL_ID)
                val ownerIdx = cursor.getColumnIndexOrThrow(Instances.OWNER_ACCOUNT)
                val accountNameIdx = cursor.getColumnIndexOrThrow(ACCOUNT_NAME)
                val organizerIdx = cursor.getColumnIndexOrThrow(ORGANIZER)
                val accessLevelIdx = cursor.getColumnIndexOrThrow(CALENDAR_ACCESS_LEVEL)

                while (cursor.moveToNext()) {
                    val eventId = cursor.getLong(eventIdIdx)
                    val selfAttendeeStatus = cursor.getInt(selfAttendeeIdx)
                    val ownerAccount = cursor.getString(ownerIdx).orEmpty()
                    val accountName = cursor.getString(accountNameIdx).orEmpty()
                    val organizer = cursor.getString(organizerIdx).orEmpty()
                    val accessLevel = cursor.getInt(accessLevelIdx)
                    val isDeclined = when (selfAttendeeStatus) {
                        ATTENDEE_STATUS_DECLINED -> true
                        ATTENDEE_STATUS_NONE -> {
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
                            title = cursor.getString(titleIdx).orEmpty(),
                            startMillis = cursor.getLong(beginIdx),
                            endMillis = cursor.getLong(endIdx),
                            isAllDay = cursor.getInt(allDayIdx) == 1,
                            isDeclined = isDeclined,
                            isCancelled = cursor.getInt(statusIdx) == STATUS_CANCELED,
                            isRecurring = !rrule.isNullOrBlank() || !rdate.isNullOrBlank() || !originalId.isNullOrBlank(),
                            description = cursor.getString(descriptionIdx).orEmpty(),
                            isOwnedByUser = isEventOwnedByUser(
                                organizer = organizer,
                                ownerAccount = ownerAccount,
                                accountName = accountName,
                                accessLevel = accessLevel,
                            ),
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
        val projection = arrayOf(ATTENDEE_STATUS)
        val selection = "${Attendees.EVENT_ID} = ? AND LOWER($ATTENDEE_EMAIL) = LOWER(?)"
        val selectionArgs = arrayOf(eventId.toString(), ownerEmail)

        return try {
            context.contentResolver.query(
                Attendees.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null,
            )?.use { cursor ->
                val statusIdx = cursor.getColumnIndexOrThrow(ATTENDEE_STATUS)
                while (cursor.moveToNext()) {
                    if (cursor.getInt(statusIdx) == ATTENDEE_STATUS_DECLINED) {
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

        internal fun isEventOwnedByUser(
            organizer: String,
            ownerAccount: String,
            accountName: String,
            accessLevel: Int,
        ): Boolean {
            val isOwnerCalendar = accessLevel >= CAL_ACCESS_OWNER
            if (organizer.isBlank()) {
                return isOwnerCalendar
            }
            if (accountName.isNotBlank() && organizer.equals(accountName, ignoreCase = true)) {
                return true
            }
            if (isOwnerCalendar && ownerAccount.isNotBlank() && organizer.equals(ownerAccount, ignoreCase = true)) {
                return true
            }
            return false
        }
    }
}
