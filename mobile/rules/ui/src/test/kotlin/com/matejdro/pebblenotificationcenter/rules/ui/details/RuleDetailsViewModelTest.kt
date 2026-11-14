package com.matejdro.pebblenotificationcenter.rules.ui.details

import androidx.datastore.preferences.core.emptyPreferences
import app.cash.turbine.test
import com.matejdro.pebblenotificationcenter.FakeNotificationServiceController
import com.matejdro.pebblenotificationcenter.navigation.keys.RuleDetailsScreenKey
import com.matejdro.pebblenotificationcenter.notification.api.AppNameProvider
import com.matejdro.pebblenotificationcenter.notification.model.LightNotificationChannel
import com.matejdro.pebblenotificationcenter.notification.model.LightNotificationChannelGroup
import com.matejdro.pebblenotificationcenter.rules.FakeRulesRepository
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RuleMetadata
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.setTo
import com.matejdro.pebblenotificationcenter.rules.ui.errors.RuleMissingException
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import si.inova.kotlinova.core.outcome.Outcome
import si.inova.kotlinova.core.test.TestScopeWithDispatcherProvider
import si.inova.kotlinova.core.test.outcomes.shouldBeErrorWith
import si.inova.kotlinova.core.test.outcomes.shouldBeSuccessWithData
import si.inova.kotlinova.core.test.outcomes.testCoroutineResourceManager
import si.inova.kotlinova.navigation.instructions.navigateTo
import si.inova.kotlinova.navigation.test.FakeNavigator

class RuleDetailsViewModelTest {
   private val scope = TestScopeWithDispatcherProvider()
   private val rulesRepository = FakeRulesRepository()
   private val appNameProvider: AppNameProvider = AppNameProvider {
      "Name of $it"
   }
   private val notificationServiceController = FakeNotificationServiceController()

   private val defaultScreenKey = RuleDetailsScreenKey(2)
   private val navigator = FakeNavigator(defaultScreenKey)

   private val viewModel = RuleDetailsViewModel(
      scope.testCoroutineResourceManager(),
      {},
      rulesRepository,
      appNameProvider,
      notificationServiceController,
      navigator,
   )

   @BeforeEach
   fun setUp() {
      viewModel.key = defaultScreenKey
   }

   @Test
   fun `Provide rule on startup`() = scope.runTest {
      insertDefaultRules()

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.uiState.value shouldBeSuccessWithData RuleDetailsScreenState(RuleMetadata(2, "Rule B"), emptyPreferences())
   }

   @Test
   fun `Show error on missing rule`() = scope.runTest {
      rulesRepository.insert("Default Rule")

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.uiState.value.shouldBeErrorWith(exceptionType = RuleMissingException::class)
   }

   @Test
   fun `Delete rule`() = scope.runTest {
      insertDefaultRules()

      viewModel.onServiceRegistered()
      viewModel.deleteRule(largeScreen = false)
      runCurrent()

      rulesRepository.getAll().first().data.shouldContainExactly(listOf(RuleMetadata(1, "Default Rule")))
   }

   @Test
   fun `Rename rule`() = scope.runTest {
      insertDefaultRules()

      viewModel.onServiceRegistered()
      viewModel.renameRule("Rule C")
      runCurrent()

      rulesRepository.getSingle(2).first().data shouldBe RuleMetadata(2, "Rule C")
   }

   @Test
   fun `Provide preferences`() = scope.runTest {
      insertDefaultRules()
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo "pkg",
      )

      viewModel.onServiceRegistered()

