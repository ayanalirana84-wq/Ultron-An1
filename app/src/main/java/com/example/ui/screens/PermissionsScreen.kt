package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.permissions.PermissionManager
import com.example.permissions.PermissionStatusItem
import com.example.permissions.UltronPermissionKind
import com.example.ui.components.UltronBackground
import com.example.ui.components.UltronCardRow
import com.example.ui.components.UltronInfoDialog
import com.example.ui.components.UltronPrimaryButton
import com.example.ui.theme.UltronTextMuted
import com.example.ui.theme.UltronTextPrimary
import com.example.ui.theme.iosStaggeredEnter

@Composable
fun PermissionsScreen(
    statuses: List<PermissionStatusItem>,
    permissionManager: PermissionManager,
    onRefresh: () -> Unit,
    onContinue: () -> Unit,
    continueLabel: String = "Continue"
) {
    val context = LocalContext.current
    var pendingReasonKind by remember { mutableStateOf<UltronPermissionKind?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        onRefresh()
    }

    val singlePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        onRefresh()
    }

    val multiPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        onRefresh()
    }

    val roleRequestLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        onRefresh()
    }

    fun executePermissionGrant(kind: UltronPermissionKind) {
        when (kind) {
            UltronPermissionKind.MICROPHONE -> {
                singlePermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
            UltronPermissionKind.CONTACTS_AND_PHONE -> {
                multiPermLauncher.launch(
                    arrayOf(
                        Manifest.permission.READ_CONTACTS,
                        Manifest.permission.CALL_PHONE,
                        Manifest.permission.SEND_SMS
                    )
                )
            }
            UltronPermissionKind.CAMERA -> {
                singlePermLauncher.launch(Manifest.permission.CAMERA)
            }
            UltronPermissionKind.NOTIFICATIONS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !permissionManager.isNotificationPostGranted()
                ) {
                    singlePermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    context.startActivity(permissionManager.buildSettingsIntent(kind))
                }
            }
            UltronPermissionKind.ACCESSIBILITY,
            UltronPermissionKind.ALL_FILES,
            UltronPermissionKind.DISPLAY_OVER_APPS,
            UltronPermissionKind.IGNORE_BATTERY -> {
                context.startActivity(permissionManager.buildSettingsIntent(kind))
            }
            UltronPermissionKind.SHIZUKU -> {
                permissionManager.requestShizuku()
                onRefresh()
            }
            UltronPermissionKind.DIGITAL_ASSISTANT -> {
                runCatching {
                    roleRequestLauncher.launch(permissionManager.buildDigitalAssistantRoleIntent())
                }.onFailure {
                    context.startActivity(permissionManager.buildSettingsIntent(kind))
                }
            }
        }
    }

    pendingReasonKind?.let { kind ->
        UltronInfoDialog(
            title = kind.title,
            body = kind.reason,
            confirmLabel = "Allow",
            dismissLabel = "Not now",
            onConfirm = {
                pendingReasonKind = null
                executePermissionGrant(kind)
            },
            onDismiss = { pendingReasonKind = null }
        )
    }

    UltronBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp)
                .testTag("permissions_screen")
        ) {
            Text(
                text = "Give me control",
                color = UltronTextPrimary,
                style = MaterialTheme.typography.headlineMedium
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Each one can be switched off later.",
                color = UltronTextMuted,
                style = MaterialTheme.typography.bodyLarge
            )

            Spacer(modifier = Modifier.height(20.dp))

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                itemsIndexed(statuses, key = { _, it -> it.kind.name }) { idx, item ->
                    UltronCardRow(
                        title = item.kind.title,
                        actionLabel = if (item.isGranted) "Allowed" else "Allow",
                        isSuccessState = item.isGranted,
                        onActionClick = {
                            if (item.isGranted) {
                                context.startActivity(permissionManager.buildSettingsIntent(item.kind))
                            } else {
                                pendingReasonKind = item.kind
                            }
                        },
                        modifier = Modifier.iosStaggeredEnter(idx),
                        testTag = "perm_${item.kind.name.lowercase()}"
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            UltronPrimaryButton(
                text = continueLabel,
                onClick = onContinue,
                testTag = "permissions_continue_button"
            )
        }
    }
}
