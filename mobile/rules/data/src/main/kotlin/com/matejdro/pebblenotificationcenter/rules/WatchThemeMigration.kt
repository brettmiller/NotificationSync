package com.matejdro.pebblenotificationcenter.rules

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import com.matejdro.pebblenotificationcenter.rules.keys.set

/** The old "watch_dark_mode" switch: on becomes the Dark theme, off keeps the default (Match watch). */
object WatchThemeMigration : DataMigration<Preferences> {
   private val legacyKey = booleanPreferencesKey("watch_dark_mode")

   override suspend fun shouldMigrate(currentData: Preferences): Boolean {
      return currentData.contains(legacyKey)
   }

   override suspend fun migrate(currentData: Preferences): Preferences {
      return currentData.toMutablePreferences().apply {
         if (currentData[legacyKey] == true) {
            set(GlobalPreferenceKeys.watchTheme, WATCH_THEME_DARK)
         }
         remove(legacyKey)
      }
   }

   override suspend fun cleanUp() {}
}
