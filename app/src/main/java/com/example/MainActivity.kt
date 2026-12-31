package com.example

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.permissions.UltronPermissionKind
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.StartDestination
import com.example.ui.UltronViewModel
import com.example.ui.components.MainTab
import com.example.ui.screens.AccessKeyScreen
import com.example.ui.screens.ActionConfirmScreen
import com.example.ui.screens.FilesScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.OperatorProfileScreen
import com.example.ui.screens.PermissionsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.theme.UltronTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

object UltronRoutes {
    const val SPLASH = "splash"
    const val ACCESS_KEY = "access_key"
    const val PERMISSIONS = "permissions"
    const val PERMISSIONS_REVIEW = "permissions_review"
    const val OPERATOR_PROFILE = "operator_profile"
    const val HOME = "home"
    const val FILES = "files"
    const val MEMORY = "memory"
    const val SETTINGS = "settings"
}

class MainActivity : ComponentActivity() {
    private val latestShareIntent = MutableStateFlow<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyAssistLockscreenFlags(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        latestShareIntent.value = intent
        setContent {
            UltronTheme {
                val shareIntent by latestShareIntent.collectAsStateWithLifecycle()
                UltronRootApp(incomingIntent = shareIntent)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyAssistLockscreenFlags(intent)
        latestShareIntent.value = intent
    }

    @Suppress("DEPRECATION")
    private fun applyAssistLockscreenFlags(intent: Intent?) {
        val isAssist = intent?.action == Intent.ACTION_ASSIST ||
            intent?.action == Intent.ACTION_VOICE_COMMAND ||
            intent?.getBooleanExtra(EXTRA_FROM_ASSIST, false) == true
        if (!isAssist) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    companion object {
        const val EXTRA_FROM_ASSIST = "extra_from_assist"
    }
}

@Composable
fun UltronRootApp(
    incomingIntent: Intent? = null,
    viewModel: UltronViewModel = viewModel()
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val assistantRoleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshPermissions()
    }

    LaunchedEffect(incomingIntent) {
        if (incomingIntent != null) {
            viewModel.handleIncomingIntent(incomingIntent, MainActivity.EXTRA_FROM_ASSIST)
        }
    }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val profile by viewModel.operatorProfile.collectAsStateWithLifecycle()
    val memoryFacts by viewModel.memoryFacts.collectAsStateWithLifecycle()
    val activityLogs by viewModel.activityLogs.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val chatMessages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val isChatThinking by viewModel.isChatThinking.collectAsStateWithLifecycle()
    val autoSpeakReplies by viewModel.autoSpeakReplies.collectAsStateWithLifecycle()
    val pendingConfirmation by viewModel.pendingConfirmation.collectAsStateWithLifecycle()
    val permissionStatuses by viewModel.permissionStatuses.collectAsStateWithLifecycle()
    val isDigitalAssistantActive by viewModel.isDigitalAssistantActive.collectAsStateWithLifecycle()
    val filesState by viewModel.filesState.collectAsStateWithLifecycle()
    val isValidatingKey by viewModel.isValidatingKey.collectAsStateWithLifecycle()
    val keyError by viewModel.keyError.collectAsStateWithLifecycle()
    val shizukuState by viewModel.shizukuState.collectAsStateWithLifecycle()
    val privilegeSnapshot by viewModel.privilegeSnapshot.collectAsStateWithLifecycle()
    val pendingAttachments by viewModel.pendingAttachments.collectAsStateWithLifecycle()
    val dryRunEnabled by viewModel.dryRunEnabled.collectAsStateWithLifecycle()
    val allowRootEnabled by viewModel.allowRootEnabled.collectAsStateWithLifecycle()
    val agentSteps by viewModel.agentSteps.collectAsStateWithLifecycle()
    val isAgentRunning by viewModel.isAgentRunning.collectAsStateWithLifecycle()
    val lastAgentReport by viewModel.lastAgentReport.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissions()
    }

    fun navigateTab(tab: MainTab) {
        val route = when (tab) {
            MainTab.HOME -> UltronRoutes.HOME
            MainTab.FILES -> UltronRoutes.FILES
            MainTab.MEMORY -> UltronRoutes.MEMORY
            MainTab.SETTINGS -> UltronRoutes.SETTINGS
        }
        navController.navigate(route) {
            popUpTo(UltronRoutes.HOME) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = UltronRoutes.SPLASH,
            enterTransition = {
                slideInHorizontally(animationSpec = tween(280)) { (it * 0.25f).toInt() } +
                    fadeIn(animationSpec = tween(240))
            },
            exitTransition = {
                slideOutHorizontally(animationSpec = tween(260)) { -(it * 0.14f).toInt() } +
                    fadeOut(animationSpec = tween(200))
            },
            popEnterTransition = {
                slideInHorizontally(animationSpec = tween(280)) { -(it * 0.20f).toInt() } +
                    fadeIn(animationSpec = tween(240))
            },
            popExitTransition = {
                slideOutHorizontally(animationSpec = tween(260)) { (it * 0.25f).toInt() } +
                    fadeOut(animationSpec = tween(200))
            }
        ) {
            composable(UltronRoutes.SPLASH) {
                SplashScreen(
                    onSplashComplete = {
                        scope.launch {
                            val target = when (viewModel.resolveStartDestination()) {
                                StartDestination.AccessKey -> UltronRoutes.ACCESS_KEY
                                StartDestination.Permissions -> UltronRoutes.PERMISSIONS
                                StartDestination.OperatorProfile -> UltronRoutes.OPERATOR_PROFILE
                                StartDestination.Home,
                                StartDestination.Loading -> UltronRoutes.HOME
                            }
                            navController.navigate(target) {
                                popUpTo(UltronRoutes.SPLASH) { inclusive = true }
                            }
                        }
                    }
                )
            }

            composable(UltronRoutes.ACCESS_KEY) {
                AccessKeyScreen(
                    isValidating = isValidatingKey,
                    errorMessage = keyError,
                    onActivate = { rawKey ->
                        viewModel.validateAndSaveAccessKey(rawKey) {
                            navController.navigate(UltronRoutes.PERMISSIONS) {
                                popUpTo(UltronRoutes.ACCESS_KEY) { inclusive = true }
                            }
                        }
                    },
                    onClearError = { viewModel.clearKeyError() }
                )
            }

            composable(UltronRoutes.PERMISSIONS) {
                PermissionsScreen(
                    statuses = permissionStatuses,
                    permissionManager = viewModel.permissionManager,
                    onRefresh = { viewModel.refreshPermissions() },
                    onContinue = {
                        navController.navigate(UltronRoutes.OPERATOR_PROFILE) {
                            popUpTo(UltronRoutes.PERMISSIONS) { inclusive = true }
                        }
                    }
                )
            }

            composable(UltronRoutes.PERMISSIONS_REVIEW) {
                PermissionsScreen(
                    statuses = permissionStatuses,
                    permissionManager = viewModel.permissionManager,
                    onRefresh = { viewModel.refreshPermissions() },
                    onContinue = { navController.popBackStack() },
                    continueLabel = "Done"
                )
            }

            composable(UltronRoutes.OPERATOR_PROFILE) {
                OperatorProfileScreen(
                    existingProfile = profile,
                    onSaveProfile = { fullName, callName, languages, about ->
                        viewModel.saveOperatorProfile(fullName, callName, languages, about) {
                            navController.navigate(UltronRoutes.HOME) {
                                popUpTo(UltronRoutes.OPERATOR_PROFILE) { inclusive = true }
                            }
                        }
                    }
                )
            }

            composable(UltronRoutes.HOME) {
                HomeScreen(
                    operatorProfile = profile,
                    voiceState = voiceState,
                    chatMessages = chatMessages,
                    isChatThinking = isChatThinking,
                    autoSpeakReplies = autoSpeakReplies,
                    latestActivity = activityLogs.firstOrNull(),
                    privilegeSnapshot = privilegeSnapshot,
                    pendingAttachments = pendingAttachments,
                    dryRunEnabled = dryRunEnabled,
                    allowRootEnabled = allowRootEnabled,
                    agentSteps = agentSteps,
                    isAgentRunning = isAgentRunning,
                    lastAgentReport = lastAgentReport,
                    onStartService = { viewModel.startVoiceServiceIfReady() },
                    onOrbClick = { viewModel.onOrbTapped() },
                    onToggleListening = { viewModel.toggleListeningService() },
                    onOpenActivityLog = { navigateTab(MainTab.SETTINGS) },
                    onAttachUri = { uri, isShot -> viewModel.attachUri(uri, isShot) },
                    onCaptureScreen = { viewModel.attachCapturedScreenshot() },
                    onRemoveAttachment = { id -> viewModel.removeAttachment(id) },
                    onToggleDryRun = { viewModel.toggleDryRun() },
                    onToggleAllowRoot = { viewModel.toggleAllowRoot() },
                    onToggleAutoSpeak = { viewModel.toggleAutoSpeak() },
                    onSpeakMessage = { text -> viewModel.speakText(text) },
                    onClearChat = { viewModel.clearChat() },
                    onSubmitTask = { goal -> viewModel.submitMultimodalTask(goal) },
                    onDismissReport = { viewModel.clearAgentReport() },
                    onSelectTab = ::navigateTab
                )
            }

            composable(UltronRoutes.FILES) {
                FilesScreen(
                    filesState = filesState,
                    onRefresh = { viewModel.refreshFiles() },
                    onSearchChange = { viewModel.setFileSearchQuery(it) },
                    onOpenFolder = { viewModel.openFolder(it) },
                    onNavigateUp = { viewModel.navigateUpFolder() },
                    onReadFile = { viewModel.readFileText(it) },
                    onGetDetails = { viewModel.getFileDetails(it) },
                    onCreate = { name, content, isFolder ->
                        viewModel.createFileOrFolder(name, content, isFolder)
                    },
                    onSaveText = { path, text -> viewModel.saveFileText(path, text) },
                    onRename = { path, newName -> viewModel.renameFile(path, newName) },
                    onMove = { path, dest -> viewModel.moveFile(path, dest) },
                    onDelete = { path -> viewModel.deleteFile(path) },
                    onSelectTab = ::navigateTab
                )
            }

            composable(UltronRoutes.MEMORY) {
                MemoryScreen(
                    facts = memoryFacts,
                    onAddFact = { cat, fact -> viewModel.addMemoryFact(cat, fact) },
                    onUpdateFact = { id, cat, fact -> viewModel.updateMemoryFact(id, cat, fact) },
                    onDeleteFact = { id -> viewModel.deleteMemoryFact(id) },
                    onEraseAll = { viewModel.eraseAllMemory() },
                    onSelectTab = ::navigateTab
                )
            }

            composable(UltronRoutes.SETTINGS) {
                SettingsScreen(
                    settings = settings,
                    shizukuState = shizukuState,
                    isDigitalAssistantActive = isDigitalAssistantActive,
                    activityLogs = activityLogs,
                    isValidatingKey = isValidatingKey,
                    keyError = keyError,
                    onSaveNewKey = { raw, done ->
                        viewModel.validateAndSaveAccessKey(raw, done)
                    },
                    onClearKeyError = { viewModel.clearKeyError() },
                    onReviewPermissions = {
                        navController.navigate(UltronRoutes.PERMISSIONS_REVIEW)
                    },
                    onShizukuAction = { viewModel.requestShizukuConnection() },
                    onSetDefaultAssistant = {
                        runCatching {
                            assistantRoleLauncher.launch(viewModel.permissionManager.buildDigitalAssistantRoleIntent())
                        }.onFailure {
                            context.startActivity(
                                viewModel.permissionManager.buildSettingsIntent(UltronPermissionKind.DIGITAL_ASSISTANT)
                            )
                        }
                    },
                    onPreviewAssistantOverlay = {
                        context.startActivity(
                            Intent(context, UltronAssistOverlayActivity::class.java).apply {
                                putExtra(UltronAssistOverlayActivity.EXTRA_PREVIEW_ONLY, true)
                            }
                        )
                    },
                    onToggleWakeWord = { viewModel.toggleWakeWord() },
                    onToggleWebAccess = { viewModel.toggleWebAccess() },
                    onToggleAskBeforeRisky = { viewModel.toggleAskBeforeRisky() },
                    onCycleVoice = { viewModel.cycleVoice() },
                    onClearLogs = { viewModel.clearActivityLogs() },
                    onSelectTab = ::navigateTab
                )
            }
        }

        AnimatedVisibility(
            visible = pendingConfirmation != null,
            enter = slideInVertically(animationSpec = tween(280)) { it / 2 } + fadeIn(tween(220)),
            exit = slideOutVertically(animationSpec = tween(220)) { it / 2 } + fadeOut(tween(180))
        ) {
            pendingConfirmation?.let { req ->
                ActionConfirmScreen(
                    request = req,
                    onConfirm = { viewModel.resolveConfirmation(true) },
                    onCancel = { viewModel.resolveConfirmation(false) }
                )
            }
        }
    }
}
