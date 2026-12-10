package com.calendaralarm.data.calendar

import android.provider.CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR
import android.provider.CalendarContract.Calendars.CAL_ACCESS_OWNER
import android.provider.CalendarContract.Calendars.CAL_ACCESS_READ
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarOwnershipTest {

    @Test
    fun primaryCalendarEventCreatedByUserIsOwned() {
        assertTrue(
            AndroidCalendarRepository.isEventOwnedByUser(
                organizer = "alice@gmail.com",
                ownerAccount = "alice@gmail.com",
                accountName = "alice@gmail.com",
                accessLevel = CAL_ACCESS_OWNER,
            ),
        )
    }

    @Test
    fun secondaryOwnedCalendarEventIsOwned() {
        assertTrue(
            AndroidCalendarRepository.isEventOwnedByUser(
                organizer = "family123@group.calendar.google.com",
                ownerAccount = "family123@group.calendar.google.com",
                accountName = "alice@gmail.com",
                accessLevel = CAL_ACCESS_OWNER,
            ),
        )
    }

    @Test
    fun invitedEventOrganizedBySomeoneElseIsNotOwned() {
        assertFalse(
            AndroidCalendarRepository.isEventOwnedByUser(
                organizer = "bob@gmail.com",
                ownerAccount = "alice@gmail.com",
                accountName = "alice@gmail.com",
                accessLevel = CAL_ACCESS_OWNER,
            ),
        )
    }

    @Test
    fun sharedCalendarEventCreatedByOtherPersonIsNotOwned() {
        assertFalse(
            AndroidCalendarRepository.isEventOwnedByUser(
                organizer = "bob@gmail.com",
                ownerAccount = "bob@gmail.com",
                accountName = "alice@gmail.com",
                accessLevel = CAL_ACCESS_READ,
            ),
        )
        assertFalse(
            AndroidCalendarRepository.isEventOwnedByUser(
                organizer = "bob@gmail.com",
                ownerAccount = "bob@gmail.com",
                accountName = "alice@gmail.com",
                accessLevel = CAL_ACCESS_CONTRIBUTOR,
            ),
        )
    }

    @Test
    fun blankOrganizerIsOwnedOnlyOnOwnerCalendar() {
        assertTrue(
            AndroidCalendarRepository.isEventOwnedByUser(
                organizer = "",
                ownerAccount = "alice@gmail.com",
                accountName = "alice@gmail.com",
                accessLevel = CAL_ACCESS_OWNER,
            ),
        )
        assertFalse(
            AndroidCalendarRepository.isEventOwnedByUser(
                organizer = "",
                ownerAccount = "bob@gmail.com",
                accountName = "alice@gmail.com",
                accessLevel = CAL_ACCESS_READ,
            ),
        )
    }
}
