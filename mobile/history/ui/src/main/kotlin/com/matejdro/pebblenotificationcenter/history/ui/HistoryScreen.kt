package com.matejdro.pebblenotificationcenter.history.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.matejdro.pebblenotificationcenter.history.HistoryEntry
import com.matejdro.pebblenotificationcenter.navigation.keys.HistoryScreenKey
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.ui.components.ProgressErrorSuccessScaffold
import com.matejdro.pebblenotificationcenter.ui.debugging.PreviewTheme
import si.inova.kotlinova.compose.components.itemsWithDivider
import si.inova.kotlinova.compose.flow.collectAsStateWithLifecycleAndBlinkingPrevention
import si.inova.kotlinova.compose.time.ComposeAndroidDateTimeFormatter
import si.inova.kotlinova.compose.time.LocalDateFormatter
import si.inova.kotlinova.core.time.FakeAndroidDateTimeFormatter
import si.inova.kotlinova.core.time.FakeAndroidTimeProvider
import si.inova.kotlinova.core.time.TimeProvider
import si.inova.kotlinova.navigation.screens.InjectNavigationScreen
import si.inova.kotlinova.navigation.screens.Screen
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.FormatStyle

@InjectNavigationScreen
class HistoryScreen(
   private val viewModel: HistoryScreenViewModel,
   private val timeProvider: TimeProvider,
) : Screen<HistoryScreenKey>() {
   @Composable
   override fun Content(key: HistoryScreenKey) {
      val state = viewModel.uiState.collectAsStateWithLifecycleAndBlinkingPrevention()

      ProgressErrorSuccessScaffold(
         state::value,
         errorProgressModifier = Modifier.safeDrawingPadding(),
      ) {
         HistoryScreenContent(it, timeProvider, viewModel::createRule)
      }
   }
}

@Composable
private fun HistoryScreenContent(
   history: List<HistoryEntry>,
   timeProvider: TimeProvider,
   createRule: (HistoryEntry, HistoryRuleTarget, MasterSwitch) -> Unit,
   initiallyOpenMenu: HistoryEntry? = null,
) {
   LazyColumn(
      contentPadding = WindowInsets.safeDrawing.asPaddingValues(),
   ) {
      itemsWithDivider(history) { historyEntry ->
         HistoryItem(historyEntry, timeProvider, createRule, menuInitiallyOpen = historyEntry == initiallyOpenMenu)
      }
   }
}

@Composable
private fun HistoryItem(
   historyEntry: HistoryEntry,
   timeProvider: TimeProvider,
   createRule: (HistoryEntry, HistoryRuleTarget, MasterSwitch) -> Unit,
   menuInitiallyOpen: Boolean,
) {
   var menuOpen by remember { mutableStateOf(menuInitiallyOpen) }
   // Entries from test notifications and from before the update have no package, so no rule can target them.
   val clickModifier = if (historyEntry.packageName != null) {
      Modifier.clickable(onClickLabel = stringResource(R.string.create_rule)) { menuOpen = true }
   } else {
      Modifier
   }

   Box {
      HistoryItemText(historyEntry, timeProvider, modifier = clickModifier)
      DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
         for (option in ruleOptions(historyEntry)) {
            DropdownMenuItem(
               text = { Text(stringResource(option.label)) },
               onClick = {
                  menuOpen = false
                  createRule(historyEntry, option.target, option.masterSwitch)
               },
            )
         }
      }
   }
}

private class RuleMenuOption(@StringRes val label: Int, val target: HistoryRuleTarget, val masterSwitch: MasterSwitch)

private fun ruleOptions(entry: HistoryEntry): List<RuleMenuOption> = buildList {
   if (entry.channelId != null) {
      add(RuleMenuOption(R.string.silence_channel, HistoryRuleTarget.CHANNEL, MasterSwitch.MUTE))
      add(RuleMenuOption(R.string.hide_channel, HistoryRuleTarget.CHANNEL, MasterSwitch.HIDE))
   }
   if (entry.channelGroupId != null) {
      add(RuleMenuOption(R.string.silence_group, HistoryRuleTarget.GROUP, MasterSwitch.MUTE))
      add(RuleMenuOption(R.string.hide_group, HistoryRuleTarget.GROUP, MasterSwitch.HIDE))
   }
   add(RuleMenuOption(R.string.silence_app, HistoryRuleTarget.APP, MasterSwitch.MUTE))
   add(RuleMenuOption(R.string.hide_app, HistoryRuleTarget.APP, MasterSwitch.HIDE))
}

