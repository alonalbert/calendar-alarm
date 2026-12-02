package com.calendaralarm.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AlarmRuleDao {
    @Query("SELECT * FROM alarm_rules ORDER BY priority ASC, id ASC")
    fun observeAll(): Flow<List<AlarmRuleEntity>>

    @Query("SELECT * FROM alarm_rules ORDER BY priority ASC, id ASC")
    suspend fun getAll(): List<AlarmRuleEntity>

    @Query("SELECT * FROM alarm_rules WHERE enabled = 1 ORDER BY priority ASC, id ASC")
    suspend fun getEnabledOrdered(): List<AlarmRuleEntity>

    @Query("SELECT * FROM alarm_rules WHERE id = :id")
    suspend fun getById(id: Long): AlarmRuleEntity?

    @Query("SELECT COALESCE(MAX(priority), -1) + 1 FROM alarm_rules")
    suspend fun getNextPriority(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: AlarmRuleEntity): Long

    @Update
    suspend fun updateAll(rules: List<AlarmRuleEntity>)

    @Delete
    suspend fun delete(rule: AlarmRuleEntity)

    @Query("DELETE FROM alarm_rules WHERE id = :id")
    suspend fun deleteById(id: Long)
}
