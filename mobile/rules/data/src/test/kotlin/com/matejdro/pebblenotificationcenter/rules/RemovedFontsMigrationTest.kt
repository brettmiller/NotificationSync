package com.matejdro.pebblenotificationcenter.rules

import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class RemovedFontsMigrationTest {
   private val title = stringPreferencesKey("font_title")
   private val subtitle = stringPreferencesKey("font_subtitle")
   private val body = stringPreferencesKey("font_body")
   private val other = stringPreferencesKey("other")

   @Test
   fun `Font keys are removed and other keys kept`() = runTest {
      val before = preferencesOf(title to "a", subtitle to "b", body to "c", other to "keep")

      RemovedFontsMigration.shouldMigrate(before) shouldBe true
      val result = RemovedFontsMigration.migrate(before)

      result shouldBe preferencesOf(other to "keep")
      RemovedFontsMigration.shouldMigrate(result) shouldBe false
   }

   @Test
   fun `Any single font key triggers the migration`() = runTest {
      RemovedFontsMigration.shouldMigrate(preferencesOf(body to "c")) shouldBe true
   }

   @Test
   fun `Nothing to migrate without font keys`() = runTest {
      RemovedFontsMigration.shouldMigrate(preferencesOf(other to "keep")) shouldBe false
      RemovedFontsMigration.shouldMigrate(preferencesOf()) shouldBe false
   }
}
