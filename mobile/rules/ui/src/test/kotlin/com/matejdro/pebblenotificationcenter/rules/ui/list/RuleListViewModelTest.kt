package com.matejdro.pebblenotificationcenter.rules.ui.list

import android.content.ContextWrapper
import com.matejdro.pebblenotificationcenter.FakeNotificationServiceController
import com.matejdro.pebblenotificationcenter.history.FakeHistoryRepository
import com.matejdro.pebblenotificationcenter.rules.FakeRulesRepository
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RuleMetadata
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.keys.get
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import si.inova.kotlinova.core.test.TestScopeWithDispatcherProvider
import si.inova.kotlinova.core.test.outcomes.shouldBeSuccessWithData
import si.inova.kotlinova.core.test.outcomes.testCoroutineResourceManager

// Building the list needs the installed apps from PackageManager, which plain JVM tests can't provide,
// so these cover the rule writes only.
class RuleListViewModelTest {
   private val scope = TestScopeWithDispatcherProvider()
   private val rulesRepository = FakeRulesRepository()

   private val viewModel = RuleListViewModel(
      scope.testCoroutineResourceManager(),
      {},
      rulesRepository,
      FakeHistoryRepository(),
      FakeNotificationServiceController(),
      ContextWrapper(null),
   )

   @Test
   fun `Turning an app off writes a muting rule for it`() = scope.runTest {
      rulesRepository.insert("Default")

      viewModel.setAppEnabled(app(ruleId = null), false)
      runCurrent()

      rulesRepository.getSingle(2).first() shouldBeSuccessWithData RuleMetadata(2, "My app")
      rulesRepository.getRulePreferences(2).first().apply {
         this[RuleOption.conditionAppPackage] shouldBe "my.pkg"
         this[RuleOption.conditionNotificationChannels] shouldBe emptySet()
         this[RuleOption.masterSwitch] shouldBe MasterSwitch.MUTE
      }
   }

   @Test
   fun `Turning an app back on updates its existing rule`() = scope.runTest {
      rulesRepository.insert("Default")
      viewModel.setAppEnabled(app(ruleId = null), false)
      runCurrent()

      viewModel.setAppEnabled(app(ruleId = 2), true)
      runCurrent()

      rulesRepository.getAll().first() shouldBeSuccessWithData listOf(
         RuleMetadata(1, "Default"),
         RuleMetadata(2, "My app"),
      )
      rulesRepository.getRulePreferences(2).first()[RuleOption.masterSwitch] shouldBe MasterSwitch.SHOW
   }

   private fun app(ruleId: Int?) = NotificationAppState(
      packageName = "my.pkg",
      name = "My app",
      notificationCount = 0,
      lastNotification = null,
      enabled = ruleId == null,
      masterSwitch = MasterSwitch.SHOW,
      ruleId = ruleId,
   )
}
