package com.matejdro.pebblenotificationcenter.rules

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import com.matejdro.pebblenotificationcenter.rules.keys.get
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class WatchTextSizeMigrationTest {
   private val legacyKey = intPreferencesKey("watch_text_size")

   private suspend fun migrated(old: Int) =
      WatchTextSizeMigration.migrate(preferencesOf(legacyKey to old))

   @Test
   fun `Old Small stays Small`() = runTest {
      migrated(0)[GlobalPreferenceKeys.watchTextSize] shouldBe WATCH_TEXT_SIZE_SMALL
   }

   @Test
   fun `Old Default becomes Match watch`() = runTest {
      migrated(1)[GlobalPreferenceKeys.watchTextSize] shouldBe WATCH_TEXT_SIZE_MATCH_WATCH
   }

   @Test
   fun `Old Large stays Large`() = runTest {
      migrated(2)[GlobalPreferenceKeys.watchTextSize] shouldBe WATCH_TEXT_SIZE_LARGE
   }

   @Test
   fun `Old key is removed so the migration runs once`() = runTest {
      val result = migrated(2)

      result.contains(legacyKey) shouldBe false
      WatchTextSizeMigration.shouldMigrate(result) shouldBe false
   }

   @Test
   fun `Removed bold settings are dropped`() = runTest {
      val senderBold = booleanPreferencesKey("watch_sender_bold")
      val messageBold = booleanPreferencesKey("watch_message_bold")
      val old = preferencesOf(senderBold to false, messageBold to true)

      WatchTextSizeMigration.shouldMigrate(old) shouldBe true
      val result = WatchTextSizeMigration.migrate(old)

      result.contains(senderBold) shouldBe false
      result.contains(messageBold) shouldBe false
      result[GlobalPreferenceKeys.watchTextSize] shouldBe WATCH_TEXT_SIZE_MATCH_WATCH
   }

   @Test
   fun `Nothing to migrate without the old key`() = runTest {
      WatchTextSizeMigration.shouldMigrate(preferencesOf()) shouldBe false
      preferencesOf()[GlobalPreferenceKeys.watchTextSize] shouldBe WATCH_TEXT_SIZE_MATCH_WATCH
   }
}
