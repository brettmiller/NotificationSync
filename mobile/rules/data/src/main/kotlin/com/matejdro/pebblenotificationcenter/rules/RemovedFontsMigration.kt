package com.matejdro.pebblenotificationcenter.rules

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey

/** Deletes the values left behind by the removed per-rule font pickers. */
object RemovedFontsMigration : DataMigration<Preferences> {
   private val legacyKeys = listOf("font_title", "font_subtitle", "font_body").map { stringPreferencesKey(it) }

   override suspend fun shouldMigrate(currentData: Preferences): Boolean {
      return legacyKeys.any { currentData.contains(it) }
   }

   override suspend fun migrate(currentData: Preferences): Preferences {
      return currentData.toMutablePreferences().apply {
         legacyKeys.forEach { remove(it) }
      }
   }

   override suspend fun cleanUp() {}
}
