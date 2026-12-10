package com.calendaralarm.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy.Companion.REPLACE
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduledAlarmDao {
    @Query(
        """
        SELECT * FROM scheduled_alarms
        WHERE status != 'DISMISSED'
            AND (
                CASE
                    WHEN status = 'SNOOZED' AND snoozeUntilMillis IS NOT NULL THEN snoozeUntilMillis
                    ELSE alarmTriggerMillis
                END
            ) > :nowMillis
        ORDER BY
            CASE
                WHEN status = 'SNOOZED' AND snoozeUntilMillis IS NOT NULL THEN snoozeUntilMillis
                ELSE alarmTriggerMillis
            END ASC,
            instanceStartMillis ASC,
            occurrenceKey ASC
        """,
    )
    fun observeUpcoming(nowMillis: Long): Flow<List<ScheduledAlarmEntity>>

    @Query("SELECT * FROM scheduled_alarms ORDER BY alarmTriggerMillis ASC")
    suspend fun getAll(): List<ScheduledAlarmEntity>

    @Query("SELECT * FROM scheduled_alarms WHERE occurrenceKey = :occurrenceKey")
    suspend fun getByKey(occurrenceKey: String): ScheduledAlarmEntity?

    @Insert(onConflict = REPLACE)
    suspend fun upsert(alarm: ScheduledAlarmEntity)

    @Query("UPDATE scheduled_alarms SET status = :status, snoozeUntilMillis = :snoozeUntilMillis WHERE occurrenceKey = :occurrenceKey")
    suspend fun updateStatus(
        occurrenceKey: String,
        status: AlarmStatus,
        snoozeUntilMillis: Long? = null,
    )

    @Query("DELETE FROM scheduled_alarms WHERE occurrenceKey IN (:keys)")
    suspend fun deleteByKeys(keys: List<String>)

    @Query("DELETE FROM scheduled_alarms WHERE instanceEndMillis < :cutoffMillis AND status NOT IN ('RINGING', 'SNOOZED')")
    suspend fun pruneOlderThan(cutoffMillis: Long)
}
