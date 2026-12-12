package com.x1npar1.yasar.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.x1npar1.yasar.core.log.YasarLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

interface SettingsSource {
    val settings: Flow<YasarSettings>

    suspend fun current(): YasarSettings

    suspend fun update(transform: (YasarSettings) -> YasarSettings)
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "yasar_settings")

/** Stores [YasarSettings] as one JSON document in DataStore; unknown keys are ignored for forward compatibility. */
@Singleton
class SettingsRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : SettingsSource {
        private val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }
        private val key = stringPreferencesKey("settings_json")

        override val settings: Flow<YasarSettings> =
            context.dataStore.data.map { prefs -> decode(prefs[key]) }

        override suspend fun current(): YasarSettings = settings.first()

        override suspend fun update(transform: (YasarSettings) -> YasarSettings) {
            context.dataStore.edit { prefs ->
                prefs[key] = json.encodeToString(YasarSettings.serializer(), transform(decode(prefs[key])))
            }
        }

        private fun decode(raw: String?): YasarSettings =
            raw?.let {
                runCatching { json.decodeFromString(YasarSettings.serializer(), it) }
                    .onFailure { e -> YasarLog.w("Settings", "corrupt settings, using defaults", e) }
                    .getOrNull()
            } ?: YasarSettings()
    }
