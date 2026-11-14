package com.matejdro.pebblenotificationcenter.rules.ui.settings

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import com.matejdro.pebblenotificationcenter.bluetooth.WatchMirrorResetter
import com.matejdro.pebblenotificationcenter.common.test.InMemoryDataStore
import com.matejdro.pebblenotificationcenter.rules.FakeRulesRepository
import com.matejdro.pebblenotificationcenter.rules.GlobalPreferenceKeys
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import si.inova.kotlinova.core.test.TestScopeWithDispatcherProvider
import si.inova.kotlinova.core.test.outcomes.testCoroutineResourceManager

class DefaultSettingsViewModelTest {
   private val scope = TestScopeWithDispatcherProvider()
   private val rulesRepository = FakeRulesRepository()
   private val preferenceStore = InMemoryDataStore<Preferences>(emptyPreferences())

   private val viewModel = DefaultSettingsViewModel(
      scope.testCoroutineResourceManager(),
      {},
      rulesRepository,
      preferenceStore,
      object : WatchMirrorResetter {
         override suspend fun resetWatchMirror() = Unit
      },
   )

   @Test
   fun `Every section starts collapsed`() = scope.runTest {
      start()

      viewModel.uiState.value.data!!.expandedSections shouldBe emptySet()
   }

   @Test
   fun `Toggling a section persists it and flips its state`() = scope.runTest {
      start()

      viewModel.toggleSection(SettingsSection.ALERTS)
      runCurrent()

      preferenceStore.data.value[booleanPreferencesKey("settings_section_expanded_alerts")] shouldBe true
      viewModel.uiState.value.data!!.expandedSections shouldBe setOf(SettingsSection.ALERTS)

      viewModel.toggleSection(SettingsSection.ALERTS)
      runCurrent()

      preferenceStore.data.value[booleanPreferencesKey("settings_section_expanded_alerts")] shouldBe false
      viewModel.uiState.value.data!!.expandedSections shouldBe emptySet()
   }

   @Test
   fun `Moved settings write their original keys`() = scope.runTest {
      start()

      viewModel.updateGlobalPreference(GlobalPreferenceKeys.muteWatch, true)
      viewModel.updateGlobalPreference(GlobalPreferenceKeys.mutePhone, true)
      viewModel.updateGlobalPreference(GlobalPreferenceKeys.notifyOnReconnect, false)
      viewModel.updateGlobalPreference(GlobalPreferenceKeys.showMessagingStyleChronologically, true)
      viewModel.updateGlobalPreference(GlobalPreferenceKeys.autoCloseSeconds, 30)
      runCurrent()

      preferenceStore.data.value.apply {
         this[booleanPreferencesKey("mute_watch")] shouldBe true
         this[booleanPreferencesKey("mute_phone")] shouldBe true
         this[booleanPreferencesKey("notify_on_reconnect")] shouldBe false
         this[booleanPreferencesKey("show_messaging_style_chronologically")] shouldBe true
         this[intPreferencesKey("auto_close")] shouldBe 30
      }
   }

   private suspend fun start() {
      rulesRepository.insert("Default")
      viewModel.onServiceRegistered()
      scope.runCurrent()
   }
}
