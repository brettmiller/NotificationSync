package com.matejdro.pebblenotificationcenter.notification

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.matejdro.pebblenotificationcenter.common.preferences.plus
import com.matejdro.pebblenotificationcenter.notification.model.ParsedNotification
import com.matejdro.pebblenotificationcenter.rules.RULE_ID_DEFAULT_SETTINGS
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.RulesRepository
import com.matejdro.pebblenotificationcenter.rules.hasRegex
import com.matejdro.pebblenotificationcenter.rules.keys.get
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import si.inova.kotlinova.core.outcome.Outcome

@Inject
class RuleResolver(private val rulesRepository: RulesRepository) {
   suspend fun resolveRules(notification: ParsedNotification): ResolvedRules {
      return resolveRules(notification, snapshot())
   }

   /**
    * All rules with their preferences, read once. Resolving a whole shade against one snapshot avoids reading
    * every rule's preferences again for every notification, which made each reconcile take a second or more.
    */
   suspend fun snapshot(): RuleSnapshot {
      return RuleSnapshot(
         rulesRepository.getAll().firstSuccessOrThrow().map { rule ->
            Triple(rule.id, rule.name, rulesRepository.getRulePreferences(rule.id).first())
         }
      )
   }

   fun resolveRules(notification: ParsedNotification, snapshot: RuleSnapshot): ResolvedRules {
      val matchingRules = snapshot.rules.filter { (id, _, preferences) ->
         id == RULE_ID_DEFAULT_SETTINGS || preferences.matches(notification)
      }

      return ResolvedRules(
         involvedRules = matchingRules.mapNotNull { (id, name, _) -> name.takeIf { id != RULE_ID_DEFAULT_SETTINGS } },
         preferences = matchingRules.map { (_, _, preferences) -> preferences }.fold(emptyPreferences(), Preferences::plus),
         hasExplicitShowRule = matchingRules.any { (id, _, preferences) ->
            // A rule without a master switch of its own (e.g. one History un-muted) leaves it to the rules before it.
            id != RULE_ID_DEFAULT_SETTINGS && preferences.setsMasterSwitch() &&
               preferences[RuleOption.masterSwitch] == MasterSwitch.SHOW
         },
         // Later rules override earlier ones, so the last one that sets the master switch is the one in effect.
         masterSwitchRule = matchingRules.lastOrNull { (_, _, preferences) -> preferences.setsMasterSwitch() }
            ?.let { (id, name, preferences) -> preferences.toMasterSwitchRule(id, name) },
      )
   }

   private fun Preferences.setsMasterSwitch(): Boolean = RuleOption.masterSwitch.key in this

   // Names the rules the Rules tab and History write by what they target; any other rule by its name.
   private fun Preferences.toMasterSwitchRule(id: Int, name: String): MasterSwitchRule {
      val packageName = this[RuleOption.conditionAppPackage]
      val groups = this[RuleOption.conditionNotificationChannelGroups]
      val channels = this[RuleOption.conditionNotificationChannels]
      if (id == RULE_ID_DEFAULT_SETTINGS) return MasterSwitchRule.Default
      if (packageName == null || hasRegex()) return MasterSwitchRule.Named(name)

      return when {
         groups.isEmpty() && channels.isEmpty() -> MasterSwitchRule.App
         groups.size == 1 && channels.isEmpty() -> MasterSwitchRule.ChannelGroup
         groups.isEmpty() && channels.size == 1 -> MasterSwitchRule.Channel
         else -> MasterSwitchRule.Named(name)
      }
   }

   private fun Preferences.matches(notification: ParsedNotification): Boolean {
      val conditionPkg = this[RuleOption.conditionAppPackage]
      if (conditionPkg != null && conditionPkg != notification.pkg) {
         return false
      }

      val conditionGroups = this[RuleOption.conditionNotificationChannelGroups]
      if (DIAGNOSTIC_DISABLE_NOTIFICATION_GRANULARITY && conditionGroups.isNotEmpty()) {
         return false
      }
      if (conditionGroups.isNotEmpty() && !conditionGroups.contains(notification.channelGroup)) {
         return false
      }

      val conditionChannels = this[RuleOption.conditionNotificationChannels]
      if (DIAGNOSTIC_DISABLE_NOTIFICATION_GRANULARITY && conditionChannels.isNotEmpty()) {
         return false
      }
      if (conditionChannels.isNotEmpty() && !conditionChannels.contains(notification.channel)) {
         return false
      }

      // A rule with an invalid user pattern never matches: dropping just that pattern could widen a Hide rule to the whole app
      val whitelistRegexes = this[RuleOption.conditionWhitelistRegexes].map { it.toRegexOrNull() ?: return false }
      val blacklistRegexes = this[RuleOption.conditionBlacklistRegexes].map { it.toRegexOrNull() ?: return false }

      if (whitelistRegexes.isNotEmpty() && !whitelistRegexes.all(notification::containsRegex)) {
         return false
      }

      if (blacklistRegexes.any(notification::containsRegex)) {
         return false
      }

      return true
   }
}

private const val DIAGNOSTIC_DISABLE_NOTIFICATION_GRANULARITY = false

class RuleSnapshot(val rules: List<Triple<Int, String, Preferences>>)

data class ResolvedRules(
   val involvedRules: List<String>,
   val preferences: Preferences,
   val hasExplicitShowRule: Boolean,
   val masterSwitchRule: MasterSwitchRule?,
)

/**
 * The rule whose master switch is in effect. The app, group and channel rules matched, so they target the notification's
 * own app, group or channel.
 */
sealed interface MasterSwitchRule {
   data object Default : MasterSwitchRule
   data object App : MasterSwitchRule
   data object ChannelGroup : MasterSwitchRule
   data object Channel : MasterSwitchRule
   data class Named(val name: String) : MasterSwitchRule
}

private fun String.toRegexOrNull(): Regex? = runCatching { Regex(this) }.getOrNull()

private fun ParsedNotification.containsRegex(regex: Regex): Boolean {
   return regex.containsMatchIn(title) || regex.containsMatchIn(subtitle) || regex.containsMatchIn(body)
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
