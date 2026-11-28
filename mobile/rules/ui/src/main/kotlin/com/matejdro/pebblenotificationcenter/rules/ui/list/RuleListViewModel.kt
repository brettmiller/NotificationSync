package com.matejdro.pebblenotificationcenter.rules.ui.list

import androidx.compose.runtime.Stable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.matejdro.pebblenotificationcenter.common.logging.ActionLogger
import com.matejdro.pebblenotificationcenter.history.HistoryEntry
import com.matejdro.pebblenotificationcenter.history.HistoryRepository
import com.matejdro.pebblenotificationcenter.history.SeenApp
import com.matejdro.pebblenotificationcenter.navigation.instructions.OpenScreenOrReplaceExistingType
import com.matejdro.pebblenotificationcenter.navigation.keys.RuleDetailsScreenKey
import com.matejdro.pebblenotificationcenter.navigation.keys.RuleListScreenKey
import com.matejdro.pebblenotificationcenter.notification.NotificationServiceController
import com.matejdro.pebblenotificationcenter.notification.api.AppNameProvider
import com.matejdro.pebblenotificationcenter.rules.GlobalPreferenceKeys
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RULE_ID_DEFAULT_SETTINGS
import com.matejdro.pebblenotificationcenter.rules.RuleMetadata
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.RulesRepository
import com.matejdro.pebblenotificationcenter.rules.addFilterRule
import com.matejdro.pebblenotificationcenter.rules.appFilterIds
import com.matejdro.pebblenotificationcenter.rules.appWideRuleId
import com.matejdro.pebblenotificationcenter.rules.findAppWideRule
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.set
import com.matejdro.pebblenotificationcenter.rules.keys.setTo
import com.matejdro.pebblenotificationcenter.rules.setAppRule
import com.matejdro.pebblenotificationcenter.rules.setChannelGroupRule
import com.matejdro.pebblenotificationcenter.rules.setChannelRule
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import si.inova.kotlinova.core.outcome.CoroutineResourceManager
import si.inova.kotlinova.core.outcome.Outcome
import si.inova.kotlinova.navigation.navigator.Navigator
import si.inova.kotlinova.navigation.services.ContributesScopedService
import si.inova.kotlinova.navigation.services.SingleScreenViewModel
import java.time.Instant

