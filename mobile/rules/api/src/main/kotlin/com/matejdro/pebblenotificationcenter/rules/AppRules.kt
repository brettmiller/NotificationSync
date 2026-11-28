@file:Suppress("TooManyFunctions") // Finding, reading and writing the per-app rules stays in one place.

package com.matejdro.pebblenotificationcenter.rules

import androidx.datastore.preferences.core.Preferences
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.setTo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import si.inova.kotlinova.core.outcome.Outcome

// The Rules tab, History and the watch all write per-app rules through these, so a rule lands in the same place
// whichever made it. Order is app-wide -> channel groups -> channels -> filters: the last matching rule wins, so the
// most specific one must come last.

// A double tap otherwise inserts two rules; Mutex is not reentrant, so no writer may call another.
private val ruleWriteLock = Mutex()

suspend fun RulesRepository.setAppRule(
   packageName: String,
   ruleName: String,
   masterSwitch: MasterSwitch,
): Int = ruleWriteLock.withLock {
   val ruleId = withPreferences().appWideRuleId(packageName) ?: insert(ruleName)
   writeRule(ruleId, packageName, groups = emptySet(), channels = emptySet(), masterSwitch)

   val rules = getAllRules()
   if (rules.any { it.id == RULE_ID_DEFAULT_SETTINGS } && rules.indexOfFirst { it.id == ruleId } != 1) {
      reorder(ruleId, 1)
   }
   ruleId
}

suspend fun RulesRepository.setChannelGroupRule(
   packageName: String,
   ruleName: String,
   groupId: String,
   masterSwitch: MasterSwitch,
): Int = ruleWriteLock.withLock {
   val groups = setOf(groupId)
   val ruleId = findRule(packageName, groups, channels = emptySet()) ?: insert(ruleName)
   writeRule(ruleId, packageName, groups, channels = emptySet(), masterSwitch)

   val others = withPreferences().filter { it.first != ruleId }
   val filters = others.appFilterIds(packageName)
   val firstChannelRuleOrFilter = others.indexOfFirst { (id, preferences) ->
      id in filters ||
         preferences[RuleOption.conditionAppPackage] == packageName &&
         preferences[RuleOption.conditionNotificationChannels].isNotEmpty()
   }
   moveTo(ruleId, if (firstChannelRuleOrFilter >= 0) firstChannelRuleOrFilter else others.size)
   ruleId
}

suspend fun RulesRepository.setChannelRule(
   packageName: String,
   ruleName: String,
   channelId: String,
   masterSwitch: MasterSwitch,
): Int = ruleWriteLock.withLock {
   val channels = setOf(channelId)
   val ruleId = findRule(packageName, groups = emptySet(), channels) ?: insert(ruleName)
   writeRule(ruleId, packageName, groups = emptySet(), channels, masterSwitch)

   val others = withPreferences().filter { it.first != ruleId }
   val firstFilter = others.appFilterIds(packageName).firstOrNull()
   moveTo(ruleId, if (firstFilter != null) others.indexOfFirst { it.first == firstFilter } else others.size)
   ruleId
}

/**
 * The master switch set by the app's own rule, or by its rule for [groupId] or [channelId] when one is given (the
 * rules the setters above write). Null when there is no such rule or it doesn't set the master switch.
 */
suspend fun RulesRepository.getMasterSwitch(
   packageName: String,
   groupId: String? = null,
   channelId: String? = null,
): MasterSwitch? {
   val ruleId = targetRuleId(packageName, groupId, channelId) ?: return null
   val preferences = getRulePreferences(ruleId).first()
   return preferences[RuleOption.masterSwitch].takeIf { RuleOption.masterSwitch.key in preferences }
}

/**
 * Takes the master switch out of the rule [getMasterSwitch] reads, so the broader rules decide again. The rule's other
 * settings stay; a rule that held nothing but its target and the master switch is deleted.
 */
suspend fun RulesRepository.clearMasterSwitch(
   packageName: String,
   groupId: String? = null,
   channelId: String? = null,
): Unit = ruleWriteLock.withLock {
   val ruleId = targetRuleId(packageName, groupId, channelId) ?: return
   val otherSettings = getRulePreferences(ruleId).first().asMap().keys - targetAndMasterSwitchKeys
   // The app's filters must come after its app-wide rule, so that rule stays while the app has any.
   val appWideWithFilters = groupId == null && channelId == null &&
      withPreferences().appFilterIds(packageName).isNotEmpty()
   if (otherSettings.isEmpty() && !appWideWithFilters) {
      delete(ruleId)
   } else {
      removeRulePreferences(ruleId, RuleOption.masterSwitch)
   }
}

private suspend fun RulesRepository.targetRuleId(packageName: String, groupId: String?, channelId: String?): Int? {
   return if (groupId == null && channelId == null) {
      withPreferences().appWideRuleId(packageName)
   } else {
      findRule(packageName, setOfNotNull(groupId), setOfNotNull(channelId))
   }
}

