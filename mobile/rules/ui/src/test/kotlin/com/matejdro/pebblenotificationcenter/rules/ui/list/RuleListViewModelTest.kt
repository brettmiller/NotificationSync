package com.matejdro.pebblenotificationcenter.rules.ui.list

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.matejdro.pebblenotificationcenter.FakeNotificationServiceController
import com.matejdro.pebblenotificationcenter.common.test.InMemoryDataStore
import com.matejdro.pebblenotificationcenter.history.FakeHistoryRepository
import com.matejdro.pebblenotificationcenter.history.HistoryEntry
import com.matejdro.pebblenotificationcenter.navigation.keys.RuleDetailsScreenKey
import com.matejdro.pebblenotificationcenter.navigation.keys.RuleListScreenKey
import com.matejdro.pebblenotificationcenter.notification.model.LightNotificationChannel
import com.matejdro.pebblenotificationcenter.notification.model.LightNotificationChannelGroup
import com.matejdro.pebblenotificationcenter.rules.FakeRulesRepository
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RuleMetadata
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.RulesRepository
import com.matejdro.pebblenotificationcenter.rules.keys.PreferencePair
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.setTo
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import si.inova.kotlinova.core.test.TestScopeWithDispatcherProvider
import si.inova.kotlinova.core.test.outcomes.shouldBeSuccessWithData
import si.inova.kotlinova.core.test.outcomes.testCoroutineResourceManager
import si.inova.kotlinova.navigation.test.FakeNavigator
import java.time.Instant

class RuleListViewModelTest {
   private val scope = TestScopeWithDispatcherProvider()
   private val rulesRepository = FakeRulesRepository()
   private val historyRepository = FakeHistoryRepository()
   private val serviceController = FakeNotificationServiceController()
   private val preferenceStore = InMemoryDataStore<Preferences>(emptyPreferences())
   private val installedAppNames = mutableMapOf<String, String>()
   private val navigator = FakeNavigator(RuleListScreenKey())

   private val viewModel = createViewModel()

   private fun createViewModel(key: RuleListScreenKey = RuleListScreenKey()) = RuleListViewModel(
      scope.testCoroutineResourceManager(),
      {},
      rulesRepository,
      historyRepository,
      serviceController,
      { pkg -> installedAppNames[pkg] ?: pkg },
      preferenceStore,
      navigator,
   ).also { it.key = key }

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

   @Test
   fun `Rows come from seen apps plus apps with a rule, matched by package`() = scope.runTest {
      rulesRepository.insert("Default")
      installedAppNames["com.a"] = "Twin"
      installedAppNames["com.b"] = "Twin"
      historyRepository.addHistoryEntry(entry("com.a", time = 10))
      historyRepository.addHistoryEntry(entry("com.b", time = 20))
      historyRepository.addHistoryEntry(entry("com.gone", time = 30, appName = "Uninstalled app"))
      historyRepository.addHistoryEntry(HistoryEntry("Fake test app", "Test", Instant.ofEpochMilli(40)))
      rulesRepository.insert("Rule only")
      rulesRepository.updateRulePreferences(2, RuleOption.conditionAppPackage setTo "com.rule")

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.uiState.value.data.shouldNotBeNull().apps.map { it.packageName to it.name }.shouldContainExactly(
         "com.gone" to "Uninstalled app",
         "com.b" to "Twin",
         "com.a" to "Twin",
         "com.rule" to "com.rule",
      )
   }

   @Test
   fun `Recent puts the app with the newest notification first, regardless of count`() = scope.runTest {
      rulesRepository.insert("Default")
      repeat(5) { historyRepository.addHistoryEntry(entry("com.busy", time = it.toLong())) }
      historyRepository.addHistoryEntry(entry("com.quiet", time = 100))

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.uiState.value.data.shouldNotBeNull().apps.map { it.packageName }
         .shouldContainExactly("com.quiet", "com.busy")
   }

   @Test
   fun `Chosen sort and filter are stored and restored`() = scope.runTest {
      rulesRepository.insert("Default")
      viewModel.onServiceRegistered()
      viewModel.setSort(NotificationSort.NameDescending)
      viewModel.setFilter(NotificationFilter.Hidden)
      runCurrent()

      val restored = createViewModel()
      restored.onServiceRegistered()
      runCurrent()

      restored.uiState.value.data.shouldNotBeNull().apply {
         sort shouldBe NotificationSort.NameDescending
         filter shouldBe NotificationFilter.Hidden
      }
   }

