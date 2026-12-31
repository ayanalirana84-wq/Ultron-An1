package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.db.ActivityLogEntry
import com.example.data.prefs.UltronSettingsState
import com.example.services.ShizukuConnectionState
import com.example.ui.components.MainTab
import com.example.ui.components.UltronBackground
import com.example.ui.components.UltronBottomNavBar
import com.example.ui.components.UltronCardRow
import com.example.ui.components.UltronInfoDialog
import com.example.ui.components.UltronTextField
import com.example.ui.theme.UltronCardBg
import com.example.ui.theme.UltronCrimsonBright
import com.example.ui.theme.UltronTextMuted
import com.example.ui.theme.UltronTextPrimary
import com.example.ui.theme.iosStaggeredEnter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: UltronSettingsState,
    shizukuState: ShizukuConnectionState,
    isDigitalAssistantActive: Boolean,
    activityLogs: List<ActivityLogEntry>,
    isValidatingKey: Boolean,
    keyError: String?,
    onSaveNewKey: (String, () -> Unit) -> Unit,
    onClearKeyError: () -> Unit,
    onReviewPermissions: () -> Unit,
    onShizukuAction: () -> Unit,
    onSetDefaultAssistant: () -> Unit,
    onPreviewAssistantOverlay: () -> Unit,
    onToggleWakeWord: () -> Unit,
    onToggleWebAccess: () -> Unit,
    onToggleAskBeforeRisky: () -> Unit,
    onCycleVoice: () -> Unit,
    onClearLogs: () -> Unit,
    onSelectTab: (MainTab) -> Unit
) {
    var showChangeKeyDialog by remember { mutableStateOf(false) }
    var showActivityLogDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    if (showChangeKeyDialog) {
        var newKey by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = {
                onClearKeyError()
                showChangeKeyDialog = false
            },
            containerColor = UltronCardBg,
            title = { Text("Change core access key", color = UltronTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Paste your new core access key. It stays encrypted on this phone.",
                        color = UltronTextMuted,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    UltronTextField(
                        value = newKey,
                        onValueChange = {
                            newKey = it
                            onClearKeyError()
                        },
                        placeholder = "Core access key",
                        visualTransformation = PasswordVisualTransformation()
                    )
                    if (!keyError.isNullOrBlank()) {
                        Text(keyError, color = UltronCrimsonBright, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isValidatingKey && newKey.isNotBlank(),
                    onClick = {
                        onSaveNewKey(newKey) {
                            showChangeKeyDialog = false
                        }
                    }
                ) {
                    Text(
                        text = if (isValidatingKey) "Checking..." else "Save",
                        color = UltronCrimsonBright,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    onClearKeyError()
                    showChangeKeyDialog = false
                }) {
                    Text("Cancel", color = UltronTextMuted)
                }
            }
        )
    }

    if (showActivityLogDialog) {
        val fmt = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()) }
        AlertDialog(
            onDismissRequest = { showActivityLogDialog = false },
            containerColor = UltronCardBg,
            title = { Text("Activity log", color = UltronTextPrimary) },
            text = {
                if (activityLogs.isEmpty()) {
                    Text("No recorded actions yet.", color = UltronTextMuted)
                } else {
                    LazyColumn(
                        modifier = Modifier.height(300.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(activityLogs, key = { it.id }) { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.action, color = UltronTextPrimary, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        fmt.format(Date(entry.timestamp)),
                                        color = UltronTextMuted,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                Text(
                                    entry.status,
                                    color = UltronCrimsonBright,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showActivityLogDialog = false }) {
                    Text("Close", color = UltronCrimsonBright, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = if (activityLogs.isNotEmpty()) {
                {
                    TextButton(onClick = onClearLogs) {
                        Text("Clear", color = UltronTextMuted)
                    }
                }
            } else null
        )
    }

    if (showAboutDialog) {
        UltronInfoDialog(
            title = "Ultron by RonzLabs (v2.5)",
            body = "Ultron v2.5 is your personal Android voice and digital assistant with compact floating overlay UI, Shizuku & Accessibility control, and anytime wake-word recovery.\n\nCreator: Muhammad Ayan Ali\nContact: ronzlabsofficial@gmail.com",
            confirmLabel = "Close",
            onConfirm = { showAboutDialog = false },
            onDismiss = { showAboutDialog = false }
        )
    }

    UltronBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .testTag("settings_screen"),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 24.dp, vertical = 16.dp)
            ) {
                Text(
                    text = "Settings",
                    color = UltronTextPrimary,
                    style = MaterialTheme.typography.headlineMedium
                )

                Spacer(modifier = Modifier.height(20.dp))

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        UltronCardRow(
                            title = "Core access key",
                            actionLabel = "Change",
                            onActionClick = { showChangeKeyDialog = true },
                            modifier = Modifier.iosStaggeredEnter(0),
                            testTag = "setting_core_key"
                        )
                    }
                    item {
                        UltronCardRow(
                            title = "Permissions",
                            actionLabel = "Review",
                            onActionClick = onReviewPermissions,
                            modifier = Modifier.iosStaggeredEnter(1),
                            testTag = "setting_permissions"
                        )
                    }
                    item {
                        UltronCardRow(
                            title = "Shizuku connection",
                            actionLabel = shizukuState.statusLabel,
                            isSuccessState = shizukuState.isReady,
                            onActionClick = onShizukuAction,
                            modifier = Modifier.iosStaggeredEnter(2),
                            testTag = "setting_shizuku"
                        )
                    }
                    item {
                        UltronCardRow(
                            title = "Default digital assistant",
                            actionLabel = if (isDigitalAssistantActive) "Active" else "Set up",
                            isSuccessState = isDigitalAssistantActive,
                            onActionClick = onSetDefaultAssistant,
                            modifier = Modifier.iosStaggeredEnter(3),
                            testTag = "setting_digital_assistant"
                        )
                    }
                    item {
                        UltronCardRow(
                            title = "Mini assistant overlay",
                            actionLabel = "Preview",
                            onActionClick = onPreviewAssistantOverlay,
                            modifier = Modifier.iosStaggeredEnter(4),
                            testTag = "setting_assist_overlay"
                        )
                    }
                    item {
                        UltronCardRow(
                            title = "Wake word: Ultron",
                            actionLabel = if (settings.wakeWordEnabled) "On" else "Off",
                            onActionClick = onToggleWakeWord,
                            modifier = Modifier.iosStaggeredEnter(5),
                            testTag = "setting_wake_word"
                        )
                    }
                    item {
                        UltronCardRow(
                            title = "Web access",
                            actionLabel = if (settings.webAccessEnabled) "On" else "Off",
                            onActionClick = onToggleWebAccess,
                            modifier = Modifier.iosStaggeredEnter(6),
                            testTag = "setting_web_access"
                        )
                    }
                    item {
                        UltronCardRow(
                            title = "Ask before risky actions",
                            actionLabel = if (settings.askBeforeRiskyActions) "On" else "Off",
                            onActionClick = onToggleAskBeforeRisky,
                            modifier = Modifier.iosStaggeredEnter(7),
                            testTag = "setting_ask_risky"
                        )
                    }
                    item {
                        UltronCardRow(
                            title = "Voice",
                            actionLabel = settings.selectedVoice,
                            onActionClick = onCycleVoice,
                            modifier = Modifier.iosStaggeredEnter(8),
                            testTag = "setting_voice"
                        )
                    }
                    item {
                        UltronCardRow(
                            title = "Activity log",
                            actionLabel = "View",
                            onActionClick = { showActivityLogDialog = true },
                            modifier = Modifier.iosStaggeredEnter(9),
                            testTag = "setting_activity_log"
                        )
                    }
                    item {
                        UltronCardRow(
                            title = "About RonzLabs",
                            actionLabel = "Open",
                            onActionClick = { showAboutDialog = true },
                            modifier = Modifier.iosStaggeredEnter(10),
                            testTag = "setting_about"
                        )
                    }
                }
            }

            UltronBottomNavBar(
                selectedTab = MainTab.SETTINGS,
                onSelectTab = onSelectTab
            )
        }
    }
}
