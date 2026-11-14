package com.matejdro.pebblenotificationcenter.rules.ui.details

import androidx.compose.runtime.Stable
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.matejdro.pebblenotificationcenter.common.logging.ActionLogger
import com.matejdro.pebblenotificationcenter.common.preferences.plus
import com.matejdro.pebblenotificationcenter.navigation.keys.RuleDetailsScreenKey
import com.matejdro.pebblenotificationcenter.notification.NotificationServiceController
import com.matejdro.pebblenotificationcenter.notification.api.AppNameProvider
import com.matejdro.pebblenotificationcenter.rules.RULE_ID_DEFAULT_SETTINGS
import com.matejdro.pebblenotificationcenter.rules.RuleMetadata
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.RulesRepository
import com.matejdro.pebblenotificationcenter.rules.findAppWideRule
import com.matejdro.pebblenotificationcenter.rules.isAppWideRule
import com.matejdro.pebblenotificationcenter.rules.keys.PreferenceKeyWithDefault
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.setTo
import com.matejdro.pebblenotificationcenter.rules.ui.errors.RuleMissingException
import dev.zacsweers.metro.Inject
import dispatch.core.withDefault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import si.inova.kotlinova.core.outcome.CoroutineResourceManager
import si.inova.kotlinova.core.outcome.Outcome
import si.inova.kotlinova.core.outcome.mapDataSuspend
import si.inova.kotlinova.navigation.instructions.goBack
import si.inova.kotlinova.navigation.navigator.Navigator
import si.inova.kotlinova.navigation.services.ContributesScopedService
import si.inova.kotlinova.navigation.services.SingleScreenViewModel

