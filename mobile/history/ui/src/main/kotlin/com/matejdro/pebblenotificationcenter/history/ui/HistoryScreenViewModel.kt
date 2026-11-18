package com.matejdro.pebblenotificationcenter.history.ui

import androidx.compose.runtime.Stable
import com.matejdro.pebblenotificationcenter.common.logging.ActionLogger
import com.matejdro.pebblenotificationcenter.history.HistoryEntry
import com.matejdro.pebblenotificationcenter.history.HistoryRepository
import com.matejdro.pebblenotificationcenter.navigation.instructions.ReplaceTabContentWith
import com.matejdro.pebblenotificationcenter.navigation.keys.HistoryScreenKey
import com.matejdro.pebblenotificationcenter.navigation.keys.RuleListScreenKey
import com.matejdro.pebblenotificationcenter.notification.NotificationServiceController
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RulesRepository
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
import si.inova.kotlinova.navigation.navigator.Navigator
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
   private val navigator: Navigator,
) : SingleScreenViewModel<HistoryScreenKey>(resources.scope) {
   private val _uiState = MutableStateFlow<Outcome<List<HistoryEntry>>>(Outcome.Progress())
   val uiState: StateFlow<Outcome<List<HistoryEntry>>> = _uiState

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

   fun createRule(entry: HistoryEntry, target: HistoryRuleTarget, masterSwitch: MasterSwitch) =
      resources.launchWithExceptionReporting {
         actionLogger.logAction { "HistoryScreenViewModel.createRule(${entry.packageName}, $target, $masterSwitch)" }
         val packageName = entry.packageName ?: return@launchWithExceptionReporting
         val appName = entry.notificationTitle.ifBlank { packageName }

         when (target) {
            HistoryRuleTarget.CHANNEL -> {
               val channelId = entry.channelId ?: return@launchWithExceptionReporting
               val title = entry.channelName ?: channelId
               rulesRepository.setChannelRule(packageName, "$appName: $title", channelId, masterSwitch)
            }

            HistoryRuleTarget.GROUP -> {
               val groupId = entry.channelGroupId ?: return@launchWithExceptionReporting
               val title = entry.channelGroupName ?: groupId
               rulesRepository.setChannelGroupRule(packageName, "$appName: $title", groupId, masterSwitch)
            }

            HistoryRuleTarget.APP -> rulesRepository.setAppRule(packageName, appName, masterSwitch)
         }

         navigator.navigate(ReplaceTabContentWith(RuleListScreenKey(openAppPackage = packageName)))
      }
}

private class ChannelNames(val channels: Map<String, String>, val groups: Map<String, String>)

enum class HistoryRuleTarget {
   CHANNEL,
   GROUP,
   APP,
}
