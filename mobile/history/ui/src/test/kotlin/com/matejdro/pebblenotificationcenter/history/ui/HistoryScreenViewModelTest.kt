package com.matejdro.pebblenotificationcenter.history.ui

import app.cash.turbine.test
import com.matejdro.pebblenotificationcenter.FakeNotificationServiceController
import com.matejdro.pebblenotificationcenter.history.FakeHistoryRepository
import com.matejdro.pebblenotificationcenter.history.HistoryEntry
import com.matejdro.pebblenotificationcenter.navigation.keys.HistoryScreenKey
import com.matejdro.pebblenotificationcenter.navigation.keys.RuleListScreenKey
import com.matejdro.pebblenotificationcenter.notification.model.LightNotificationChannel
import com.matejdro.pebblenotificationcenter.notification.model.LightNotificationChannelGroup
import com.matejdro.pebblenotificationcenter.rules.FakeRulesRepository
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RuleMetadata
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.setTo
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import si.inova.kotlinova.core.test.TestScopeWithDispatcherProvider
import si.inova.kotlinova.core.test.outcomes.shouldBeSuccessWithData
import si.inova.kotlinova.core.test.outcomes.testCoroutineResourceManager
import si.inova.kotlinova.navigation.test.FakeNavigator
import java.time.Instant

class HistoryScreenViewModelTest {
   private val scope = TestScopeWithDispatcherProvider()
   private val repository = FakeHistoryRepository()
   private val rulesRepository = FakeRulesRepository()
   private val serviceController = FakeNotificationServiceController()
   private val navigator = FakeNavigator(HistoryScreenKey)

   private val viewModel = HistoryScreenViewModel(
      scope.testCoroutineResourceManager(),
      repository,
      {},
      rulesRepository,
      serviceController,
      navigator,
   )

   @Test
   fun `Expose history data`() = scope.runTest {
      viewModel.onServiceRegistered()

      repository.addHistoryEntry(
         HistoryEntry(
            "Title A",
            "Subtitle A",
            Instant.ofEpochMilli(1000),
            listOf("R1", "R2"),
            "mute A",
            "hide A"
         ),
      )

      repository.addHistoryEntry(
         HistoryEntry(
            "Title B",
            "Subtitle B",
            Instant.ofEpochMilli(2000),
            listOf("R3"),
         ),
      )

      viewModel.uiState.test {
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(
            HistoryEntry(
               "Title A",
               "Subtitle A",
               Instant.ofEpochMilli(1000),
               listOf("R1", "R2"),
               "mute A",
               "hide A"
            ),
            HistoryEntry(
               "Title B",
               "Subtitle B",
               Instant.ofEpochMilli(2000),
               listOf("R3"),
            )
         )
      }
   }

   @Test
   fun `Expose the app's current channel and group names, falling back to null for unknown ids`() = scope.runTest {
      serviceController.putNotificationChannels(
         "com.opsgenie",
         listOf(LightNotificationChannel("high_now", "Immediately", groupId = "high"))
      )
      serviceController.putNotificationChannelGroups(
         "com.opsgenie",
         listOf(LightNotificationChannelGroup("high", "High priority"))
      )
      viewModel.onServiceRegistered()

      repository.addHistoryEntry(opsgenieEntry.copy(channelId = "high_now", channelGroupId = "high"))
      repository.addHistoryEntry(opsgenieEntry.copy(channelId = "deleted", channelGroupId = null))

      viewModel.uiState.test {
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(
            opsgenieEntry.copy(channelName = "Immediately", channelGroupName = "High priority"),
            opsgenieEntry.copy(channelId = "deleted", channelGroupId = null),
         )
      }
   }

   @Test
   fun `Silence this group creates the group rule and opens the app's sheet`() = scope.runTest {
      rulesRepository.insert("Default")
      rulesRepository.insert("Opsgenie: Immediately")
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo "com.opsgenie",
         RuleOption.conditionNotificationChannels setTo setOf("high_now"),
      )

      viewModel.createRule(opsgenieEntry.copy(channelGroupName = "High priority"), HistoryRuleTarget.GROUP, MasterSwitch.MUTE)
      runCurrent()

      rulesRepository.getAll().first() shouldBeSuccessWithData listOf(
         RuleMetadata(1, "Default"),
         RuleMetadata(3, "Opsgenie: High priority"),
         RuleMetadata(2, "Opsgenie: Immediately"),
      )
      rulesRepository.getRulePreferences(3).first().apply {
         this[RuleOption.conditionAppPackage] shouldBe "com.opsgenie"
         this[RuleOption.conditionNotificationChannelGroups] shouldBe setOf("high")
         this[RuleOption.masterSwitch] shouldBe MasterSwitch.MUTE
      }
      navigator.backstack.last() shouldBe RuleListScreenKey(openAppPackage = "com.opsgenie")
   }

   @Test
   fun `Hide this channel creates the channel rule named after the channel`() = scope.runTest {
      rulesRepository.insert("Default")

      viewModel.createRule(opsgenieEntry.copy(channelName = "Immediately"), HistoryRuleTarget.CHANNEL, MasterSwitch.HIDE)
      runCurrent()

      rulesRepository.getAll().first() shouldBeSuccessWithData listOf(
         RuleMetadata(1, "Default"),
         RuleMetadata(2, "Opsgenie: Immediately"),
      )
      rulesRepository.getRulePreferences(2).first().apply {
         this[RuleOption.conditionNotificationChannels] shouldBe setOf("high_now")
         this[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
      }
   }

   @Test
   fun `Silence this app updates the existing app rule`() = scope.runTest {
      rulesRepository.insert("Default")
      rulesRepository.insert("Opsgenie")
      rulesRepository.updateRulePreferences(2, RuleOption.conditionAppPackage setTo "com.opsgenie")

      viewModel.createRule(opsgenieEntry, HistoryRuleTarget.APP, MasterSwitch.MUTE)
      runCurrent()

      rulesRepository.getAll().first() shouldBeSuccessWithData listOf(
         RuleMetadata(1, "Default"),
         RuleMetadata(2, "Opsgenie"),
      )
      rulesRepository.getRulePreferences(2).first()[RuleOption.masterSwitch] shouldBe MasterSwitch.MUTE
   }

   private val opsgenieEntry = HistoryEntry(
      "Opsgenie",
      "P1 DB down",
      Instant.ofEpochMilli(1000),
      packageName = "com.opsgenie",
      channelId = "high_now",
      channelGroupId = "high",
   )
}
