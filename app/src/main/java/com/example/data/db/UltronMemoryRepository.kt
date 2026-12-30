package com.example.data.db

import com.example.security.KeystoreVault
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class UltronMemoryRepository(
    private val dao: UltronDao,
    private val vault: KeystoreVault
) {
    val operatorProfile: Flow<OperatorProfile?> = dao.observeOperatorProfile().map { entity ->
        entity?.let { decryptProfile(it) }
    }

    val memoryFacts: Flow<List<MemoryFact>> = dao.observeMemoryFacts().map { list ->
        list.map { decryptFact(it) }
    }

    val activityLogs: Flow<List<ActivityLogEntry>> = dao.observeActivityLogs().map { list ->
        list.map { decryptLog(it) }
    }

    suspend fun getOperatorProfileOnce(): OperatorProfile? {
        return dao.getOperatorProfileOnce()?.let { decryptProfile(it) }
    }

    suspend fun getMemoryFactsOnce(): List<MemoryFact> {
        return dao.getMemoryFactsOnce().map { decryptFact(it) }
    }

    suspend fun saveOperatorProfile(profile: OperatorProfile) {
        val now = System.currentTimeMillis()
        dao.upsertOperatorProfile(
            OperatorProfileEntity(
                id = 1,
                encryptedFullName = vault.encrypt(profile.fullName.trim()),
                encryptedCallName = vault.encrypt(profile.callName.trim()),
                encryptedLanguages = vault.encrypt(profile.languages.trim()),
                encryptedAbout = vault.encrypt(profile.about.trim()),
                updatedAt = now
            )
        )
        // Seed / sync core operator facts into encrypted memory for easy inspection & editing
        syncOperatorFacts(profile)
    }

    private suspend fun syncOperatorFacts(profile: OperatorProfile) {
        val existing = getMemoryFactsOnce()
        suspend fun upsertByCategory(category: String, value: String) {
            if (value.isBlank()) return
            val match = existing.firstOrNull { it.category.equals(category, ignoreCase = true) }
            if (match != null) {
                updateMemoryFact(match.id, category, value)
            } else {
                addMemoryFact(category, value)
            }
        }
        upsertByCategory("Name", profile.callName.ifBlank { profile.fullName })
        if (profile.about.isNotBlank()) {
            upsertByCategory("Work", profile.about)
        }
        if (profile.languages.isNotBlank()) {
            upsertByCategory("Language", profile.languages)
        }
    }

    suspend fun addMemoryFact(category: String, fact: String): Long {
        return dao.insertMemoryFact(
            MemoryFactEntity(
                encryptedCategory = vault.encrypt(category.trim().ifBlank { "Note" }),
                encryptedFact = vault.encrypt(fact.trim()),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateMemoryFact(id: Long, category: String, fact: String) {
        dao.insertMemoryFact(
            MemoryFactEntity(
                id = id,
                encryptedCategory = vault.encrypt(category.trim().ifBlank { "Note" }),
                encryptedFact = vault.encrypt(fact.trim()),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteMemoryFact(id: Long) {
        dao.deleteMemoryFactById(id)
    }

    suspend fun eraseAllMemory() {
        dao.deleteAllMemoryFacts()
    }

    suspend fun logActivity(action: String, detail: String = "", status: String = "Done") {
        dao.insertActivityLog(
            ActivityLogEntity(
                encryptedAction = vault.encrypt(action),
                encryptedDetail = vault.encrypt(detail),
                status = status,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    suspend fun clearActivityLogs() {
        dao.clearActivityLogs()
    }

    suspend fun findActionTrace(
        appPackage: String,
        subGoal: String,
        width: Int,
        height: Int
    ): ActionTrace? {
        val normalizedGoal = normalizeSubGoal(subGoal)
        return dao.findActionTrace(appPackage, normalizedGoal, width, height)?.let { entity ->
            ActionTrace(
                id = entity.id,
                appPackage = entity.appPackage,
                subGoalKey = entity.subGoalKey,
                screenWidth = entity.screenWidth,
                screenHeight = entity.screenHeight,
                stepsJson = vault.decrypt(entity.encryptedStepsJson) ?: "[]",
                successCount = entity.successCount,
                lastUsedAt = entity.lastUsedAt
            )
        }
    }

    suspend fun saveActionTrace(
        appPackage: String,
        subGoal: String,
        width: Int,
        height: Int,
        stepsJson: String
    ) {
        val normalizedGoal = normalizeSubGoal(subGoal)
        val existing = dao.findActionTrace(appPackage, normalizedGoal, width, height)
        dao.upsertActionTrace(
            ActionTraceEntity(
                id = existing?.id ?: 0L,
                appPackage = appPackage,
                subGoalKey = normalizedGoal,
                screenWidth = width,
                screenHeight = height,
                encryptedStepsJson = vault.encrypt(stepsJson),
                successCount = (existing?.successCount ?: 0) + 1,
                lastUsedAt = System.currentTimeMillis()
            )
        )
    }

    private fun normalizeSubGoal(raw: String): String {
        return raw.trim().lowercase().replace(Regex("\\s+"), " ").take(96)
    }

    private fun decryptProfile(entity: OperatorProfileEntity): OperatorProfile {
        return OperatorProfile(
            fullName = vault.decrypt(entity.encryptedFullName) ?: "",
            callName = vault.decrypt(entity.encryptedCallName) ?: "",
            languages = vault.decrypt(entity.encryptedLanguages) ?: "",
            about = vault.decrypt(entity.encryptedAbout) ?: "",
            updatedAt = entity.updatedAt
        )
    }

    private fun decryptFact(entity: MemoryFactEntity): MemoryFact {
        return MemoryFact(
            id = entity.id,
            category = vault.decrypt(entity.encryptedCategory) ?: "Note",
            fact = vault.decrypt(entity.encryptedFact) ?: "",
            updatedAt = entity.updatedAt
        )
    }

    private fun decryptLog(entity: ActivityLogEntity): ActivityLogEntry {
        return ActivityLogEntry(
            id = entity.id,
            action = vault.decrypt(entity.encryptedAction) ?: "",
            detail = vault.decrypt(entity.encryptedDetail) ?: "",
            status = entity.status,
            timestamp = entity.timestamp
        )
    }
}
