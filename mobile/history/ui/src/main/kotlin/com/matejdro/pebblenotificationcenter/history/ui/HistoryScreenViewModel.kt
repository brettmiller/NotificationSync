package com.matejdro.pebblenotificationcenter.history.ui

import androidx.compose.runtime.Stable
import com.matejdro.pebblenotificationcenter.common.logging.ActionLogger
import com.matejdro.pebblenotificationcenter.history.HistoryEntry
import com.matejdro.pebblenotificationcenter.history.HistoryRepository
import com.matejdro.pebblenotificationcenter.navigation.keys.HistoryScreenKey
import com.matejdro.pebblenotificationcenter.notification.NotificationServiceController
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RulesRepository
import com.matejdro.pebblenotificationcenter.rules.clearMasterSwitch
import com.matejdro.pebblenotificationcenter.rules.getMasterSwitch
import com.matejdro.pebblenotificationcenter.rules.setAppRule
import com.matejdro.pebblenotificationcenter.rules.setChannelGroupRule
import com.matejdro.pebblenotificationcenter.rules.setChannelRule
import dev.zacsweers.metro.Inject
import dispatch.core.withDefault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import si.inova.kotlinova.core.outcome.CoroutineResourceManager
import si.inova.kotlinova.core.outcome.Outcome
import si.inova.kotlinova.core.outcome.mapDataSuspend
import si.inova.kotlinova.navigation.services.ContributesScopedService
import si.inova.kotlinova.navigation.services.SingleScreenViewModel

@Stable
@Inject
@ContributesScopedService
class HistoryScreenViewModel(
   private val resources: CoroutineResourceManager,
   private val repository: HistoryRepository,
   private val actionLogger: ActionLogger,
   private val rulesRepository: RulesRepository,
   private val notificationServiceController: NotificationServiceController,
) : SingleScreenViewModel<HistoryScreenKey>(resources.scope) {
   private val _uiState = MutableStateFlow<Outcome<List<HistoryEntry>>>(Outcome.Progress())
   val uiState: StateFlow<Outcome<List<HistoryEntry>>> = _uiState

   private val _activeRules = MutableStateFlow<Outcome<Map<HistoryRuleTarget, MasterSwitch>>>(Outcome.Progress())

   /** What the rules for the entry whose menu is open set: its channel's, group's and app's own master switches. */
   val activeRules: StateFlow<Outcome<Map<HistoryRuleTarget, MasterSwitch>>> = _activeRules

   override fun onServiceRegistered() {
      actionLogger.logAction { "HistoryScreenViewModel.onServiceRegistered()" }
      resources.launchResourceControlTask(_uiState) {
         val namesByPackage = HashMap<String, ChannelNames>()
         emitAll(
            repository.getHistory().map { outcome ->
               outcome.mapDataSuspend { entries -> entries.map { it.withChannelNames(namesByPackage) } }
            }
         )
      }
   }

   private suspend fun HistoryEntry.withChannelNames(namesByPackage: MutableMap<String, ChannelNames>): HistoryEntry {
      val packageName = packageName ?: return this
      if (channelId == null && channelGroupId == null) return this

      val names = namesByPackage.getOrPut(packageName) {
         withDefault {
            ChannelNames(
               channels = notificationServiceController.getNotificationChannels(packageName).associate { it.id to it.title },
               groups = notificationServiceController.getNotificationChannelGroups(packageName).associate { it.id to it.title },
            )
         }
      }
      return copy(
         channelName = names.channels[channelId]?.ifBlank { null },
         channelGroupName = names.groups[channelGroupId]?.ifBlank { null },
      )
   }

   fun loadActiveRules(entry: HistoryEntry) {
      actionLogger.logAction { "HistoryScreenViewModel.loadActiveRules(${entry.packageName})" }
      // The previous entry's state must not show while this one loads.
      _activeRules.value = Outcome.Progress()
      resources.launchResourceControlTask(_activeRules) {
         val packageName = entry.packageName
         val rules = if (packageName == null) {
            emptyMap()
         } else {
            buildMap {
               entry.channelId?.let { channelId ->
                  rulesRepository.getMasterSwitch(packageName, channelId = channelId)?.let { put(HistoryRuleTarget.CHANNEL, it) }
               }
               entry.channelGroupId?.let { groupId ->
                  rulesRepository.getMasterSwitch(packageName, groupId = groupId)?.let { put(HistoryRuleTarget.GROUP, it) }
               }
               rulesRepository.getMasterSwitch(packageName)?.let { put(HistoryRuleTarget.APP, it) }
            }
         }
         emit(Outcome.Success(rules))
      }
   }

   /** Sets the master switch of the rule for [target], or with a null [masterSwitch] takes it out of that rule again. */
   fun applyRule(entry: HistoryEntry, target: HistoryRuleTarget, masterSwitch: MasterSwitch?) =
      resources.launchWithExceptionReporting {
         actionLogger.logAction { "HistoryScreenViewModel.applyRule(${entry.packageName}, $target, $masterSwitch)" }
         val packageName = entry.packageName ?: return@launchWithExceptionReporting

         if (masterSwitch == null) {
            clearRule(entry, packageName, target)
         } else {
            setRule(entry, packageName, target, masterSwitch)
         }
      }

   private suspend fun setRule(entry: HistoryEntry, packageName: String, target: HistoryRuleTarget, masterSwitch: MasterSwitch) {
      val appName = entry.notificationTitle.ifBlank { packageName }

      when (target) {
         HistoryRuleTarget.CHANNEL -> {
            val channelId = entry.channelId ?: return
            val title = entry.channelName ?: channelId
            rulesRepository.setChannelRule(packageName, "$appName: $title", channelId, masterSwitch)
         }

         HistoryRuleTarget.GROUP -> {
            val groupId = entry.channelGroupId ?: return
            val title = entry.channelGroupName ?: groupId
            rulesRepository.setChannelGroupRule(packageName, "$appName: $title", groupId, masterSwitch)
         }

         HistoryRuleTarget.APP -> rulesRepository.setAppRule(packageName, appName, masterSwitch)
      }
   }

   private suspend fun clearRule(entry: HistoryEntry, packageName: String, target: HistoryRuleTarget) {
      when (target) {
         HistoryRuleTarget.CHANNEL -> rulesRepository.clearMasterSwitch(packageName, channelId = entry.channelId ?: return)
         HistoryRuleTarget.GROUP -> rulesRepository.clearMasterSwitch(packageName, groupId = entry.channelGroupId ?: return)
         HistoryRuleTarget.APP -> rulesRepository.clearMasterSwitch(packageName)
      }
   }
}

private class ChannelNames(val channels: Map<String, String>, val groups: Map<String, String>)

enum class HistoryRuleTarget {
   CHANNEL,
   GROUP,
   APP,
}
