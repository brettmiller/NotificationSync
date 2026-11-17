package com.matejdro.pebblenotificationcenter.rules

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import com.matejdro.pebblenotificationcenter.rules.keys.set

/**
 * The old "watch_text_size" (0 small, 1 default, 2 large) moves to the new key; its Default becomes Match watch.
 * The removed sender/message bold settings are dropped.
 */
object WatchTextSizeMigration : DataMigration<Preferences> {
   private val legacyKey = intPreferencesKey("watch_text_size")
   private val removedKeys = listOf(booleanPreferencesKey("watch_sender_bold"), booleanPreferencesKey("watch_message_bold"))

   override suspend fun shouldMigrate(currentData: Preferences): Boolean {
      return currentData.contains(legacyKey) || removedKeys.any { currentData.contains(it) }
   }

   override suspend fun migrate(currentData: Preferences): Preferences {
      return currentData.toMutablePreferences().apply {
         currentData[legacyKey]?.let { legacySize ->
            val size = when (legacySize) {
               0 -> WATCH_TEXT_SIZE_SMALL
               2 -> WATCH_TEXT_SIZE_LARGE
               else -> WATCH_TEXT_SIZE_MATCH_WATCH
            }
            set(GlobalPreferenceKeys.watchTextSize, size)
            remove(legacyKey)
         }
         removedKeys.forEach { remove(it) }
      }
   }

   override suspend fun cleanUp() {}
}
