package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface UltronDao {

    @Query("SELECT * FROM operator_profile WHERE id = 1 LIMIT 1")
    fun observeOperatorProfile(): Flow<OperatorProfileEntity?>

    @Query("SELECT * FROM operator_profile WHERE id = 1 LIMIT 1")
    suspend fun getOperatorProfileOnce(): OperatorProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOperatorProfile(profile: OperatorProfileEntity)

    @Query("SELECT * FROM memory_facts ORDER BY updatedAt DESC")
    fun observeMemoryFacts(): Flow<List<MemoryFactEntity>>

    @Query("SELECT * FROM memory_facts ORDER BY updatedAt DESC")
    suspend fun getMemoryFactsOnce(): List<MemoryFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemoryFact(fact: MemoryFactEntity): Long

    @Query("DELETE FROM memory_facts WHERE id = :id")
    suspend fun deleteMemoryFactById(id: Long)

    @Query("DELETE FROM memory_facts")
    suspend fun deleteAllMemoryFacts()

    @Query("SELECT * FROM activity_logs ORDER BY timestamp DESC LIMIT 100")
    fun observeActivityLogs(): Flow<List<ActivityLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertActivityLog(entry: ActivityLogEntity): Long

    @Query("DELETE FROM activity_logs")
    suspend fun clearActivityLogs()

    @Query(
        "SELECT * FROM action_traces WHERE appPackage = :pkg AND subGoalKey = :subGoal " +
            "AND screenWidth = :width AND screenHeight = :height LIMIT 1"
    )
    suspend fun findActionTrace(
        pkg: String,
        subGoal: String,
        width: Int,
        height: Int
    ): ActionTraceEntity?

    @Query("SELECT * FROM action_traces ORDER BY lastUsedAt DESC LIMIT 50")
    suspend fun getRecentTraces(): List<ActionTraceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertActionTrace(trace: ActionTraceEntity): Long

    @Query("DELETE FROM action_traces")
    suspend fun clearActionTraces()
}
