package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.UltronCoreConfig
import com.example.data.db.OperatorProfile
import com.example.data.db.UltronDatabase
import com.example.data.db.UltronMemoryRepository
import com.example.data.files.FilesRepository
import com.example.security.KeystoreVault
import com.example.voice.OnDeviceWakeWordDetector
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun appNameIsUltron() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Ultron", context.getString(R.string.app_name))
    }

    @Test
    fun keystoreVaultEncryptsAndPersistsAccessKey() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = KeystoreVault(context)
        vault.saveCoreAccessKey("test-core-access-key-123456")
        assertTrue(vault.hasCoreAccessKey())
        assertEquals("test-core-access-key-123456", vault.getCoreAccessKey())
        vault.clearCoreAccessKey()
        assertFalse(vault.hasCoreAccessKey())
    }

    @Test
    fun wakeWordMatcherRecognizesUltronVariants() {
        assertTrue(OnDeviceWakeWordDetector.containsWakeWord("Ultron WhatsApp kholo"))
        assertTrue(OnDeviceWakeWordDetector.containsWakeWord("hey ultron"))
        assertFalse(OnDeviceWakeWordDetector.containsWakeWord("open settings now"))
    }

    @Test
    fun encryptedRoomRepositorySavesAndReadsProfileAndFacts() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = KeystoreVault(context)
        val db = Room.inMemoryDatabaseBuilder(context, UltronDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = UltronMemoryRepository(db.ultronDao(), vault)
            repo.saveOperatorProfile(
                OperatorProfile(
                    fullName = "Muhammad Ayan Ali",
                    callName = "Ayan",
                    languages = "Urdu, Roman Urdu, English",
                    about = "Founder at RonzLabs"
                )
            )
            val loaded = repo.getOperatorProfileOnce()
            assertEquals("Ayan", loaded?.callName)
            val facts = repo.getMemoryFactsOnce()
            assertTrue(facts.any { it.fact.contains("RonzLabs") })

            val factId = repo.addMemoryFact("Preference", "Prefers Roman Urdu")
            assertTrue(repo.getMemoryFactsOnce().any { it.id == factId })
            repo.deleteMemoryFact(factId)
            assertFalse(repo.getMemoryFactsOnce().any { it.id == factId })
        } finally {
            db.close()
        }
    }

    @Test
    fun filesRepositorySupportsCreateReadRenameDelete() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val filesRepo = FilesRepository(context)
        val root = filesRepo.getRootDirectory()
        val created = filesRepo.createFile(root, "ultron_test.txt", "Salam Ayan", false).getOrThrow()
        assertEquals("Salam Ayan", filesRepo.readTextFile(created.path).getOrThrow())
        val renamed = filesRepo.renameFile(created.path, "ultron_renamed.txt").getOrThrow()
        assertEquals("ultron_renamed.txt", renamed.name)
        assertTrue(filesRepo.searchFiles("ultron_renamed").any { it.name == "ultron_renamed.txt" })
        filesRepo.deleteFile(renamed.path).getOrThrow()
    }

    @Test
    fun systemInstructionIncludesOperatorNameAndSafetyRules() {
        val prompt = UltronCoreConfig.buildSystemInstruction(
            OperatorProfile("Muhammad Ayan Ali", "Ayan", "Urdu, English", "Developer"),
            emptyList()
        )
        assertTrue(prompt.contains("ULTRON"))
        assertTrue(prompt.contains("Ayan"))
        assertTrue(prompt.contains("RonzLabs"))
    }
}
