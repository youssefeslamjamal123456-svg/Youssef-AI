package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.ModelMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "ofuq_prefs")

class UserPreferencesRepository(private val context: Context) {
    private val darkModeKey = booleanPreferencesKey("dark_mode_override")
    private val hasThemeOverrideKey = booleanPreferencesKey("has_theme_override")
    private val modelModeKey = stringPreferencesKey("default_model_mode")

    val darkModeOverride: Flow<Boolean?> = context.dataStore.data.map { prefs ->
        if (prefs[hasThemeOverrideKey] == true) prefs[darkModeKey] else null
    }

    val defaultModelMode: Flow<ModelMode> = context.dataStore.data.map { prefs ->
        ModelMode.fromId(prefs[modelModeKey])
    }

    suspend fun setDarkMode(isDark: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[hasThemeOverrideKey] = true
            prefs[darkModeKey] = isDark
        }
    }

    suspend fun setDefaultModelMode(mode: ModelMode) {
        context.dataStore.edit { prefs ->
            prefs[modelModeKey] = mode.id
        }
    }
}
