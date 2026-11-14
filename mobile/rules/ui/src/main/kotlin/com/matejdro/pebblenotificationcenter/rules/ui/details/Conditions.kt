package com.matejdro.pebblenotificationcenter.rules.ui.details

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.emptyPreferences
import com.airbnb.android.showkase.annotation.ShowkaseComposable
import com.matejdro.pebblenotificationcenter.rules.RULE_ID_DEFAULT_SETTINGS
import com.matejdro.pebblenotificationcenter.rules.RuleMetadata
import com.matejdro.pebblenotificationcenter.rules.ui.R
import com.matejdro.pebblenotificationcenter.ui.debugging.PreviewTheme

@Composable
internal fun ColumnScope.Conditions(
   state: RuleDetailsScreenState,
   changeTargetApp: () -> Unit,
   changeRegex: (index: Int, whitelist: Boolean) -> Unit,
   addRegex: (whitelist: Boolean) -> Unit,
) {
   Text(
      stringResource(R.string.conditions),
      style = MaterialTheme.typography.headlineMedium,
      modifier = Modifier
         .padding(16.dp)
         .semantics { heading() }
   )

   if (state.targetAppName == null && state.whitelistRegexes.isEmpty() && state.blacklistRegexes.isEmpty()) {
      Text(stringResource(R.string.no_conditions), modifier = Modifier.padding(horizontal = 16.dp))
   } else {
      Text(
         stringResource(R.string.conditions_header),
         modifier = Modifier.padding(horizontal = 16.dp)
      )

      if (state.targetAppName != null) {
         val appText = buildAnnotatedString {
            append(stringResource(R.string.app_condition_prefix))
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
               append(state.targetAppName)
            }
         }
         Text(
            appText,
            modifier = Modifier
               .padding(horizontal = 12.dp)
               .clickable(enabled = !state.appLocked, onClick = changeTargetApp)
               .padding(4.dp)
         )

         val groups = state.targetChannelGroupNames
         if (groups.isNotEmpty()) {
            // Read-only: groups are set from the app's notification types on the Rules tab.
            Text(
               buildAnnotatedString {
                  append(stringResource(R.string.channel_group_condition_prefix))
                  withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                     append(groups.joinToString(", "))
                  }
               },
               modifier = Modifier
                  .padding(horizontal = 12.dp)
                  .padding(4.dp)
            )
         }

         val channels = state.targetChannelNames
         if (channels.isNotEmpty()) {
            val channelsText = buildAnnotatedString {
               if (channels.size == 1) {
                  append(stringResource(R.string.single_channel_condition_prefix))
               } else {
                  append(stringResource(R.string.multi_channel_condition_prefix))
               }

               channels.forEachIndexed { index, channel ->
                  withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                     append(channel)
                  }

                  if (index != channels.lastIndex) {
                     append(", ")
                  }
               }
            }
            Text(
               channelsText,
               modifier = Modifier
                  .padding(horizontal = 12.dp)
                  .clickable(enabled = !state.appLocked, onClick = changeTargetApp)
                  .padding(4.dp)
            )
         }
      }

      state.whitelistRegexes.forEachIndexed { index, regex ->
         val regexText = buildAnnotatedString {
            append(stringResource(R.string.whitelist_regex_condition_prefix))
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
               append(regex)
            }
         }

         Text(
            regexText,
            Modifier
               .padding(horizontal = 12.dp)
               .clickable(onClick = { changeRegex(index, true) })
               .padding(4.dp)
         )
      }

      state.blacklistRegexes.forEachIndexed { index, regex ->
         val regexText = buildAnnotatedString {
            append(stringResource(R.string.blacklist_regex_condition_prefix))
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
               append(regex)
            }
         }

         Text(
            regexText,
            Modifier
               .padding(horizontal = 12.dp)
               .clickable(onClick = { changeRegex(index, false) })
               .padding(4.dp)
         )
      }
   }

   ConditionButtons(state, changeTargetApp, addRegex)
}

@Composable
private fun ConditionButtons(
   state: RuleDetailsScreenState,
   changeTargetApp: () -> Unit,
   addRegex: (whitelist: Boolean) -> Unit,
) {
   Column {
      if (state.filter && state.whitelistRegexes.isEmpty() && state.blacklistRegexes.isEmpty()) {
         Text(
            stringResource(R.string.filter_needs_regex),
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 8.dp, start = 16.dp, end = 16.dp),
         )
      }

      if (state.ruleMetadata.id != RULE_ID_DEFAULT_SETTINGS && (!state.appLocked || state.filter)) {
         FlowRow(
            Modifier.padding(top = 16.dp, start = 16.dp, end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
         ) {
            if (!state.appLocked) {
               Button(onClick = changeTargetApp) { Text(stringResource(R.string.change_target_app)) }
            }
            Button(onClick = { addRegex(true) }) { Text("Add whitelist regex") }
            Button(onClick = { addRegex(false) }) { Text("Add blacklist regex") }
         }
      }
   }
}

@Preview
@ShowkaseComposable(group = "test")
@Composable
internal fun ConditionsWithTargetAppPreview() {
   PreviewTheme {
      Column {
         Conditions(
            state = RuleDetailsScreenState(
               ruleMetadata = RuleMetadata(2, "Test Rule"),
               preferences = emptyPreferences(),
               targetAppName = "My super app",
               targetChannelNames = emptyList()
            ),
            {},
            { _, _ -> },
            {},
         )
      }
   }
}

@Preview
@ShowkaseComposable(group = "test")
@Composable
internal fun ConditionsWithTargetAppAndChannelsPreview() {
   PreviewTheme {
      Column {
         Conditions(
            state = RuleDetailsScreenState(
               ruleMetadata = RuleMetadata(2, "Test Rule"),
               preferences = emptyPreferences(),
               targetAppName = "My super app",
               targetChannelNames = listOf("Channel 1", "Channel 2", "Channel 3")
            ),
            {},
            { _, _ -> },
            {},
         )
      }
   }
}

@Preview
@ShowkaseComposable(group = "test")
@Composable
internal fun ConditionsWithRegexPreview() {
   PreviewTheme {
      Column {
         Conditions(
            state = RuleDetailsScreenState(
               ruleMetadata = RuleMetadata(2, "Test Rule"),
               preferences = emptyPreferences(),
               blacklistRegexes = listOf("c+d")
            ),
            {},
            { _, _ -> },
            {},
         )
      }
   }
}

@Preview
@ShowkaseComposable(group = "test")
@Composable
internal fun ConditionsWithTargetAppAndRegexesPreview() {
   PreviewTheme {
      Column {
         Conditions(
            state = RuleDetailsScreenState(
               ruleMetadata = RuleMetadata(2, "Test Rule"),
               preferences = emptyPreferences(),
               targetAppName = "My super app",
               targetChannelNames = listOf("Channel 1", "Channel 2", "Channel 3"),
               whitelistRegexes = listOf("a.*b", "^aa.bb$"),
               blacklistRegexes = listOf("c+d")
            ),
            {},
            { _, _ -> },
            {},
         )
      }
   }
}

// Not registered with Showkase, so the screenshot tests need no new reference images.
@Preview
@Composable
internal fun ConditionsLockedAppFilterPreview() {
   PreviewTheme {
      Column {
         Conditions(
            state = RuleDetailsScreenState(
               ruleMetadata = RuleMetadata(3, "Opsgenie: filter"),
               preferences = emptyPreferences(),
               targetAppName = "Opsgenie",
               appLocked = true,
               filter = true,
            ),
            {},
            { _, _ -> },
            {},
         )
      }
   }
}