      viewModel.uiState.test {
         runCurrent()
         expectMostRecentItem().data.shouldNotBeNull().preferences[RuleOption.conditionAppPackage] shouldBe "pkg"

         rulesRepository.updateRulePreferences(
            2,
            RuleOption.conditionAppPackage setTo "pkg2",
         )
         runCurrent()
         expectMostRecentItem().data.shouldNotBeNull().preferences[RuleOption.conditionAppPackage] shouldBe "pkg2"
      }
   }

   @Test
   fun `Update preferences`() = scope.runTest {
      insertDefaultRules()
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo "pkg",
      )

      viewModel.onServiceRegistered()

      viewModel.uiState.test {
         runCurrent()
         expectMostRecentItem().data.shouldNotBeNull().preferences[RuleOption.conditionAppPackage] shouldBe "pkg"

         viewModel.updatePreference(RuleOption.conditionAppPackage, "pkg2")
         runCurrent()
         expectMostRecentItem().data.shouldNotBeNull().preferences[RuleOption.conditionAppPackage] shouldBe "pkg2"
      }
   }

   @Test
   fun `Provide target app`() = scope.runTest {
      insertDefaultRules()
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo "pkg",
         RuleOption.conditionNotificationChannels setTo setOf("C1", "C2"),
      )

      notificationServiceController.putNotificationChannels(
         "pkg",
         listOf(
            LightNotificationChannel("C1", "Channel 1"),
            LightNotificationChannel("C2", "Channel 2"),
            LightNotificationChannel("C3", "Channel 3"),
         )
      )

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.uiState.value.shouldBeInstanceOf<Outcome.Success<RuleDetailsScreenState>>().data.apply {
         targetAppName shouldBe "Name of pkg"
         targetChannelNames shouldBe listOf("Channel 1", "Channel 2")
      }
   }

   @Test
   fun `Update target app of a rule tied to no app`() = scope.runTest {
      insertDefaultRules()
      notificationServiceController.putNotificationChannels(
         "pkg2",
         listOf(
            LightNotificationChannel("C1", "Channelu 1"),
            LightNotificationChannel("C2", "Channelu 2"),
            LightNotificationChannel("C3", "Channelu 3"),
         )
      )

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.changeTargetApp("pkg2", listOf("C3"))
      runCurrent()

      viewModel.uiState.value.shouldBeInstanceOf<Outcome.Success<RuleDetailsScreenState>>().data.apply {
         targetAppName shouldBe "Name of pkg2"
         targetChannelNames shouldBe listOf("Channelu 3")
      }
   }

   @Test
   fun `Provide target channel groups by name`() = scope.runTest {
      insertDefaultRules()
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo "pkg",
         RuleOption.conditionNotificationChannelGroups setTo setOf("high", "gone"),
      )
      notificationServiceController.putNotificationChannelGroups(
         "pkg",
         listOf(LightNotificationChannelGroup("high", "High priority"))
      )

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.uiState.value.shouldBeInstanceOf<Outcome.Success<RuleDetailsScreenState>>().data
         .targetChannelGroupNames shouldBe listOf("High priority", "gone")
   }

   @Test
   fun `A rule tied to an app locks the app and is not a filter`() = scope.runTest {
      insertDefaultRules()
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo "pkg",
         RuleOption.conditionNotificationChannelGroups setTo setOf("high"),
      )

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.uiState.value.shouldBeInstanceOf<Outcome.Success<RuleDetailsScreenState>>().data.apply {
         appLocked shouldBe true
         filter shouldBe false
      }
   }

   @Test
   fun `Changing the app of a rule tied to an app is refused`() = scope.runTest {
      insertDefaultRules()
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo "pkg",
         RuleOption.conditionNotificationChannelGroups setTo setOf("high"),
      )

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.changeTargetApp("pkg2", emptyList())
      viewModel.changeTargetApp("", emptyList())
      runCurrent()

      rulesRepository.getRulePreferences(2).first().apply {
         this[RuleOption.conditionAppPackage] shouldBe "pkg"
         this[RuleOption.conditionNotificationChannelGroups] shouldBe setOf("high")
      }
   }

   @Test
   fun `A rule tied to no app is not locked`() = scope.runTest {
      insertDefaultRules()

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.uiState.value.shouldBeInstanceOf<Outcome.Success<RuleDetailsScreenState>>().data.appLocked shouldBe false
   }

   @Test
   fun `The app-wide rule is not a filter`() = scope.runTest {
      insertDefaultRules()
      rulesRepository.updateRulePreferences(2, RuleOption.conditionAppPackage setTo "pkg")

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.uiState.value.shouldBeInstanceOf<Outcome.Success<RuleDetailsScreenState>>().data.apply {
         appLocked shouldBe true
         filter shouldBe false
      }
   }

   @Test
   fun `An app's later rule without channels or groups is a filter, even before it has a regex`() = scope.runTest {
      insertDefaultRules()
      rulesRepository.updateRulePreferences(2, RuleOption.conditionAppPackage setTo "pkg")
      rulesRepository.insert("Rule C")
      rulesRepository.updateRulePreferences(3, RuleOption.conditionAppPackage setTo "pkg")
      viewModel.key = RuleDetailsScreenKey(3)

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.uiState.value.shouldBeInstanceOf<Outcome.Success<RuleDetailsScreenState>>().data.apply {
         appLocked shouldBe true
         filter shouldBe true
      }
   }

   @Test
   fun `Updating the master switch persists it`() = scope.runTest {
      insertDefaultRules()
      rulesRepository.updateRulePreferences(2, RuleOption.conditionAppPackage setTo "pkg")

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.updatePreference(RuleOption.masterSwitch, MasterSwitch.HIDE)
      runCurrent()

      rulesRepository.getRulePreferences(2).first()[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
   }

   @Test
   fun `Provide default rule preference when override is not set`() = scope.runTest {
      insertDefaultRules()
      rulesRepository.updateRulePreferences(
         1,
         RuleOption.masterSwitch setTo MasterSwitch.HIDE,
      )

      viewModel.onServiceRegistered()

      viewModel.uiState.test {
         runCurrent()
         expectMostRecentItem().data.shouldNotBeNull().preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE

         rulesRepository.updateRulePreferences(
            1,
            RuleOption.masterSwitch setTo MasterSwitch.MUTE,
         )
         runCurrent()
         expectMostRecentItem().data.shouldNotBeNull().preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.MUTE

         rulesRepository.updateRulePreferences(
            2,
            RuleOption.masterSwitch setTo MasterSwitch.SHOW,
         )
         runCurrent()
         expectMostRecentItem().data.shouldNotBeNull().preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.SHOW

         rulesRepository.updateRulePreferences(
            1,
            RuleOption.masterSwitch setTo MasterSwitch.HIDE,
         )
         runCurrent()
         expectNoEvents()
      }
   }

   @Test
   fun `Add whitelist regular expression`() = scope.runTest {
      insertDefaultRules()

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.addRegex(whitelist = true, regex = "Test.*")
      runCurrent()

      viewModel.uiState.value.shouldBeInstanceOf<Outcome.Success<RuleDetailsScreenState>>().data.whitelistRegexes
         .shouldContainExactly("Test.*")
   }

   @Test
   fun `Add blacklist regular expression`() = scope.runTest {
      insertDefaultRules()

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.addRegex(whitelist = false, regex = "ABC+")
      runCurrent()

      viewModel.uiState.value.shouldBeInstanceOf<Outcome.Success<RuleDetailsScreenState>>().data.blacklistRegexes
         .shouldContainExactly("ABC+")
   }

   @Test
   fun `Edit whitelist regular expression`() = scope.runTest {
      insertDefaultRules()

      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionWhitelistRegexes setTo setOf("R1", "R2", "R3")
      )

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.editRegex(whitelist = true, index = 1, "R2.5")
      runCurrent()

      viewModel.uiState.value.shouldBeInstanceOf<Outcome.Success<RuleDetailsScreenState>>().data.whitelistRegexes
         .shouldContainExactly("R1", "R2.5", "R3")
   }

   @Test
   fun `Edit blacklist regular expression`() = scope.runTest {
      insertDefaultRules()

      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionBlacklistRegexes setTo setOf("R1", "R2", "R3")
      )

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.editRegex(whitelist = false, index = 1, "R2.5")
      runCurrent()

      viewModel.uiState.value.shouldBeInstanceOf<Outcome.Success<RuleDetailsScreenState>>().data.blacklistRegexes
         .shouldContainExactly("R1", "R2.5", "R3")
   }

   @Test
   fun `Delete whitelist regular expression`() = scope.runTest {
      insertDefaultRules()

      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionWhitelistRegexes setTo setOf("R1", "R2", "R3")
      )

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.editRegex(whitelist = true, index = 0, null)
      runCurrent()

      viewModel.uiState.value.shouldBeInstanceOf<Outcome.Success<RuleDetailsScreenState>>().data.whitelistRegexes
         .shouldContainExactly("R2", "R3")
   }

   @Test
   fun `Delete blacklist regular expression`() = scope.runTest {
      insertDefaultRules()

      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionBlacklistRegexes setTo setOf("R1", "R2", "R3")
      )

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.editRegex(whitelist = false, index = 0, null)
      runCurrent()

      viewModel.uiState.value.shouldBeInstanceOf<Outcome.Success<RuleDetailsScreenState>>().data.blacklistRegexes
         .shouldContainExactly("R2", "R3")
   }

   @Test
   fun `Navigate back after deleting`() = scope.runTest {
      navigator.navigateTo(RuleDetailsScreenKey(3))
      insertDefaultRules()

      viewModel.onServiceRegistered()
      viewModel.deleteRule(largeScreen = false)
      runCurrent()

      navigator.backstack.shouldContainExactly(defaultScreenKey)
   }

   @Test
   fun `Do not navigate back after deleting on large screens`() = scope.runTest {
      navigator.navigateTo(RuleDetailsScreenKey(3))
      insertDefaultRules()

      viewModel.onServiceRegistered()
      viewModel.deleteRule(largeScreen = true)
      runCurrent()

      navigator.backstack.shouldContainExactly(defaultScreenKey, RuleDetailsScreenKey(3))
   }

   private suspend fun insertDefaultRules() {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")
   }
}
