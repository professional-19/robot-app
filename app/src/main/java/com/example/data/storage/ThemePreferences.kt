package com.example.data.storage

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "bot_factory_prefs")

class ThemePreferences(private val context: Context) {
  private val keyDarkTheme = booleanPreferencesKey("dark_theme")
  private val keyAutoSave = booleanPreferencesKey("editor_auto_save")

  val isDarkTheme: Flow<Boolean> = context.dataStore.data.map { prefs ->
    prefs[keyDarkTheme] ?: true
  }

  val isAutoSaveEnabled: Flow<Boolean> = context.dataStore.data.map { prefs ->
    prefs[keyAutoSave] ?: true
  }

  suspend fun setDarkTheme(enabled: Boolean) {
    context.dataStore.edit { it[keyDarkTheme] = enabled }
  }

  suspend fun setAutoSaveEnabled(enabled: Boolean) {
    context.dataStore.edit { it[keyAutoSave] = enabled }
  }
}