@Suppress("TooManyFunctions") // One per action on the Rules tab and the app sheet.
@Stable
@Inject
@ContributesScopedService
class RuleListViewModel(
   private val resources: CoroutineResourceManager,
   private val actionLogger: ActionLogger,
   private val rulesRepository: RulesRepository,
   private val historyRepository: HistoryRepository,
   private val notificationServiceController: NotificationServiceController,
   private val appNameProvider: AppNameProvider,
   private val preferenceStore: DataStore<Preferences>,
   private val navigator: Navigator,
) : SingleScreenViewModel<RuleListScreenKey>(resources.scope) {
   private val _uiState = MutableStateFlow<Outcome<RuleListState>>(Outcome.Progress())
   val uiState: StateFlow<Outcome<RuleListState>> = _uiState

   private val _appDetailsState = MutableStateFlow<Outcome<NotificationAppDetailsState>?>(null)
   val appDetailsState: StateFlow<Outcome<NotificationAppDetailsState>?> = _appDetailsState

   private val refreshRequests = MutableStateFlow(0)
   private var stableOrder: List<String>? = null

   override fun onServiceRegistered() {
      actionLogger.logAction { "RuleListViewModel.onServiceRegistered()" }

      resources.launchResourceControlTask(_uiState) {
         combine(
            rulesWithPreferences(),
            historyRepository.getHistory(),
            historyRepository.getSeenApps(),
            preferenceStore.data,
            refreshRequests
         ) { rulesOutcome, historyOutcome, seenAppsOutcome, globalPreferences, _ ->
            when {
               rulesOutcome is Outcome.Error -> Outcome.Error(rulesOutcome.exception)
               historyOutcome is Outcome.Error -> Outcome.Error(historyOutcome.exception)
               seenAppsOutcome is Outcome.Error -> Outcome.Error(seenAppsOutcome.exception)
               rulesOutcome is Outcome.Success && historyOutcome is Outcome.Success &&
                  seenAppsOutcome is Outcome.Success -> {
                  // Keeps an open sheet in step with changes made elsewhere, such as the editor's master switch.
                  appDetailsState.value?.data?.let { refreshOpenSheet(it.packageName, it.appName) }
                  Outcome.Success(
                     buildState(
                        preferencesByRule = rulesOutcome.data,
                        history = historyOutcome.data,
                        seenApps = seenAppsOutcome.data,
                        globalPreferences = globalPreferences,
                     )
                  )
               }

               else -> Outcome.Progress()
            }
         }.let { emitAll(it) }
      }

      key.openAppPackage?.let { loadAppDetails(it, appNameProvider.getAppName(it)) }
   }

   fun setSort(sort: NotificationSort) = resources.launchWithExceptionReporting {
      actionLogger.logAction { "RuleListViewModel.setSort($sort)" }
      preferenceStore.edit { it[GlobalPreferenceKeys.ruleListSort] = sort.id }
   }

   fun setFilter(filter: NotificationFilter) = resources.launchWithExceptionReporting {
      actionLogger.logAction { "RuleListViewModel.setFilter($filter)" }
      preferenceStore.edit { it[GlobalPreferenceKeys.ruleListFilter] = filter.id }
   }

   fun setAllEnabled(enabled: Boolean) = resources.launchWithExceptionReporting {
      actionLogger.logAction { "RuleListViewModel.setAllEnabled($enabled)" }
      val masterSwitch = if (enabled) MasterSwitch.SHOW else MasterSwitch.MUTE
      rulesRepository.updateRulePreferences(RULE_ID_DEFAULT_SETTINGS, RuleOption.masterSwitch setTo masterSwitch)

      uiState.value.data?.apps.orEmpty().forEach { app ->
         rulesRepository.setAppRule(app.packageName, app.name, masterSwitch)
      }
      refreshRequests.value += 1
   }

   fun setAppEnabled(app: NotificationAppState, enabled: Boolean) = resources.launchWithExceptionReporting {
      actionLogger.logAction { "RuleListViewModel.setAppEnabled(${app.packageName}, $enabled)" }

      rulesRepository.setAppRule(app.packageName, app.name, if (enabled) MasterSwitch.SHOW else MasterSwitch.MUTE)
      refreshRequests.value += 1
   }

   fun openAppDetails(app: NotificationAppState) {
      actionLogger.logAction { "RuleListViewModel.openAppDetails(${app.packageName})" }
      loadAppDetails(app.packageName, app.name)
   }

   private fun loadAppDetails(packageName: String, appName: String) = resources.launchWithExceptionReporting {
      _appDetailsState.value = Outcome.Progress()
      _appDetailsState.value = Outcome.Success(buildAppDetails(packageName, appName))
   }

   fun closeAppDetails() {
      actionLogger.logAction { "RuleListViewModel.closeAppDetails()" }
      _appDetailsState.value = null
   }

   fun setAppMasterSwitch(masterSwitch: MasterSwitch) = resources.launchWithExceptionReporting {
      actionLogger.logAction { "RuleListViewModel.setAppMasterSwitch($masterSwitch)" }
      val details = appDetailsState.value?.data ?: return@launchWithExceptionReporting

      rulesRepository.setAppRule(details.packageName, details.appName, masterSwitch)
      refreshAfterDetailsRuleChange(details.packageName, details.appName)
   }

   fun setGroupMasterSwitch(group: NotificationChannelGroupState, masterSwitch: MasterSwitch) {
      actionLogger.logAction { "RuleListViewModel.setGroupMasterSwitch(${group.id}, $masterSwitch)" }
      resources.launchWithExceptionReporting {
         val details = appDetailsState.value?.data ?: return@launchWithExceptionReporting
         val groupId = group.id ?: return@launchWithExceptionReporting

         rulesRepository.setChannelGroupRule(
            details.packageName,
            "${details.appName}: ${group.title}",
            groupId,
            masterSwitch,
         )
         refreshAfterDetailsRuleChange(details.packageName, details.appName)
      }
   }

   fun setChannelMasterSwitch(channel: NotificationChannelRuleState, masterSwitch: MasterSwitch) {
      actionLogger.logAction { "RuleListViewModel.setChannelMasterSwitch(${channel.id}, $masterSwitch)" }
      resources.launchWithExceptionReporting {
         val details = appDetailsState.value?.data ?: return@launchWithExceptionReporting

         rulesRepository.setChannelRule(
            details.packageName,
            "${details.appName}: ${channel.title}",
            channel.id,
            masterSwitch,
         )
         refreshAfterDetailsRuleChange(details.packageName, details.appName)
      }
   }

   fun openAdvanced() = resources.launchWithExceptionReporting {
      actionLogger.logAction { "RuleListViewModel.openAdvanced()" }
      val details = appDetailsState.value?.data ?: return@launchWithExceptionReporting

      openRuleEditor(ensureAppWideRule(details))
   }

   fun addFilter(name: String, pattern: String, whitelist: Boolean) = resources.launchWithExceptionReporting {
      actionLogger.logAction { "RuleListViewModel.addFilter(name = $name, pattern = $pattern, whitelist = $whitelist)" }
      val details = appDetailsState.value?.data ?: return@launchWithExceptionReporting
      // A filter without a pattern would act on all of the app's notifications, so none is saved until it has one.
      if (pattern.isBlank()) return@launchWithExceptionReporting

      ensureAppWideRule(details)
      // Read the filters afresh: the sheet may not have seen renames made in the editor.
      val takenNames = buildAppDetails(details.packageName, details.appName).filters.map { it.name }.toSet()
      val ruleId = rulesRepository.addFilterRule(
         details.packageName,
         uniqueFilterName(details.appName, name.trim(), takenNames),
         pattern,
         whitelist,
      )
      refreshAfterDetailsRuleChange(details.packageName, details.appName)
      openRuleEditor(ruleId)
   }

   fun openRule(id: Int) {
      actionLogger.logAction { "RuleListViewModel.openRule($id)" }
      openRuleEditor(id)
   }

   fun deleteRule(id: Int) = resources.launchWithExceptionReporting {
      actionLogger.logAction { "RuleListViewModel.deleteRule($id)" }

      rulesRepository.delete(id)
      appDetailsState.value?.data?.let { refreshAfterDetailsRuleChange(it.packageName, it.appName) }
   }

   private suspend fun ensureAppWideRule(details: NotificationAppDetailsState): Int {
      return rulesRepository.findAppWideRule(details.packageName)
         ?: rulesRepository.setAppRule(details.packageName, details.appName, details.appWide.masterSwitch)
   }

   private fun openRuleEditor(id: Int) {
      navigator.navigate(OpenScreenOrReplaceExistingType(RuleDetailsScreenKey(id)))
   }

   private fun rulesWithPreferences(): Flow<Outcome<Map<RuleMetadata, Preferences>>> {
      return rulesRepository.getAll().flatMapLatest { outcome ->
         when (outcome) {
            is Outcome.Progress -> flowOf(Outcome.Progress())
            is Outcome.Error -> flowOf(Outcome.Error(outcome.exception))
            is Outcome.Success -> if (outcome.data.isEmpty()) {
               flowOf(Outcome.Success(emptyMap()))
            } else {
               combine(
                  outcome.data.map { rule -> rulesRepository.getRulePreferences(rule.id).map { rule to it } }
               ) { Outcome.Success(it.toMap()) }
            }
         }
      }
   }

   private fun refreshOpenSheet(packageName: String, appName: String) = resources.launchWithExceptionReporting {
      val details = buildAppDetails(packageName, appName)
      // The sheet may have been closed or switched to another app while this was built.
      if (appDetailsState.value?.data?.packageName == packageName) {
         _appDetailsState.value = Outcome.Success(details)
      }
   }

   private suspend fun refreshAfterDetailsRuleChange(packageName: String, appName: String) {
      refreshRequests.value += 1
      val details = buildAppDetails(packageName, appName)
      // The sheet may have been closed while the rule was saving; don't pop it back open.
      if (appDetailsState.value?.data?.packageName == packageName) {
         _appDetailsState.value = Outcome.Success(details)
      }
   }

   private suspend fun buildState(
      preferencesByRule: Map<RuleMetadata, Preferences>,
      history: List<HistoryEntry>,
      seenApps: List<SeenApp>,
      globalPreferences: Preferences,
   ): RuleListState {
      val defaultMasterSwitch = preferencesByRule.defaultMasterSwitch()
      val packagesWithRules = preferencesByRule.values.mapNotNullTo(mutableSetOf()) {
         it[RuleOption.conditionAppPackage]
      }
      val rulePreferences = preferencesByRule.idsWithPreferences()
      val appWideRules = packagesWithRules.mapNotNull { packageName ->
         val ruleId = rulePreferences.appWideRuleId(packageName) ?: return@mapNotNull null
         val masterSwitch = rulePreferences.first { it.first == ruleId }.second[RuleOption.masterSwitch]
         packageName to (ruleId to masterSwitch)
      }.toMap()
      val countsByPackage = history.groupingBy { it.packageName }.eachCount()
      val seenByPackage = seenApps.associateBy { it.packageName }

      val rows = (seenByPackage.keys + packagesWithRules).map { packageName ->
         val seenApp = seenByPackage[packageName]
         val appRule = appWideRules[packageName]
         val masterSwitch = appRule?.second ?: defaultMasterSwitch
         NotificationAppState(
            packageName = packageName,
            name = appNameProvider.getAppName(packageName).takeIf { it != packageName }
               ?: seenApp?.name
               ?: packageName,
            notificationCount = countsByPackage[packageName] ?: 0,
            lastNotification = seenApp?.lastSeen,
            enabled = masterSwitch == MasterSwitch.SHOW,
            masterSwitch = masterSwitch,
            ruleId = appRule?.first,
         )
      }

      val sortedApps = rows.sortedWith(
         compareByDescending<NotificationAppState> { it.lastNotification ?: Instant.EPOCH }
            .thenBy { it.name.lowercase() }
      )

      return RuleListState(
         apps = applyStableOrder(sortedApps),
         defaultEnabled = defaultMasterSwitch == MasterSwitch.SHOW,
         defaultMasterSwitch = defaultMasterSwitch,
         sort = NotificationSort.entries.firstOrNull { it.id == globalPreferences[GlobalPreferenceKeys.ruleListSort] }
            ?: NotificationSort.Recent,
         filter = NotificationFilter.entries.firstOrNull {
            it.id == globalPreferences[GlobalPreferenceKeys.ruleListFilter]
         } ?: NotificationFilter.All,
         otherRules = preferencesByRule
            .filter { (rule, preferences) ->
               rule.id != RULE_ID_DEFAULT_SETTINGS && preferences[RuleOption.conditionAppPackage] == null
            }
            .keys
            .toList(),
      )
   }

   /**
    * Rows keep the position they had when the list was first shown. Notifications arrive while the screen is open,
    * and re-sorting every time made rows jump under the user's finger. Apps that appear later are added at the
    * end; the full sort applies again next time the screen is opened.
    */
   private fun applyStableOrder(sortedApps: List<NotificationAppState>): List<NotificationAppState> {
      val previousOrder = stableOrder
      if (previousOrder == null) {
         stableOrder = sortedApps.map { it.packageName }
         return sortedApps
      }

      val positions = previousOrder.withIndex().associate { (index, key) -> key to index }
      val (known, new) = sortedApps.partition { positions.containsKey(it.packageName) }
      val result = known.sortedBy { positions.getValue(it.packageName) } + new
      stableOrder = result.map { it.packageName }
      return result
   }

   private suspend fun lastNotificationByChannel(packageName: String): Map<String?, HistoryEntry> {
      return historyRepository.getHistory().firstSuccessOrThrow()
         .filter { it.packageName == packageName && it.channelId != null }
         .groupBy { it.channelId }
         .mapValues { (_, entries) -> entries.maxBy { it.time } }
   }

   private suspend fun buildAppDetails(
      packageName: String,
      appName: String,
   ): NotificationAppDetailsState {
      val rules = rulesRepository.getAll().firstSuccessOrThrow()
      val preferencesByRule = rules.associateWith { rulesRepository.getRulePreferences(it.id).first() }
      val appRules = preferencesByRule.entries
         .mapNotNull { (rule, preferences) ->
            if (preferences[RuleOption.conditionAppPackage] != packageName) return@mapNotNull null

            AppRule(
               id = rule.id,
               masterSwitch = preferences[RuleOption.masterSwitch],
               groups = preferences[RuleOption.conditionNotificationChannelGroups],
               channels = preferences[RuleOption.conditionNotificationChannels],
            )
         }
      val appWideRule = preferencesByRule.appWideRuleId(packageName).let { id -> appRules.firstOrNull { it.id == id } }
      val appWideMasterSwitch = appWideRule?.masterSwitch ?: preferencesByRule.defaultMasterSwitch()

      val lastNotificationByChannel = lastNotificationByChannel(packageName)

      val androidGroups = notificationServiceController.getNotificationChannelGroups(packageName)
      val androidChannels = notificationServiceController.getNotificationChannels(packageName)
      val knownGroupIds = androidGroups.mapTo(mutableSetOf()) { it.id }
      val offeredChannelIds = androidChannels.mapTo(mutableSetOf()) { it.id }
      val removedChannels = appRules.flatMap { it.channels }.distinct().filter { it !in offeredChannelIds }.sorted()

      fun channelState(
         id: String,
         title: String,
         description: String?,
         groupMasterSwitch: MasterSwitch,
         removed: Boolean,
      ): NotificationChannelRuleState {
         val channelRule = appRules.lastOrNull { !it.appWide && id in it.channels }
         val lastNotification = lastNotificationByChannel[id]
         return NotificationChannelRuleState(
            id = id,
            title = title.ifBlank { id },
            description = description,
            masterSwitch = channelRule?.masterSwitch ?: groupMasterSwitch,
            explicit = channelRule != null,
            removed = removed,
            lastNotificationTitle = lastNotification?.notificationSubtitle?.ifBlank { null },
            lastNotificationTime = lastNotification?.time,
         )
      }

      val groups = androidGroups.map { group ->
         val groupRule = appRules.lastOrNull { it.groups == setOf(group.id) && it.channels.isEmpty() }
         val groupMasterSwitch = groupRule?.masterSwitch ?: appWideMasterSwitch
         val channels = androidChannels.filter { it.groupId == group.id }.map {
            channelState(it.id, it.title, it.description, groupMasterSwitch, removed = false)
         }
         NotificationChannelGroupState(
            id = group.id,
            title = group.title.ifBlank { group.id },
            masterSwitch = groupMasterSwitch,
            explicit = groupRule != null,
            mixed = channels.any { it.explicit && it.masterSwitch != groupMasterSwitch },
            channels = channels,
         )
      }

      val otherChannels = androidChannels.filter { it.groupId == null || it.groupId !in knownGroupIds }.map {
         channelState(it.id, it.title, it.description, appWideMasterSwitch, removed = false)
      } + removedChannels.map { channelState(it, it, null, appWideMasterSwitch, removed = true) }
      val otherGroup = NotificationChannelGroupState(
         id = null,
         title = null,
         masterSwitch = appWideMasterSwitch,
         explicit = false,
         mixed = false,
         channels = otherChannels,
      ).takeIf { otherChannels.isNotEmpty() }

      return NotificationAppDetailsState(
         packageName = packageName,
         appName = appName,
         appWide = NotificationAppWideRuleState(
            masterSwitch = appWideMasterSwitch,
            explicit = appWideRule != null,
         ),
         groups = groups + listOfNotNull(otherGroup),
         filters = preferencesByRule.filtersOf(packageName),
      )
   }
}

