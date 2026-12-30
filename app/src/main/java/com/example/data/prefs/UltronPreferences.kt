package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.ultronDataStore: DataStore<Preferences> by preferencesDataStore(name = "ultron_settings")

data class UltronSettingsState(
    val onboardingComplete: Boolean = false,
    val wakeWordEnabled: Boolean = true,
    val webAccessEnabled: Boolean = true,
    val askBeforeRiskyActions: Boolean = true,
    val selectedVoice: String = "Deep"
)

class UltronPreferences(private val context: Context) {

    val settingsFlow: Flow<UltronSettingsState> = context.ultronDataStore.data.map { prefs ->
        UltronSettingsState(
            onboardingComplete = prefs[KEY_ONBOARDING_COMPLETE] ?: false,
            wakeWordEnabled = prefs[KEY_WAKE_WORD_ENABLED] ?: true,
            webAccessEnabled = prefs[KEY_WEB_ACCESS_ENABLED] ?: true,
            askBeforeRiskyActions = prefs[KEY_ASK_BEFORE_RISKY] ?: true,
            selectedVoice = prefs[KEY_VOICE] ?: "Deep"
        )
    }

    suspend fun currentSettings(): UltronSettingsState = settingsFlow.first()

    suspend fun setOnboardingComplete(complete: Boolean) {
        context.ultronDataStore.edit { it[KEY_ONBOARDING_COMPLETE] = complete }
    }

    suspend fun setWakeWordEnabled(enabled: Boolean) {
        context.ultronDataStore.edit { it[KEY_WAKE_WORD_ENABLED] = enabled }
    }

    suspend fun setWebAccessEnabled(enabled: Boolean) {
        context.ultronDataStore.edit { it[KEY_WEB_ACCESS_ENABLED] = enabled }
    }

    suspend fun setAskBeforeRiskyActions(enabled: Boolean) {
        context.ultronDataStore.edit { it[KEY_ASK_BEFORE_RISKY] = enabled }
    }

    suspend fun setSelectedVoice(voice: String) {
        context.ultronDataStore.edit { it[KEY_VOICE] = voice }
    }

    companion object {
        private val KEY_ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
        private val KEY_WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        private val KEY_WEB_ACCESS_ENABLED = booleanPreferencesKey("web_access_enabled")
        private val KEY_ASK_BEFORE_RISKY = booleanPreferencesKey("ask_before_risky")
        private val KEY_VOICE = stringPreferencesKey("selected_voice")
    }
}
