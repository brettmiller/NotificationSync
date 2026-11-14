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
import si.inova.kotlinova.core.outcome.CoroutineResourceManager
import si.inova.kotlinova.core.outcome.Outcome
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
         emitAll(repository.getHistory())
      }
   }

   /** Writes the same rule the Rules tab would for this entry's channel, group or app, then opens that app there. */
   fun createRule(entry: HistoryEntry, target: HistoryRuleTarget, masterSwitch: MasterSwitch) =
      resources.launchWithExceptionReporting {
         actionLogger.logAction { "HistoryScreenViewModel.createRule(${entry.packageName}, $target, $masterSwitch)" }
         val packageName = entry.packageName ?: return@launchWithExceptionReporting
         val appName = entry.notificationTitle.ifBlank { packageName }

         when (target) {
            HistoryRuleTarget.CHANNEL -> {
               val channelId = entry.channelId ?: return@launchWithExceptionReporting
               val channels = withDefault { notificationServiceController.getNotificationChannels(packageName) }
               val title = channels.firstOrNull { it.id == channelId }?.title?.ifBlank { null } ?: channelId
               rulesRepository.setChannelRule(packageName, "$appName: $title", channelId, masterSwitch)
            }

            HistoryRuleTarget.GROUP -> {
               val groupId = entry.channelGroupId ?: return@launchWithExceptionReporting
               val groups = withDefault { notificationServiceController.getNotificationChannelGroups(packageName) }
               val title = groups.firstOrNull { it.id == groupId }?.title?.ifBlank { null } ?: groupId
               rulesRepository.setChannelGroupRule(packageName, "$appName: $title", groupId, masterSwitch)
            }

            HistoryRuleTarget.APP -> rulesRepository.setAppRule(packageName, appName, masterSwitch)
         }

         navigator.navigate(ReplaceTabContentWith(RuleListScreenKey(openAppPackage = packageName)))
      }
}

enum class HistoryRuleTarget {
   CHANNEL,
   GROUP,
   APP,
}
