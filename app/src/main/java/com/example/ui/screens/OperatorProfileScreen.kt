package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.db.OperatorProfile
import com.example.ui.components.UltronBackground
import com.example.ui.components.UltronPrimaryButton
import com.example.ui.components.UltronTextField
import com.example.ui.theme.UltronTextMuted
import com.example.ui.theme.UltronTextPrimary

@Composable
fun OperatorProfileScreen(
    existingProfile: OperatorProfile?,
    onSaveProfile: (fullName: String, callName: String, languages: String, about: String) -> Unit
) {
    var fullName by remember(existingProfile) { mutableStateOf(existingProfile?.fullName ?: "") }
    var callName by remember(existingProfile) { mutableStateOf(existingProfile?.callName ?: "") }
    var languages by remember(existingProfile) {
        mutableStateOf(existingProfile?.languages ?: "")
    }
    var about by remember(existingProfile) { mutableStateOf(existingProfile?.about ?: "") }

    UltronBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 20.dp)
                .testTag("operator_profile_screen"),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Who is my operator?",
                    color = UltronTextPrimary,
                    style = MaterialTheme.typography.headlineMedium
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "I use this to address and help you.",
                    color = UltronTextMuted,
                    style = MaterialTheme.typography.bodyLarge
                )

                Spacer(modifier = Modifier.height(24.dp))

                UltronTextField(
                    value = fullName,
                    onValueChange = { fullName = it },
                    placeholder = "Your name",
                    testTag = "operator_full_name"
                )

                Spacer(modifier = Modifier.height(14.dp))

                UltronTextField(
                    value = callName,
                    onValueChange = { callName = it },
                    placeholder = "What should I call you?",
                    testTag = "operator_call_name"
                )

                Spacer(modifier = Modifier.height(14.dp))

                UltronTextField(
                    value = languages,
                    onValueChange = { languages = it },
                    placeholder = "Language: Urdu, English",
                    testTag = "operator_languages"
                )

                Spacer(modifier = Modifier.height(14.dp))

                UltronTextField(
                    value = about,
                    onValueChange = { about = it },
                    placeholder = "About you and your work",
                    singleLine = false,
                    minLines = 2,
                    testTag = "operator_about"
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            UltronPrimaryButton(
                text = "Save profile",
                onClick = {
                    onSaveProfile(
                        fullName,
                        callName,
                        languages.ifBlank { "Urdu, Roman Urdu, English" },
                        about
                    )
                },
                testTag = "save_profile_button"
            )
        }
    }
}