@Stable
data class RuleListState(
   val apps: List<NotificationAppState>,
   val defaultEnabled: Boolean,
   val defaultMasterSwitch: MasterSwitch,
   val sort: NotificationSort = NotificationSort.Recent,
   val filter: NotificationFilter = NotificationFilter.All,
   /** Rules tied to no app, such as old copies; listed only so they can be found and removed. */
   val otherRules: List<RuleMetadata> = emptyList(),
)

@Stable
data class NotificationAppState(
   val packageName: String,
   val name: String,
   val notificationCount: Int,
   val lastNotification: Instant?,
   val enabled: Boolean,
   val masterSwitch: MasterSwitch,
   val ruleId: Int?,
)

@Stable
data class NotificationAppDetailsState(
   val packageName: String,
   val appName: String,
   val appWide: NotificationAppWideRuleState,
   /** Android's groups in Android's order, then "Other" (id null) for ungrouped and removed channels. */
   val groups: List<NotificationChannelGroupState>,
   /** The app's text filters, in rule order. */
   val filters: List<AppFilterState> = emptyList(),
)

@Stable
data class AppFilterState(
   val id: Int,
   val name: String,
)

@Stable
data class NotificationAppWideRuleState(
   val masterSwitch: MasterSwitch,
   val explicit: Boolean,
)

