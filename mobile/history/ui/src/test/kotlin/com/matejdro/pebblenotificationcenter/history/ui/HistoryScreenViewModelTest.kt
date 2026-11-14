package com.matejdro.pebblenotificationcenter.history.ui

import app.cash.turbine.test
import com.matejdro.pebblenotificationcenter.FakeNotificationServiceController
import com.matejdro.pebblenotificationcenter.history.FakeHistoryRepository
import com.matejdro.pebblenotificationcenter.history.HistoryEntry
import com.matejdro.pebblenotificationcenter.navigation.keys.HistoryScreenKey
import com.matejdro.pebblenotificationcenter.notification.model.LightNotificationChannel
import com.matejdro.pebblenotificationcenter.notification.model.LightNotificationChannelGroup
import com.matejdro.pebblenotificationcenter.rules.FakeRulesRepository
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RuleMetadata
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.setTo
import io.kotest.matchers.collections.shouldNotContain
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
   fun `Mute this group creates the group rule and stays in History`() = scope.runTest {
      rulesRepository.insert("Default")
      rulesRepository.insert("Opsgenie: Immediately")
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo "com.opsgenie",
         RuleOption.conditionNotificationChannels setTo setOf("high_now"),
      )

      viewModel.applyRule(opsgenieEntry.copy(channelGroupName = "High priority"), HistoryRuleTarget.GROUP, MasterSwitch.MUTE)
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
      navigator.backstack shouldBe listOf(HistoryScreenKey)
   }

   @Test
   fun `Hide this channel creates the channel rule named after the channel`() = scope.runTest {
      rulesRepository.insert("Default")

      viewModel.applyRule(opsgenieEntry.copy(channelName = "Immediately"), HistoryRuleTarget.CHANNEL, MasterSwitch.HIDE)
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
   fun `Mute this app updates the existing app rule`() = scope.runTest {
      rulesRepository.insert("Default")
      rulesRepository.insert("Opsgenie")
      rulesRepository.updateRulePreferences(2, RuleOption.conditionAppPackage setTo "com.opsgenie")

      viewModel.applyRule(opsgenieEntry, HistoryRuleTarget.APP, MasterSwitch.MUTE)
      runCurrent()

      rulesRepository.getAll().first() shouldBeSuccessWithData listOf(
         RuleMetadata(1, "Default"),
         RuleMetadata(2, "Opsgenie"),
      )
      rulesRepository.getRulePreferences(2).first()[RuleOption.masterSwitch] shouldBe MasterSwitch.MUTE
   }

   @Test
   fun `Expose the master switch each of the entry's own rules sets`() = scope.runTest {
      rulesRepository.insert("Default")
      rulesRepository.updateRulePreferences(1, RuleOption.masterSwitch setTo MasterSwitch.HIDE)
      viewModel.applyRule(opsgenieEntry, HistoryRuleTarget.APP, MasterSwitch.MUTE)
      viewModel.applyRule(opsgenieEntry, HistoryRuleTarget.CHANNEL, MasterSwitch.HIDE)
      // Sets only a vibration, so the group has no master switch of its own.
      val groupRule = rulesRepository.insert("Opsgenie: High")
      rulesRepository.updateRulePreferences(
         groupRule,
         RuleOption.conditionAppPackage setTo "com.opsgenie",
         RuleOption.conditionNotificationChannelGroups setTo setOf("high"),
         RuleOption.vibrationPattern setTo "100",
      )
      runCurrent()

      viewModel.loadActiveRules(opsgenieEntry)
      runCurrent()

      viewModel.activeRules.value shouldBeSuccessWithData mapOf(
         HistoryRuleTarget.APP to MasterSwitch.MUTE,
         HistoryRuleTarget.CHANNEL to MasterSwitch.HIDE,
      )

      viewModel.loadActiveRules(opsgenieEntry.copy(packageName = "com.other"))
      runCurrent()

      viewModel.activeRules.value shouldBeSuccessWithData emptyMap()
   }

   @Test
   fun `Hiding a muted channel switches its rule to hide`() = scope.runTest {
      rulesRepository.insert("Default")
      viewModel.applyRule(opsgenieEntry, HistoryRuleTarget.CHANNEL, MasterSwitch.MUTE)
      runCurrent()

      viewModel.applyRule(opsgenieEntry, HistoryRuleTarget.CHANNEL, MasterSwitch.HIDE)
      runCurrent()

      rulesRepository.getAll().first().data?.size shouldBe 2
      rulesRepository.getRulePreferences(2).first()[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
   }

   @Test
   fun `Unmuting removes a rule that only held the master switch`() = scope.runTest {
      rulesRepository.insert("Default")
      viewModel.applyRule(opsgenieEntry, HistoryRuleTarget.CHANNEL, MasterSwitch.MUTE)
      runCurrent()

      viewModel.applyRule(opsgenieEntry, HistoryRuleTarget.CHANNEL, null)
      runCurrent()

      rulesRepository.getAll().first() shouldBeSuccessWithData listOf(RuleMetadata(1, "Default"))
      navigator.backstack shouldBe listOf(HistoryScreenKey)
   }

   @Test
   fun `Unhiding keeps the rule's other settings and only drops its master switch`() = scope.runTest {
      rulesRepository.insert("Default")
      viewModel.applyRule(opsgenieEntry, HistoryRuleTarget.APP, MasterSwitch.HIDE)
      runCurrent()
      rulesRepository.updateRulePreferences(2, RuleOption.vibrationPattern setTo "100")

      viewModel.applyRule(opsgenieEntry, HistoryRuleTarget.APP, null)
      runCurrent()

      rulesRepository.getAll().first() shouldBeSuccessWithData listOf(RuleMetadata(1, "Default"), RuleMetadata(2, "Opsgenie"))
      rulesRepository.getRulePreferences(2).first().apply {
         asMap().keys.map { it.name } shouldNotContain RuleOption.masterSwitch.key.name
         this[RuleOption.conditionAppPackage] shouldBe "com.opsgenie"
         this[RuleOption.vibrationPattern] shouldBe "100"
      }
      viewModel.loadActiveRules(opsgenieEntry)
      runCurrent()
      viewModel.activeRules.value shouldBeSuccessWithData emptyMap()
   }

   @Test
   fun `Unmuting an app with filters keeps its app-wide rule ahead of them`() = scope.runTest {
      rulesRepository.insert("Default")
      viewModel.applyRule(opsgenieEntry, HistoryRuleTarget.APP, MasterSwitch.MUTE)
      runCurrent()
      val filter = rulesRepository.insert("Opsgenie: test alerts")
      rulesRepository.updateRulePreferences(
         filter,
         RuleOption.conditionAppPackage setTo "com.opsgenie",
         RuleOption.conditionWhitelistRegexes setTo setOf("test"),
      )

      viewModel.applyRule(opsgenieEntry, HistoryRuleTarget.APP, null)
      runCurrent()

      rulesRepository.getAll().first() shouldBeSuccessWithData listOf(
         RuleMetadata(1, "Default"),
         RuleMetadata(2, "Opsgenie"),
         RuleMetadata(3, "Opsgenie: test alerts"),
      )
      rulesRepository.getRulePreferences(2).first().asMap().keys.map { it.name } shouldNotContain
         RuleOption.masterSwitch.key.name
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
