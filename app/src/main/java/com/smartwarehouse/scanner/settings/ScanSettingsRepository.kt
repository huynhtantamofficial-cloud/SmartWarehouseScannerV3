package com.smartwarehouse.scanner.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "scan_settings")

data class ScanSettings(
    val antiDuplicateEnabled: Boolean = true,
    val cooldownSeconds: Int = 4,
    val stabilityFrames: Int = 2
)

@Singleton
class ScanSettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val keyAntiDup = booleanPreferencesKey("anti_duplicate_enabled")
    private val keyCooldown = intPreferencesKey("cooldown_seconds")
    private val keyFrames = intPreferencesKey("stability_frames")

    val settingsFlow: Flow<ScanSettings> = context.dataStore.data.map { prefs ->
        ScanSettings(
            antiDuplicateEnabled = prefs[keyAntiDup] ?: true,
            cooldownSeconds = prefs[keyCooldown] ?: 4,
            stabilityFrames = prefs[keyFrames] ?: 2
        )
    }

    suspend fun updateAntiDuplicate(enabled: Boolean) {
        context.dataStore.edit { it[keyAntiDup] = enabled }
    }

    suspend fun updateCooldownSeconds(seconds: Int) {
        context.dataStore.edit { it[keyCooldown] = seconds.coerceIn(1, 30) }
    }
}
