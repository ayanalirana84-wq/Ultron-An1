package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.ActivityLogEntry
import com.example.data.db.OperatorProfile
import com.example.ui.components.MainTab
import com.example.ui.components.UltronBackground
import com.example.ui.components.UltronBottomNavBar
import com.example.ui.components.UltronCardRow
import com.example.ui.components.UltronFaceOrb
import com.example.ui.components.UltronOutlinedButton
import com.example.ui.theme.UltronCrimsonBright
import com.example.ui.theme.UltronTextMuted
import com.example.ui.theme.UltronTextPrimary
import com.example.voice.VoiceUiState

@Composable
fun HomeScreen(
    operatorProfile: OperatorProfile?,
    voiceState: VoiceUiState,
    latestActivity: ActivityLogEntry?,
    onStartService: () -> Unit,
    onOrbClick: () -> Unit,
    onToggleListening: () -> Unit,
    onOpenActivityLog: () -> Unit,
    onSelectTab: (MainTab) -> Unit
) {
    LaunchedEffect(Unit) {
        onStartService()
    }

    val operatorLabel = operatorProfile?.callName?.takeIf { it.isNotBlank() }
        ?: operatorProfile?.fullName?.takeIf { it.isNotBlank() }
        ?: "Operator"

    UltronBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .testTag("home_screen"),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top-left operator badge
                Box(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Operator: $operatorLabel",
                        color = UltronTextMuted,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }

                // Center animated HUD + angular robot face + status
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(256.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onOrbClick)
                            .testTag("ultron_orb_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        UltronFaceOrb(
                            mode = voiceState.faceMode,
                            audioLevel = voiceState.audioLevel,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = voiceState.statusHeadline,
                        color = UltronTextPrimary,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 30.sp
                        ),
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = voiceState.noticeMessage ?: voiceState.transcriptLine,
                        color = if (voiceState.noticeMessage != null) UltronCrimsonBright else UltronTextMuted,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                }

                // Bottom recent action card + Stop/Start listening button
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    UltronCardRow(
                        title = latestActivity?.action ?: "Ready for commands",
                        actionLabel = latestActivity?.status ?: "Ready",
                        onActionClick = onOpenActivityLog,
                        onRowClick = onOpenActivityLog,
                        testTag = "home_recent_action"
                    )

                    UltronOutlinedButton(
                        text = if (voiceState.isServiceActive) "Stop listening" else "Start listening",
                        onClick = onToggleListening,
                        testTag = "toggle_listening_button"
                    )
                }
            }

            UltronBottomNavBar(
                selectedTab = MainTab.HOME,
                onSelectTab = onSelectTab
            )
        }
    }
}