private val targetAndMasterSwitchKeys = setOf(
   RuleOption.conditionAppPackage.key,
   RuleOption.conditionNotificationChannelGroups.key,
   RuleOption.conditionNotificationChannels.key,
   RuleOption.masterSwitch.key,
)

/**
 * Adds a filter for the app with its first pattern, after all of its other rules. The app-wide rule must exist first,
 * so it stays the app's first rule.
 */
suspend fun RulesRepository.addFilterRule(
   packageName: String,
   ruleName: String,
   pattern: String,
   whitelist: Boolean,
): Int = ruleWriteLock.withLock {
   require(pattern.isNotBlank()) { "A filter needs a pattern" }
   check(withPreferences().appWideRuleId(packageName) != null) { "App-wide rule for $packageName must exist" }
   val ruleId = insert(ruleName)
   val regexes = if (whitelist) RuleOption.conditionWhitelistRegexes else RuleOption.conditionBlacklistRegexes
   updateRulePreferences(ruleId, RuleOption.conditionAppPackage setTo packageName, regexes setTo setOf(pattern))
   ruleId
}

suspend fun RulesRepository.findAppWideRule(packageName: String): Int? = withPreferences().appWideRuleId(packageName)

/** The app's own rule: the first rule for the package with no channel, group or regex condition. */
fun List<Pair<Int, Preferences>>.appWideRuleId(packageName: String): Int? {
   return firstOrNull { (id, preferences) -> preferences.isAppScoped(id, packageName) && !preferences.hasRegex() }
      ?.first
}

/**
 * The app's filters, in rule order: its rules with no channel or group condition other than the app-wide rule.
 * A filter normally has a regex, but one saved by an older version may have none; it is told apart from the app-wide
 * rule by coming after it, which [setAppRule] guarantees.
 */
fun List<Pair<Int, Preferences>>.appFilterIds(packageName: String): List<Int> {
   val appWideRuleId = appWideRuleId(packageName)
   return filter { (id, preferences) -> id != appWideRuleId && preferences.isAppScoped(id, packageName) }
      .map { it.first }
}

private fun Preferences.isAppScoped(ruleId: Int, packageName: String): Boolean {
   return ruleId != RULE_ID_DEFAULT_SETTINGS && this[RuleOption.conditionAppPackage] == packageName && isAppWideRule()
}

fun Preferences.hasRegex(): Boolean {
   return this[RuleOption.conditionWhitelistRegexes].isNotEmpty() ||
      this[RuleOption.conditionBlacklistRegexes].isNotEmpty()
}

private suspend fun RulesRepository.findRule(packageName: String, groups: Set<String>, channels: Set<String>): Int? {
   return getAllRules().lastOrNull { rule ->
      val preferences = getRulePreferences(rule.id).first()
      rule.id != RULE_ID_DEFAULT_SETTINGS &&
         preferences[RuleOption.conditionAppPackage] == packageName &&
         preferences[RuleOption.conditionNotificationChannelGroups] == groups &&
         preferences[RuleOption.conditionNotificationChannels] == channels
   }?.id
}

private suspend fun RulesRepository.writeRule(
   ruleId: Int,
   packageName: String,
   groups: Set<String>,
   channels: Set<String>,
   masterSwitch: MasterSwitch,
) {
   updateRulePreferences(
      ruleId,
      RuleOption.conditionAppPackage setTo packageName,
      RuleOption.conditionNotificationChannelGroups setTo groups,
      RuleOption.conditionNotificationChannels setTo channels,
      RuleOption.masterSwitch setTo masterSwitch,
   )
}

private suspend fun RulesRepository.moveTo(ruleId: Int, targetIndex: Int) {
   val currentIndex = getAllRules().indexOfFirst { it.id == ruleId }
   // The default rule always stays first.
   if (currentIndex >= 0 && currentIndex != targetIndex && targetIndex > 0) {
      reorder(ruleId, targetIndex)
   }
}

private suspend fun RulesRepository.withPreferences(): List<Pair<Int, Preferences>> {
   return getAllRules().map { it.id to getRulePreferences(it.id).first() }
}

private suspend fun RulesRepository.getAllRules(): List<RuleMetadata> {
   return when (val result = getAll().first { it is Outcome.Success || it is Outcome.Error }) {
      is Outcome.Success -> result.data
      is Outcome.Error -> throw result.exception
      is Outcome.Progress -> error("Result should never be progress")
   }
}

fun Preferences.isAppWideRule(): Boolean {
   return this[RuleOption.conditionAppPackage] != null &&
      this[RuleOption.conditionNotificationChannels].isEmpty() &&
      this[RuleOption.conditionNotificationChannelGroups].isEmpty()
}
