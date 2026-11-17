package com.matejdro.pebblenotificationcenter.rules

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import com.matejdro.pebblenotificationcenter.rules.keys.set

// Sent to the watch as-is: 0-3 are PebbleOS's PreferredContentSize, 4 uses the watch's own setting.
const val WATCH_TEXT_SIZE_SMALL = 0
const val WATCH_TEXT_SIZE_MEDIUM = 1
const val WATCH_TEXT_SIZE_LARGE = 2
const val WATCH_TEXT_SIZE_EXTRA_LARGE = 3
const val WATCH_TEXT_SIZE_MATCH_WATCH = 4

/** The old "watch_text_size" (0 small, 1 default, 2 large) moves to the new key; its Default becomes Match watch. */
object WatchTextSizeMigration : DataMigration<Preferences> {
   private val legacyKey = intPreferencesKey("watch_text_size")

   override suspend fun shouldMigrate(currentData: Preferences): Boolean {
      return currentData.contains(legacyKey)
   }

   override suspend fun migrate(currentData: Preferences): Preferences {
      val size = when (currentData[legacyKey]) {
         0 -> WATCH_TEXT_SIZE_SMALL
         2 -> WATCH_TEXT_SIZE_LARGE
         else -> WATCH_TEXT_SIZE_MATCH_WATCH
      }
      return currentData.toMutablePreferences().apply {
         set(GlobalPreferenceKeys.watchTextSize, size)
         remove(legacyKey)
      }
   }

   override suspend fun cleanUp() {}
}
