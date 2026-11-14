package com.matejdro.pebblenotificationcenter.rules

import androidx.datastore.preferences.core.Preferences
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.setTo
import kotlinx.coroutines.flow.first
import si.inova.kotlinova.core.outcome.Outcome

// The Rules tab, History and the watch all write per-app rules through these, so a rule lands in the same place
// whichever made it. Order is app-wide -> channel groups -> channels: the last matching rule wins, so the most
// specific one must come last.

suspend fun RulesRepository.setAppRule(packageName: String, ruleName: String, masterSwitch: MasterSwitch): Int {
   val ruleId = findRule(packageName, groups = emptySet(), channels = emptySet()) ?: insert(ruleName)
   writeRule(ruleId, packageName, groups = emptySet(), channels = emptySet(), masterSwitch)

   val rules = getAllRules()
   if (rules.any { it.id == RULE_ID_DEFAULT_SETTINGS } && rules.indexOfFirst { it.id == ruleId } != 1) {
      reorder(ruleId, 1)
   }
   return ruleId
}

suspend fun RulesRepository.setChannelGroupRule(
   packageName: String,
   ruleName: String,
   groupId: String,
   masterSwitch: MasterSwitch,
): Int {
   val groups = setOf(groupId)
   val ruleId = findRule(packageName, groups, channels = emptySet()) ?: insert(ruleName)
   writeRule(ruleId, packageName, groups, channels = emptySet(), masterSwitch)

   val others = getAllRules().filter { it.id != ruleId }
   val firstChannelRule = others.indexOfFirst { rule ->
      val preferences = getRulePreferences(rule.id).first()
      preferences[RuleOption.conditionAppPackage] == packageName &&
         preferences[RuleOption.conditionNotificationChannels].isNotEmpty()
   }
   moveTo(ruleId, if (firstChannelRule >= 0) firstChannelRule else others.size)
   return ruleId
}

suspend fun RulesRepository.setChannelRule(
   packageName: String,
   ruleName: String,
   channelId: String,
   masterSwitch: MasterSwitch,
): Int {
   val channels = setOf(channelId)
   val ruleId = findRule(packageName, groups = emptySet(), channels) ?: insert(ruleName)
   writeRule(ruleId, packageName, groups = emptySet(), channels, masterSwitch)

   moveTo(ruleId, getAllRules().lastIndex)
   return ruleId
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

private suspend fun RulesRepository.getAllRules(): List<RuleMetadata> {
   return when (val result = getAll().first { it is Outcome.Success || it is Outcome.Error }) {
      is Outcome.Success -> result.data
      is Outcome.Error -> throw result.exception
      is Outcome.Progress -> error("Result should never be progress")
   }
}

/** Whether these rule preferences belong to an app-wide rule: a package, and no channel or group condition. */
fun Preferences.isAppWideRule(): Boolean {
   return this[RuleOption.conditionAppPackage] != null &&
      this[RuleOption.conditionNotificationChannels].isEmpty() &&
      this[RuleOption.conditionNotificationChannelGroups].isEmpty()
}