@Stable
data class NotificationChannelGroupState(
   /** Null for the "Other" section, which has no rule of its own. */
   val id: String?,
   val title: String?,
   val masterSwitch: MasterSwitch,
   val explicit: Boolean,
   /** Some channel in this group has its own rule that differs from the group's setting. */
   val mixed: Boolean,
   val channels: List<NotificationChannelRuleState>,
)

@Stable
data class NotificationChannelRuleState(
   val id: String,
   val title: String,
   val description: String?,
   val masterSwitch: MasterSwitch,
   val explicit: Boolean,
   /** A rule still points at this channel, but the app no longer offers it. */
   val removed: Boolean,
   val lastNotificationTitle: String?,
   val lastNotificationTime: Instant?,
)

/** [id] is persisted, so it must never change. */
enum class NotificationSort(val id: String) {
   Recent("recent"),
   NameAscending("name_ascending"),
   NameDescending("name_descending"),
}

/** [id] is persisted, so it must never change. */
enum class NotificationFilter(val id: String) {
   All("all"),
   Enabled("enabled"),
   Disabled("disabled"),
   Shown("shown"),
   Silenced("silenced"),
   Hidden("hidden"),
}

private data class AppRule(
   val id: Int,
   val masterSwitch: MasterSwitch,
   val groups: Set<String>,
   val channels: Set<String>,
) {
   val appWide: Boolean = groups.isEmpty() && channels.isEmpty()
}

