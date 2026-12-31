package com.example

import android.content.Context
import android.media.AudioManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.agent.AppCapabilityRegistry
import com.example.agent.AttachmentKind
import com.example.agent.ExecutionMode
import com.example.agent.GuardedShellExecutor
import com.example.agent.MultimodalInputPipeline
import com.example.agent.UltronChatClient
import com.example.core.UltronCoreConfig
import com.example.data.db.OperatorProfile
import com.example.data.db.UltronDatabase
import com.example.data.db.UltronMemoryRepository
import com.example.data.files.FilesRepository
import com.example.permissions.PermissionManager
import com.example.permissions.UltronPermissionKind
import com.example.security.KeystoreVault
import com.example.services.ShizukuController
import com.example.tools.ConfirmationManager
import com.example.voice.ChatMessage
import com.example.voice.ChatRole
import com.example.voice.OnDeviceWakeWordDetector
import com.example.voice.VoiceSessionStateHolder
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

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
    fun encryptedRoomRepositorySavesAndReadsProfileFactsAndTraces() = runTest {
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

            // Verify encrypted ActionTrace v2 cache
            repo.saveActionTrace(
                appPackage = "com.google.android.youtube",
                subGoal = "Open YouTube Downloads",
                width = 1080,
                height = 2400,
                stepsJson = """[{"tool":"tap","args":{"query":"Downloads"}}]"""
            )
            val cached = repo.findActionTrace(
                appPackage = "com.google.android.youtube",
                subGoal = "  open   youtube downloads ",
                width = 1080,
                height = 2400
            )
            assertNotNull(cached)
            assertEquals(1, cached?.successCount)
            assertTrue(cached?.stepsJson?.contains("Downloads") == true)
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

    @Test
    fun multimodalPipelineNormalizesAttachmentsAndConstraints() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pipeline = MultimodalInputPipeline(context)
        val sampleFile = File(context.cacheDir, "shot.png").apply { writeText("png-bytes") }
        val att = pipeline.ingestLocalFile(sampleFile, "image/png", isScreenshot = true)
        assertEquals(AttachmentKind.SCREENSHOT, att.kind)

        val payload = pipeline.normalizeRequest(
            goal = "  Open YouTube Downloads  ",
            attachments = listOf(att),
            allowRoot = false,
            dryRun = true,
            executionMode = ExecutionMode.AUTONOMOUS_AGENT
        )
        assertEquals("Open YouTube Downloads", payload.goal)
        assertEquals(1, payload.attachments.size)
        assertTrue(payload.constraints.dryRun)
        assertFalse(payload.constraints.allowRoot)
    }

    @Test
    fun appCapabilityRegistryResolvesSubScreenTargets() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = AppCapabilityRegistry(context)

        val (ytCap, ytDownloads) = registry.findCapabilityForTarget("open YouTube Downloads")
        assertEquals("YouTube", ytCap?.displayName)
        assertEquals("downloads", ytDownloads?.key)

        val (settingsCap, wifiSub) = registry.findCapabilityForTarget("open Settings wifi")
        assertEquals("Settings", settingsCap?.displayName)
        assertEquals("wifi", wifiSub?.key)
        assertNotNull(registry.buildTargetIntent("open Settings wifi"))
    }

    @Test
    fun guardedShellExecutorRespectsDryRunAndSecurityBlocklist() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = KeystoreVault(context)
        val db = Room.inMemoryDatabaseBuilder(context, UltronDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = UltronMemoryRepository(db.ultronDao(), vault)
            val executor = GuardedShellExecutor(
                shizukuController = ShizukuController(context),
                memoryRepository = repo,
                confirmationManager = ConfirmationManager()
            )
            val blocked = executor.execute("cat /data/misc/keystore/user_0", useRoot = true, dryRun = false, allowRoot = true)
            assertTrue(blocked.isFailure)

            val rootDisabled = executor.execute("ls /sdcard", useRoot = true, dryRun = false, allowRoot = false)
            assertTrue(rootDisabled.isFailure)

            val dry = executor.execute("ls /sdcard", useRoot = false, dryRun = true, allowRoot = false)
            assertTrue(dry.isSuccess)
            assertTrue(dry.getOrThrow().stdout.contains("DRY RUN"))
        } finally {
            db.close()
        }
    }

    @Test
    fun voiceStateHolderUnifiesSpokenAndTypedChatHistory() {
        val holder = VoiceSessionStateHolder()
        holder.appendOrUpdateTurnMessage("turn_1", ChatRole.USER, "Salam", isVoice = true)
        holder.appendOrUpdateTurnMessage("turn_1", ChatRole.USER, "Ultron", isVoice = true)
        holder.addMessage(ChatMessage(role = ChatRole.ULTRON, text = "Walaikum Assalam Ayan!", isVoice = false))

        val msgs = holder.chatMessages.value
        assertEquals(2, msgs.size)
        assertEquals("Salam Ultron", msgs[0].text)
        assertTrue(msgs[0].isVoice)
        assertEquals("Walaikum Assalam Ayan!", msgs[1].text)
        assertFalse(msgs[1].isVoice)

        holder.clearChat()
        assertTrue(holder.chatMessages.value.isEmpty())
    }

    @Test
    fun wakeWordYieldsMicrophoneOnCallsAndExternalRecordings() {
        assertTrue(OnDeviceWakeWordDetector.isCallOrCommunicationMode(AudioManager.MODE_IN_CALL))
        assertTrue(OnDeviceWakeWordDetector.isCallOrCommunicationMode(AudioManager.MODE_IN_COMMUNICATION))
        assertTrue(OnDeviceWakeWordDetector.isCallOrCommunicationMode(AudioManager.MODE_RINGTONE))
        assertFalse(OnDeviceWakeWordDetector.isCallOrCommunicationMode(AudioManager.MODE_NORMAL))

        assertTrue(OnDeviceWakeWordDetector.shouldYieldMicrophone(AudioManager.MODE_IN_CALL, false))
        assertTrue(OnDeviceWakeWordDetector.shouldYieldMicrophone(AudioManager.MODE_NORMAL, true))
        assertFalse(OnDeviceWakeWordDetector.shouldYieldMicrophone(AudioManager.MODE_NORMAL, false))
    }

    @Test
    fun permissionManagerExposesDigitalAssistantRoleAndIntent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = PermissionManager(context, ShizukuController(context))
        val statuses = pm.getAllStatuses()
        assertTrue(statuses.any { it.kind == UltronPermissionKind.DIGITAL_ASSISTANT })
        assertNotNull(pm.buildDigitalAssistantRoleIntent())
    }

    @Test
    fun chatClientRoutesBilingualWebQueriesAndSkipsActionCommands() {
        assertTrue(UltronChatClient.isLikelyWebQuery("Aaj ka weather kya hai"))
        assertTrue(UltronChatClient.isLikelyWebQuery("Dollar rate today"))
        assertFalse(UltronChatClient.isLikelyWebQuery("WhatsApp kholo"))
        assertFalse(UltronChatClient.isLikelyWebQuery("Flashlight on"))
    }
}