@Composable
private fun HistoryItemText(
   historyEntry: HistoryEntry,
   timeProvider: TimeProvider,
   modifier: Modifier = Modifier,
) {
   Column(
      modifier
         .fillMaxWidth()
         .padding(16.dp)
   ) {
      Text(historyEntry.notificationTitle, fontWeight = FontWeight.Bold)
      Text(historyEntry.notificationSubtitle)

      val localDateTime = historyEntry.time.atZone(timeProvider.systemDefaultZoneId()).toLocalDateTime()
      Text(LocalDateFormatter.current.ofLocalizedDateTime(FormatStyle.SHORT).format(localDateTime))

      val channel = historyEntry.channelName ?: historyEntry.channelId
      if (channel != null) {
         Text(stringResource(R.string.history_channel, channel), Modifier.padding(top = 8.dp))
      }
      val group = historyEntry.channelGroupName ?: historyEntry.channelGroupId
      if (group != null) {
         Text(stringResource(R.string.history_group, group))
      }

      Text(stringResource(R.string.active_rules), Modifier.padding(top = 8.dp))
      for (rule in listOf(stringResource(R.string.default_rule)) + historyEntry.affectedRules) {
         Text("• $rule", Modifier.padding(start = 4.dp))
      }

      val muteReason = historyEntry.muteReason
      val hideReason = historyEntry.hideReason
      if (muteReason != null) {
         Text(stringResource(R.string.history_notification_muted, muteReason), Modifier.padding(top = 8.dp))
      } else if (hideReason != null) {
         Text(stringResource(R.string.history_notification_hidden, hideReason), Modifier.padding(top = 8.dp))
      } else {
         Text(stringResource(R.string.history_notification_shown), Modifier.padding(top = 8.dp))
      }
   }
}

@Preview
@Composable
internal fun HistoryScreenPreview() {
   PreviewTheme {
      CompositionLocalProvider(LocalDateFormatter provides ComposeAndroidDateTimeFormatter(FakeAndroidDateTimeFormatter())) {
         HistoryScreenContent(
            listOf(
               HistoryEntry(
                  "Notification A",
                  "Subtitle",
                  ZonedDateTime.of(2026, 1, 10, 9, 30, 0, 0, ZoneId.of("Europe/Berlin")).toInstant(),
                  listOf("Rule A", "Rule B"),
                  "Annoying person",
                  channelId = "dm",
                  channelGroupId = "chats",
                  channelName = "Direct messages",
                  channelGroupName = "Chats",
               ),

               HistoryEntry(
                  "Notification B",
                  "",
                  ZonedDateTime.of(2026, 1, 17, 18, 27, 0, 0, ZoneId.of("Europe/Berlin")).toInstant(),
                  emptyList(),
               ),

               HistoryEntry(
                  "Notification A",
                  "Subtitle D",
                  ZonedDateTime.of(2026, 2, 5, 0, 30, 0, 0, ZoneId.of("Europe/Berlin")).toInstant(),
                  listOf("Rule C"),
                  null,
                  "Ongoing notification"
               ),
            ),
            FakeAndroidTimeProvider(
               currentTimezone = { ZoneId.of("Europe/Berlin") }
            ),
            createRule = { _, _, _ -> },
         )
      }
   }
}

@Preview
@Composable
internal fun HistoryEntryMenuPreview() {
   val entry = HistoryEntry(
      "Opsgenie",
      "P1 - DB down",
      ZonedDateTime.of(2026, 1, 10, 9, 30, 0, 0, ZoneId.of("Europe/Berlin")).toInstant(),
      packageName = "com.opsgenie",
      channelId = "high_now",
      channelGroupId = "high",
   )
   PreviewTheme {
      CompositionLocalProvider(LocalDateFormatter provides ComposeAndroidDateTimeFormatter(FakeAndroidDateTimeFormatter())) {
         HistoryScreenContent(
            listOf(entry),
            FakeAndroidTimeProvider(currentTimezone = { ZoneId.of("Europe/Berlin") }),
            createRule = { _, _, _ -> },
            initiallyOpenMenu = entry,
         )
      }
   }
}