   @Test
   fun `Sheet lists channels under their groups in Android's order, Other last`() = scope.runTest {
      rulesRepository.insert("Default")
      putOpsgenieChannels()

      val details = openSheet()

      details.groups.map { it.title to it.channels.map { channel -> channel.id } }.shouldContainExactly(
         "Low priority" to listOf("low_now", "low_later"),
         "High priority" to listOf("high_now", "high_later"),
         null to listOf("misc"),
      )
      details.groups.first().channels.first().description shouldBe "Low alerts right away"
   }

   @Test
   fun `Setting a group writes a group rule between the app-wide and channel rules`() = scope.runTest {
      rulesRepository.insert("Default")
      rulesRepository.insert("Other app")
      putOpsgenieChannels()
      openSheet()

      viewModel.setChannelMasterSwitch(channel("high_now"), MasterSwitch.SHOW)
      runCurrent()
      viewModel.setAppMasterSwitch(MasterSwitch.MUTE)
      runCurrent()
      viewModel.setGroupMasterSwitch(group("high", "High priority"), MasterSwitch.HIDE)
      runCurrent()

      rulesRepository.getAll().first() shouldBeSuccessWithData listOf(
         RuleMetadata(1, "Default"),
         RuleMetadata(4, "Opsgenie"),
         RuleMetadata(2, "Other app"),
         RuleMetadata(5, "Opsgenie: High priority"),
         RuleMetadata(3, "Opsgenie: Immediately"),
      )
      rulesRepository.getRulePreferences(5).first().apply {
         this[RuleOption.conditionAppPackage] shouldBe "com.opsgenie"
         this[RuleOption.conditionNotificationChannelGroups] shouldBe setOf("high")
         this[RuleOption.conditionNotificationChannels] shouldBe emptySet()
         this[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
      }
   }

   @Test
   fun `A channel that differs from its group's setting marks the group mixed`() = scope.runTest {
      rulesRepository.insert("Default")
      putOpsgenieChannels()
      openSheet()

      viewModel.setGroupMasterSwitch(group("high", "High priority"), MasterSwitch.MUTE)
      runCurrent()
      viewModel.setChannelMasterSwitch(channel("high_now"), MasterSwitch.SHOW)
      runCurrent()

      val high = viewModel.appDetailsState.value?.data.shouldNotBeNull().groups.first { it.id == "high" }
      high.masterSwitch shouldBe MasterSwitch.MUTE
      high.mixed shouldBe true
      high.channels.map { it.id to it.masterSwitch }.shouldContainExactly(
         "high_now" to MasterSwitch.SHOW,
         "high_later" to MasterSwitch.MUTE,
      )
   }

   @Test
   fun `A channel a rule still points at but the app removed is listed by id under Other`() = scope.runTest {
      rulesRepository.insert("Default")
      rulesRepository.insert("Old channel")
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo "com.opsgenie",
         RuleOption.conditionNotificationChannels setTo setOf("deleted_channel"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE,
      )
      putOpsgenieChannels()

      val other = openSheet().groups.last()

      other.id shouldBe null
      other.channels.last().apply {
         id shouldBe "deleted_channel"
         title shouldBe "deleted_channel"
         removed shouldBe true
         masterSwitch shouldBe MasterSwitch.HIDE
      }
   }

   @Test
   fun `Channel rows show the newest notification seen on them`() = scope.runTest {
      rulesRepository.insert("Default")
      putOpsgenieChannels()
      historyRepository.addHistoryEntry(entry("com.opsgenie", time = 10, title = "P3 old", channel = "high_now"))
      historyRepository.addHistoryEntry(entry("com.opsgenie", time = 20, title = "P1 DB down", channel = "high_now"))

      val channels = openSheet().groups.flatMap { it.channels }

      channels.first { it.id == "high_now" }.apply {
         lastNotificationTitle shouldBe "P1 DB down"
         lastNotificationTime shouldBe Instant.ofEpochMilli(20)
      }
      channels.first { it.id == "low_now" }.lastNotificationTime shouldBe null
   }

   @Test
   fun `Opening with an app package in the key shows that app's sheet`() = scope.runTest {
      rulesRepository.insert("Default")
      putOpsgenieChannels()
      installedAppNames["com.opsgenie"] = "Opsgenie"

      val opened = createViewModel(RuleListScreenKey(openAppPackage = "com.opsgenie"))
      opened.onServiceRegistered()
      runCurrent()

      opened.appDetailsState.value?.data.shouldNotBeNull().appName shouldBe "Opsgenie"
   }

   @Test
   fun `Advanced on an app without a rule creates its app-wide rule and opens it`() = scope.runTest {
      rulesRepository.insert("Default")
      rulesRepository.updateRulePreferences(1, RuleOption.masterSwitch setTo MasterSwitch.MUTE)
      rulesRepository.insert("Other app")
      openSheet()

      viewModel.openAdvanced()
      runCurrent()

      rulesRepository.getAll().first() shouldBeSuccessWithData listOf(
         RuleMetadata(1, "Default"),
         RuleMetadata(3, "Opsgenie"),
         RuleMetadata(2, "Other app"),
      )
      rulesRepository.getRulePreferences(3).first().apply {
         this[RuleOption.conditionAppPackage] shouldBe "com.opsgenie"
         this[RuleOption.masterSwitch] shouldBe MasterSwitch.MUTE
      }
      navigator.backstack.last() shouldBe RuleDetailsScreenKey(3)
   }

   @Test
   fun `Advanced on an app with a rule opens it without creating another`() = scope.runTest {
      rulesRepository.insert("Default")
      openSheet()
      viewModel.setAppMasterSwitch(MasterSwitch.HIDE)
      runCurrent()

      viewModel.openAdvanced()
      runCurrent()

      rulesRepository.getAll().first().data.shouldNotBeNull().size shouldBe 2
      rulesRepository.getRulePreferences(2).first()[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
      navigator.backstack.last() shouldBe RuleDetailsScreenKey(2)
   }

   @Test
   fun `Add filter creates a filter rule with its pattern after the app's channel rules and opens it`() = scope.runTest {
      rulesRepository.insert("Default")
      putOpsgenieChannels()
      openSheet()
      viewModel.setChannelMasterSwitch(channel("high_now"), MasterSwitch.SHOW)
      runCurrent()

      viewModel.addFilter(name = "", pattern = "urgent", whitelist = true)
      runCurrent()
      viewModel.setChannelMasterSwitch(channel("low_now"), MasterSwitch.HIDE)
      runCurrent()
      viewModel.setGroupMasterSwitch(group("high", "High priority"), MasterSwitch.MUTE)
      runCurrent()

      rulesRepository.getAll().first() shouldBeSuccessWithData listOf(
         RuleMetadata(1, "Default"),
         RuleMetadata(3, "Opsgenie"),
         RuleMetadata(6, "Opsgenie: High priority"),
         RuleMetadata(2, "Opsgenie: Immediately"),
         RuleMetadata(5, "Opsgenie: Immediately"),
         RuleMetadata(4, "Opsgenie: filter 1"),
      )
      rulesRepository.getRulePreferences(4).first().apply {
         this[RuleOption.conditionAppPackage] shouldBe "com.opsgenie"
         this[RuleOption.conditionNotificationChannels] shouldBe emptySet()
         this[RuleOption.conditionNotificationChannelGroups] shouldBe emptySet()
         this[RuleOption.conditionWhitelistRegexes] shouldBe setOf("urgent")
         this[RuleOption.conditionBlacklistRegexes] shouldBe emptySet()
      }
      navigator.backstack.last() shouldBe RuleDetailsScreenKey(4)
   }

   @Test
   fun `Add filter without a pattern creates nothing`() = scope.runTest {
      rulesRepository.insert("Default")
      openSheet()

      viewModel.addFilter(name = "Promo", pattern = "  ", whitelist = false)
      runCurrent()

      rulesRepository.getAll().first() shouldBeSuccessWithData listOf(RuleMetadata(1, "Default"))
      navigator.backstack.last() shouldBe RuleListScreenKey()
   }

   @Test
   fun `A named filter is listed as the app and its name`() = scope.runTest {
      rulesRepository.insert("Default")
      openSheet()

      viewModel.addFilter(name = " Promo ", pattern = "promo", whitelist = false)
      runCurrent()

      rulesRepository.getAll().first() shouldBeSuccessWithData listOf(
         RuleMetadata(1, "Default"),
         RuleMetadata(2, "Opsgenie"),
         RuleMetadata(3, "Opsgenie: Promo"),
      )
      rulesRepository.getRulePreferences(3).first()[RuleOption.conditionBlacklistRegexes] shouldBe setOf("promo")
      viewModel.appDetailsState.value?.data.shouldNotBeNull().filters.shouldContainExactly(
         AppFilterState(3, "Opsgenie: Promo")
      )
   }

   @Test
   fun `Filter names stay unique within the app`() = scope.runTest {
      rulesRepository.insert("Default")
      openSheet()

      viewModel.addFilter(name = "", pattern = "a", whitelist = true)
      runCurrent()
      viewModel.addFilter(name = "", pattern = "b", whitelist = true)
      runCurrent()
      viewModel.addFilter(name = "Promo", pattern = "c", whitelist = true)
      runCurrent()
      viewModel.addFilter(name = "Promo", pattern = "d", whitelist = true)
      runCurrent()
      viewModel.deleteRule(3)
      runCurrent()
      viewModel.addFilter(name = "", pattern = "e", whitelist = true)
      runCurrent()

      viewModel.appDetailsState.value?.data.shouldNotBeNull().filters.map { it.name }.shouldContainExactly(
         "Opsgenie: filter 2",
         "Opsgenie: Promo",
         "Opsgenie: Promo 2",
         "Opsgenie: filter 1",
      )
   }

   @Test
   fun `An old filter still waiting for its first regex does not replace the app-wide rule`() = scope.runTest {
      rulesRepository.insert("Default")
      insertRule("Opsgenie", RuleOption.conditionAppPackage setTo "com.opsgenie")
      insertRule("Opsgenie: filter", RuleOption.conditionAppPackage setTo "com.opsgenie")
      openSheet()

      viewModel.setAppMasterSwitch(MasterSwitch.HIDE)
      runCurrent()
      viewModel.openAdvanced()
      runCurrent()

      rulesRepository.getRulePreferences(2).first()[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
      rulesRepository.getRulePreferences(3).first().contains(RuleOption.masterSwitch.key) shouldBe false
      navigator.backstack.last() shouldBe RuleDetailsScreenKey(2)
      viewModel.appDetailsState.value?.data.shouldNotBeNull().filters.map { it.id }.shouldContainExactly(3)
   }

   @Test
   fun `The sheet lists only that app's filters, in rule order`() = scope.runTest {
      rulesRepository.insert("Default")
      insertRule("Opsgenie", RuleOption.conditionAppPackage setTo "com.opsgenie")
      insertRule(
         "Opsgenie: promo",
         RuleOption.conditionAppPackage setTo "com.opsgenie",
         RuleOption.conditionBlacklistRegexes setTo setOf("promo"),
      )
      insertRule(
         "Chat: spam",
         RuleOption.conditionAppPackage setTo "com.chat",
         RuleOption.conditionWhitelistRegexes setTo setOf("spam"),
      )
      insertRule(
         "Opsgenie: Immediately",
         RuleOption.conditionAppPackage setTo "com.opsgenie",
         RuleOption.conditionNotificationChannels setTo setOf("high_now"),
      )
      insertRule("Opsgenie: filter", RuleOption.conditionAppPackage setTo "com.opsgenie")

      openSheet().filters.shouldContainExactly(
         AppFilterState(3, "Opsgenie: promo"),
         AppFilterState(6, "Opsgenie: filter"),
      )
   }

   @Test
   fun `Deleting a filter removes only that rule`() = scope.runTest {
      rulesRepository.insert("Default")
      insertRule("Opsgenie", RuleOption.conditionAppPackage setTo "com.opsgenie")
      insertRule(
         "Opsgenie: promo",
         RuleOption.conditionAppPackage setTo "com.opsgenie",
         RuleOption.conditionBlacklistRegexes setTo setOf("promo"),
      )
      openSheet()

      viewModel.deleteRule(3)
      runCurrent()

      rulesRepository.getAll().first() shouldBeSuccessWithData listOf(
         RuleMetadata(1, "Default"),
         RuleMetadata(2, "Opsgenie"),
      )
      viewModel.appDetailsState.value?.data.shouldNotBeNull().filters shouldBe emptyList()
   }

   @Test
   fun `Rules tied to no app are listed under Other rules`() = scope.runTest {
      rulesRepository.insert("Default")
      insertRule("Copy of Default")
      insertRule("Opsgenie", RuleOption.conditionAppPackage setTo "com.opsgenie")
      insertRule("Any app: promo", RuleOption.conditionBlacklistRegexes setTo setOf("promo"))

      viewModel.onServiceRegistered()
      runCurrent()

      viewModel.uiState.value.data.shouldNotBeNull().otherRules.shouldContainExactly(
         RuleMetadata(2, "Copy of Default"),
         RuleMetadata(4, "Any app: promo"),
      )
   }

   @Test
   fun `Opening a rule goes to its editor`() = scope.runTest {
      viewModel.openRule(4)
      runCurrent()

      navigator.backstack.last() shouldBe RuleDetailsScreenKey(4)
   }

   @Test
   fun `The open sheet follows master switch changes made in the editor`() = scope.runTest {
      rulesRepository.insert("Default")
      insertRule("Opsgenie", RuleOption.conditionAppPackage setTo "com.opsgenie")
      viewModel.onServiceRegistered()
      openSheet()

      rulesRepository.updateRulePreferences(2, RuleOption.masterSwitch setTo MasterSwitch.HIDE)
      runCurrent()

      viewModel.appDetailsState.value?.data.shouldNotBeNull().appWide.masterSwitch shouldBe MasterSwitch.HIDE
   }

   private suspend fun insertRule(name: String, vararg preferences: PreferencePair<*>) {
      val id = rulesRepository.insert(name)
      rulesRepository.updateRulePreferences(id, *preferences)
   }

   @Test
   fun `Closing the sheet while a switch is saving keeps it closed`() = scope.runTest {
      rulesRepository.insert("Default")
      putOpsgenieChannels()
      val saveGate = CompletableDeferred<Unit>()
      val slowRepository = object : RulesRepository by rulesRepository {
         override suspend fun insert(name: String): Int {
            saveGate.await()
            return rulesRepository.insert(name)
         }
      }
      val sheetViewModel = RuleListViewModel(
         scope.testCoroutineResourceManager(),
         {},
         slowRepository,
         historyRepository,
         serviceController,
         { pkg -> pkg },
         preferenceStore,
         navigator,
      ).also { it.key = RuleListScreenKey() }
      sheetViewModel.openAppDetails(app(ruleId = null).copy(packageName = "com.opsgenie", name = "Opsgenie"))
      runCurrent()

      sheetViewModel.setAppMasterSwitch(MasterSwitch.MUTE)
      runCurrent()
      sheetViewModel.closeAppDetails()
      saveGate.complete(Unit)
      runCurrent()

      sheetViewModel.appDetailsState.value shouldBe null
   }

   private suspend fun kotlinx.coroutines.test.TestScope.openSheet(): NotificationAppDetailsState {
      putOpsgenieChannels()
      viewModel.openAppDetails(app(ruleId = null).copy(packageName = "com.opsgenie", name = "Opsgenie"))
      runCurrent()
      return viewModel.appDetailsState.value?.data.shouldNotBeNull()
   }

   private fun putOpsgenieChannels() {
      serviceController.putNotificationChannelGroups(
         "com.opsgenie",
         listOf(
            LightNotificationChannelGroup("low", "Low priority"),
            LightNotificationChannelGroup("high", "High priority"),
         )
      )
      serviceController.putNotificationChannels(
         "com.opsgenie",
         listOf(
            LightNotificationChannel("high_now", "Immediately", groupId = "high"),
            LightNotificationChannel("misc", "Misc"),
            LightNotificationChannel("low_now", "Immediately", groupId = "low", description = "Low alerts right away"),
            LightNotificationChannel("high_later", "2 minutes later", groupId = "high"),
            LightNotificationChannel("low_later", "2 minutes later", groupId = "low"),
         )
      )
   }

   private fun group(id: String, title: String) = NotificationChannelGroupState(
      id = id,
      title = title,
      masterSwitch = MasterSwitch.SHOW,
      explicit = false,
      mixed = false,
      channels = emptyList(),
   )

   private fun channel(id: String) = NotificationChannelRuleState(
      id = id,
      title = "Immediately",
      description = null,
      masterSwitch = MasterSwitch.SHOW,
      explicit = false,
      removed = false,
      lastNotificationTitle = null,
      lastNotificationTime = null,
   )

   private fun entry(
      pkg: String,
      time: Long,
      appName: String = pkg,
      title: String = "Title",
      channel: String? = null,
   ) = HistoryEntry(appName, title, Instant.ofEpochMilli(time), packageName = pkg, channelId = channel)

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
