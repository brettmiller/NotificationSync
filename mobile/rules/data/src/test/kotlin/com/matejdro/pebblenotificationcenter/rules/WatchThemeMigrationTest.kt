package com.matejdro.pebblenotificationcenter.rules

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import com.matejdro.pebblenotificationcenter.rules.keys.get
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class WatchThemeMigrationTest {
   private val legacyKey = booleanPreferencesKey("watch_dark_mode")

   @Test
   fun `Dark mode on becomes Dark`() = runTest {
      val result = WatchThemeMigration.migrate(preferencesOf(legacyKey to true))

      result[GlobalPreferenceKeys.watchTheme] shouldBe WATCH_THEME_DARK
   }

   @Test
   fun `Dark mode off keeps the default`() = runTest {
      val result = WatchThemeMigration.migrate(preferencesOf(legacyKey to false))

      result[GlobalPreferenceKeys.watchTheme] shouldBe WATCH_THEME_MATCH_WATCH
   }

   @Test
   fun `Old key is removed so the migration runs once`() = runTest {
      val result = WatchThemeMigration.migrate(preferencesOf(legacyKey to true))

      result.contains(legacyKey) shouldBe false
      WatchThemeMigration.shouldMigrate(result) shouldBe false
   }

   @Test
   fun `Nothing to migrate without the old key`() = runTest {
      WatchThemeMigration.shouldMigrate(preferencesOf()) shouldBe false
   }
}
