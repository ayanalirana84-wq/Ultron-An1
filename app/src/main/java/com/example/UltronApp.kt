package com.example

import android.app.Application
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
    lateinit var toolExecutor: UltronToolExecutor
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
        toolExecutor = UltronToolExecutor(
            context = this,
            memoryRepository = memoryRepository,
            filesRepository = filesRepository,
            deviceInfoProvider = deviceInfoProvider,
            confirmationManager = confirmationManager,
            preferences = preferences,
            shizukuController = shizukuController
        )
        voiceStateHolder = VoiceSessionStateHolder()
        keyValidator = CoreAccessKeyValidator()
    }
}