@Stable
@Inject
@ContributesScopedService
class RuleDetailsViewModel(
   private val resources: CoroutineResourceManager,
   private val actionLogger: ActionLogger,
   private val rulesRepository: RulesRepository,
   private val appNameProvider: AppNameProvider,
   private val notificationServiceController: NotificationServiceController,
   private val navigator: Navigator,
) : SingleScreenViewModel<RuleDetailsScreenKey>(resources.scope) {
   private val _uiState = MutableStateFlow<Outcome<RuleDetailsScreenState>>(Outcome.Progress())
   val uiState: StateFlow<Outcome<RuleDetailsScreenState>> = _uiState

   override fun onServiceRegistered() {
      actionLogger.logAction { "RuleDetailsViewModel.onServiceRegistered()" }
      resources.launchResourceControlTask(_uiState) {
         val ruleFlow = rulesRepository.getSingle(key.id).distinctUntilChanged()

         val defaultSettingsPreferenceFlow = if (key.id != RULE_ID_DEFAULT_SETTINGS) {
            rulesRepository.getRulePreferences(RULE_ID_DEFAULT_SETTINGS)
         } else {
            flowOf(emptyPreferences())
         }

         val preferencesFlow = defaultSettingsPreferenceFlow.flatMapLatest { defaultPreferences ->
            rulesRepository.getRulePreferences(key.id).map { overridePreferences ->
               defaultPreferences + overridePreferences
            }
         }.distinctUntilChanged()

         emitAll(
            combine(ruleFlow, preferencesFlow) { ruleOutcome, preferences ->
               if (ruleOutcome.data == null) {
                  return@combine Outcome.Error(RuleMissingException())
               }

               ruleOutcome.mapDataSuspend { rule ->
                  val targetAppPackage = preferences[RuleOption.conditionAppPackage]
                  val targetAppName = withDefault { targetAppPackage?.let(appNameProvider::getAppName) }

                  val targetChannelNames = targetAppPackage?.let { pkg ->
                     val channelIds = preferences[RuleOption.conditionNotificationChannels]
                     if (!channelIds.isEmpty()) {
                        val allChannels = withDefault { notificationServiceController.getNotificationChannels(pkg) }

                        channelIds.map { id -> allChannels.firstOrNull { it.id == id }?.title ?: id }
                     } else {
                        emptyList()
                     }
                  }.orEmpty()

                  val targetChannelGroupNames = channelGroupNames(
                     targetAppPackage,
                     preferences[RuleOption.conditionNotificationChannelGroups],
                  )

                  val isTheAppWideRule = isTheAppWideRule(preferences)

                  RuleDetailsScreenState(
                     ruleMetadata = requireNotNull(rule) { "Rule should not be null here, it was checked above" },
                     preferences = preferences,
                     targetAppName = targetAppName,
                     targetChannelNames = targetChannelNames,
                     targetChannelGroupNames = targetChannelGroupNames,
                     whitelistRegexes = preferences[RuleOption.conditionWhitelistRegexes].toList(),
                     blacklistRegexes = preferences[RuleOption.conditionBlacklistRegexes].toList(),
                     appLocked = targetAppPackage != null,
                     filter = isTheAppWideRule == false,
                     appWide = isTheAppWideRule == true,
                  )
               }
            }
         )
      }
   }

   /** Null unless the rule is an app's app-wide rule or one of its filters; otherwise whether it's the app-wide one. */
   private suspend fun isTheAppWideRule(preferences: Preferences): Boolean? {
      val packageName = preferences[RuleOption.conditionAppPackage] ?: return null
      if (!preferences.isAppWideRule()) return null
      return rulesRepository.findAppWideRule(packageName) == key.id
   }

   fun deleteRule(largeScreen: Boolean) = resources.launchWithExceptionReporting {
      actionLogger.logAction { "RuleDetailsViewModel.deleteRule()" }
      // Removing the app-wide rule would let a filter still waiting for its regex take its place.
      if (uiState.value.data?.appWide == true) return@launchWithExceptionReporting

      rulesRepository.delete(key.id)
      if (!largeScreen) {
         navigator.goBack()
      }
   }

   fun renameRule(newName: String) = resources.launchWithExceptionReporting {
      actionLogger.logAction { "RuleDetailsViewModel.renameRule()" }

      rulesRepository.edit(RuleMetadata(key.id, newName))
   }

   fun <T> updatePreference(key: PreferenceKeyWithDefault<T>, value: T) = resources.launchWithExceptionReporting {
      actionLogger.logAction { "RuleDetailsViewModel.updatePreference($key, ${value ?: "null"})" }

      rulesRepository.updateRulePreferences(this@RuleDetailsViewModel.key.id, key setTo value)
   }

   private suspend fun channelGroupNames(pkg: String?, groupIds: Set<String>): List<String> {
      if (pkg == null || groupIds.isEmpty()) return emptyList()

      val allGroups = withDefault { notificationServiceController.getNotificationChannelGroups(pkg) }
      return groupIds.map { id -> allGroups.firstOrNull { it.id == id }?.title ?: id }
   }

   fun addRegex(whitelist: Boolean, regex: String) = resources.launchWithExceptionReporting {
      actionLogger.logAction { "RuleDetailsViewModel.addRegex(whitelist = $whitelist, regex = $regex)" }

      updateRegexes(whitelist) {
         it + regex
      }
   }

   fun editRegex(whitelist: Boolean, index: Int, newValue: String?) = resources.launchWithExceptionReporting {
      actionLogger.logAction {
         "RuleDetailsViewModel.editRegex(whitelist = $whitelist, index = $index, newValue = ${newValue ?: "null"})"
      }

      updateRegexes(whitelist) { list ->
         if (newValue != null) {
            list.mapIndexed { listIndex, existingValue -> if (listIndex == index) newValue else existingValue }
         } else {
            list.filterIndexed { listIndex, _ -> listIndex != index }
         }
      }
   }

   private suspend fun updateRegexes(whitelist: Boolean, update: (List<String>) -> List<String>) {
      val data = uiState.value.data ?: return
      val existingValue = if (whitelist) data.whitelistRegexes else data.blacklistRegexes
      val targetPreference = if (whitelist) RuleOption.conditionWhitelistRegexes else RuleOption.conditionBlacklistRegexes
      val newSet = update(existingValue).toSet()

      rulesRepository.updateRulePreferences(key.id, targetPreference setTo newSet)
   }
}

@Stable
data class RuleDetailsScreenState(
   val ruleMetadata: RuleMetadata,
   val preferences: Preferences,
   val targetAppName: String? = null,
   val targetChannelNames: List<String> = emptyList(),
   val targetChannelGroupNames: List<String> = emptyList(),
   val whitelistRegexes: List<String> = emptyList(),
   val blacklistRegexes: List<String> = emptyList(),
   /** Tied to an app (app-wide, group, channel or filter rule), so the app can't be changed here. */
   val appLocked: Boolean = false,
   /** One of an app's text filters, the only app-tied rule whose regexes are edited here. */
   val filter: Boolean = false,
   /** The app's own rule; set back to the default from the Rules tab, not deleted. */
   val appWide: Boolean = false,
)
