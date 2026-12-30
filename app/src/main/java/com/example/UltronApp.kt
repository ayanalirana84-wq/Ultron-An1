package com.example

import android.app.Application
import com.example.agent.AppCapabilityRegistry
import com.example.agent.AutonomousReActLoop
import com.example.agent.GuardedShellExecutor
import com.example.agent.MultimodalInputPipeline
import com.example.agent.PrivilegeDetector
import com.example.agent.UltronChatClient
import com.example.data.db.UltronDatabase
import com.example.data.db.UltronMemoryRepository
import com.example.data.files.FilesRepository
import com.example.data.prefs.UltronPreferences
import com.example.permissions.PermissionManager
import com.example.security.KeystoreVault
import com.example.services.ShizukuController
import com.example.tools.ConfirmationManager
import com.example.tools.DeviceInfoProvider
import com.example.tools.UltronToolExecutor
import com.example.voice.CoreAccessKeyValidator
import com.example.voice.VoiceSessionStateHolder

class UltronApp : Application() {

    lateinit var keystoreVault: KeystoreVault
        private set
    lateinit var database: UltronDatabase
        private set
    lateinit var memoryRepository: UltronMemoryRepository
        private set
    lateinit var preferences: UltronPreferences
        private set
    lateinit var filesRepository: FilesRepository
        private set
    lateinit var shizukuController: ShizukuController
        private set
    lateinit var permissionManager: PermissionManager
        private set
    lateinit var confirmationManager: ConfirmationManager
        private set
    lateinit var deviceInfoProvider: DeviceInfoProvider
        private set
    lateinit var privilegeDetector: PrivilegeDetector
        private set
    lateinit var guardedShellExecutor: GuardedShellExecutor
        private set
    lateinit var appRegistry: AppCapabilityRegistry
        private set
    lateinit var multimodalPipeline: MultimodalInputPipeline
        private set
    lateinit var autonomousLoop: AutonomousReActLoop
        private set
    lateinit var toolExecutor: UltronToolExecutor
        private set
    lateinit var chatClient: UltronChatClient
        private set
    lateinit var voiceStateHolder: VoiceSessionStateHolder
        private set
    lateinit var keyValidator: CoreAccessKeyValidator
        private set

    override fun onCreate() {
        super.onCreate()
        keystoreVault = KeystoreVault(this)
        database = UltronDatabase.build(this)
        memoryRepository = UltronMemoryRepository(database.ultronDao(), keystoreVault)
        preferences = UltronPreferences(this)
        filesRepository = FilesRepository(this)
        shizukuController = ShizukuController(this)
        permissionManager = PermissionManager(this, shizukuController)
        confirmationManager = ConfirmationManager()
        deviceInfoProvider = DeviceInfoProvider(this)
        privilegeDetector = PrivilegeDetector(shizukuController)
        guardedShellExecutor = GuardedShellExecutor(shizukuController, memoryRepository, confirmationManager)
        appRegistry = AppCapabilityRegistry(this)
        multimodalPipeline = MultimodalInputPipeline(this)
        autonomousLoop = AutonomousReActLoop(
            context = this,
            keystoreVault = keystoreVault,
            memoryRepository = memoryRepository,
            filesRepository = filesRepository,
            shizukuController = shizukuController,
            privilegeDetector = privilegeDetector,
            guardedShellExecutor = guardedShellExecutor,
            appRegistry = appRegistry,
            multimodalPipeline = multimodalPipeline,
            confirmationManager = confirmationManager
        )
        toolExecutor = UltronToolExecutor(
            context = this,
            memoryRepository = memoryRepository,
            filesRepository = filesRepository,
            deviceInfoProvider = deviceInfoProvider,
            confirmationManager = confirmationManager,
            preferences = preferences,
            shizukuController = shizukuController,
            appRegistry = appRegistry,
            privilegeDetector = privilegeDetector,
            autonomousLoop = autonomousLoop
        )
        chatClient = UltronChatClient(
            keystoreVault = keystoreVault,
            memoryRepository = memoryRepository,
            preferences = preferences,
            toolExecutor = toolExecutor,
            multimodalPipeline = multimodalPipeline,
            privilegeDetector = privilegeDetector
        )
        voiceStateHolder = VoiceSessionStateHolder()
        keyValidator = CoreAccessKeyValidator()
    }
}
