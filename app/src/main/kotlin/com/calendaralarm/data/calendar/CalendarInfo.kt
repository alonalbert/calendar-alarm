package com.calendaralarm.data.calendar

data class CalendarInfo(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val accountType: String,
    val ownerAccount: String,
    val color: Int,
    val isVisible: Boolean,
) {
    val isGoogleCalendar: Boolean
        get() = accountType == GOOGLE_ACCOUNT_TYPE

    companion object {
        const val GOOGLE_ACCOUNT_TYPE = "com.google"
    }
}
