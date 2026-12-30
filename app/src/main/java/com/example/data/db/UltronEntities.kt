package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "operator_profile")
data class OperatorProfileEntity(
    @PrimaryKey val id: Int = 1,
    val encryptedFullName: String,
    val encryptedCallName: String,
    val encryptedLanguages: String,
    val encryptedAbout: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "memory_facts")
data class MemoryFactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val encryptedCategory: String,
    val encryptedFact: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "activity_logs")
data class ActivityLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val encryptedAction: String,
    val encryptedDetail: String,
    val status: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "action_traces")
data class ActionTraceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val appPackage: String,
    val subGoalKey: String,
    val screenWidth: Int,
    val screenHeight: Int,
    val encryptedStepsJson: String,
    val successCount: Int = 1,
    val lastUsedAt: Long = System.currentTimeMillis()
)

data class OperatorProfile(
    val fullName: String,
    val callName: String,
    val languages: String,
    val about: String,
    val updatedAt: Long = System.currentTimeMillis()
)

data class MemoryFact(
    val id: Long = 0,
    val category: String,
    val fact: String,
    val updatedAt: Long = System.currentTimeMillis()
)

data class ActivityLogEntry(
    val id: Long = 0,
    val action: String,
    val detail: String,
    val status: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class ActionTrace(
    val id: Long = 0,
    val appPackage: String,
    val subGoalKey: String,
    val screenWidth: Int,
    val screenHeight: Int,
    val stepsJson: String,
    val successCount: Int,
    val lastUsedAt: Long
)