private fun Map<RuleMetadata, Preferences>.idsWithPreferences(): List<Pair<Int, Preferences>> {
   return map { (rule, preferences) -> rule.id to preferences }
}

private fun Map<RuleMetadata, Preferences>.appWideRuleId(packageName: String): Int? {
   return idsWithPreferences().appWideRuleId(packageName)
}

private fun Map<RuleMetadata, Preferences>.filtersOf(packageName: String): List<AppFilterState> {
   val names = keys.associate { it.id to it.name }
   return idsWithPreferences().appFilterIds(packageName).map { AppFilterState(it, names.getValue(it)) }
}

/** "<App>: <name>", or "<App>: filter <n>" when unnamed, numbered past any name the app's filters already use. */
internal fun uniqueFilterName(appName: String, name: String, takenNames: Set<String>): String {
   val base = "$appName: ${name.ifEmpty { "filter" }}"
   val numbered = generateSequence(if (name.isEmpty()) 1 else 2) { it + 1 }.map { "$base $it" }
   val candidates = if (name.isEmpty()) numbered else sequenceOf(base) + numbered
   return candidates.first { it !in takenNames }
}

private fun Map<RuleMetadata, Preferences>.defaultMasterSwitch(): MasterSwitch {
   return entries.firstOrNull { it.key.id == RULE_ID_DEFAULT_SETTINGS }?.value?.get(RuleOption.masterSwitch)
      ?: MasterSwitch.SHOW
}

private suspend fun <T> Flow<Outcome<T>>.firstSuccessOrThrow(): T {
   val result = first {
      it is Outcome.Success || it is Outcome.Error
   }

   return when (result) {
      is Outcome.Success -> result.data
      is Outcome.Error -> throw result.exception
      is Outcome.Progress -> error("Result should never be progress")
   }
}
