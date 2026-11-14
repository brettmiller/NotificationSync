@file:Suppress("MultipleEmitters", "TooManyFunctions")

package com.matejdro.pebblenotificationcenter.rules.ui.list

import android.graphics.drawable.Drawable
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import com.matejdro.pebblenotificationcenter.navigation.keys.RuleListScreenKey
import com.matejdro.pebblenotificationcenter.navigation.util.rememberNavigationPopup
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RuleMetadata
import com.matejdro.pebblenotificationcenter.rules.ui.R
import com.matejdro.pebblenotificationcenter.rules.ui.dialogs.NewFilterScreenKey
import com.matejdro.pebblenotificationcenter.ui.components.ProgressErrorSuccessScaffold
import com.matejdro.pebblenotificationcenter.ui.debugging.FullScreenPreviews
import com.matejdro.pebblenotificationcenter.ui.debugging.PreviewTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import si.inova.kotlinova.compose.flow.collectAsStateWithLifecycleAndBlinkingPrevention
import si.inova.kotlinova.core.outcome.Outcome
import si.inova.kotlinova.core.time.FakeAndroidTimeProvider
import si.inova.kotlinova.core.time.TimeProvider
import si.inova.kotlinova.navigation.navigator.Navigator
import si.inova.kotlinova.navigation.screens.InjectNavigationScreen
import si.inova.kotlinova.navigation.screens.Screen
import java.time.Instant
import java.time.format.FormatStyle
import com.matejdro.pebblenotificationcenter.sharedresources.R as sharedR

@InjectNavigationScreen
class RuleListScreen(
   private val viewModel: RuleListViewModel,
   private val timeProvider: TimeProvider,
   private val navigator: Navigator,
) : Screen<RuleListScreenKey>() {
   @Composable
   override fun Content(key: RuleListScreenKey) {
      val newFilterDialog = navigator.rememberNavigationPopup(
         navigationKey = { _: Unit, resultKey -> NewFilterScreenKey(resultKey) },
         onResult = { viewModel.addFilter(it.name, it.pattern, it.whitelist) },
      )
      val stateOutcome = viewModel.uiState.collectAsStateWithLifecycleAndBlinkingPrevention()
      val appDetailsOutcome by viewModel.appDetailsState.collectAsStateWithLifecycle()

      ProgressErrorSuccessScaffold(
         stateOutcome::value,
         errorProgressModifier = Modifier.safeDrawingPadding()
      ) { state ->
         RuleListScreenContent(
            state = state,
            appDetailsOutcome = appDetailsOutcome,
            timeProvider = timeProvider,
            setSort = viewModel::setSort,
            setFilter = viewModel::setFilter,
            setAllEnabled = viewModel::setAllEnabled,
            setAppEnabled = viewModel::setAppEnabled,
            openAppDetails = viewModel::openAppDetails,
            closeAppDetails = viewModel::closeAppDetails,
            setAppMasterSwitch = viewModel::setAppMasterSwitch,
            setGroupMasterSwitch = viewModel::setGroupMasterSwitch,
            setChannelMasterSwitch = viewModel::setChannelMasterSwitch,
            ruleActions = RuleActions(
               openAdvanced = viewModel::openAdvanced,
               addFilter = { newFilterDialog.trigger(Unit) },
               openRule = viewModel::openRule,
               deleteRule = viewModel::deleteRule,
            ),
         )
      }
   }
}

@Stable
private class RuleActions(
   val openAdvanced: () -> Unit,
   val addFilter: () -> Unit,
   val openRule: (Int) -> Unit,
   val deleteRule: (Int) -> Unit,
)

private val previewRuleActions = RuleActions({}, {}, {}, {})

@Composable
private fun RuleListScreenContent(
   state: RuleListState,
   appDetailsOutcome: Outcome<NotificationAppDetailsState>?,
   timeProvider: TimeProvider,
   setSort: (NotificationSort) -> Unit,
   setFilter: (NotificationFilter) -> Unit,
   setAllEnabled: (Boolean) -> Unit,
   setAppEnabled: (NotificationAppState, Boolean) -> Unit,
   openAppDetails: (NotificationAppState) -> Unit,
   closeAppDetails: () -> Unit,
   setAppMasterSwitch: (MasterSwitch) -> Unit,
   setGroupMasterSwitch: (NotificationChannelGroupState, MasterSwitch) -> Unit,
   setChannelMasterSwitch: (NotificationChannelRuleState, MasterSwitch) -> Unit,
   ruleActions: RuleActions,
) {
   if (appDetailsOutcome != null) {
      NotificationTypeListScreen(
         outcome = appDetailsOutcome,
         timeProvider = timeProvider,
         onBack = closeAppDetails,
         setAppMasterSwitch = setAppMasterSwitch,
         setGroupMasterSwitch = setGroupMasterSwitch,
         setChannelMasterSwitch = setChannelMasterSwitch,
         ruleActions = ruleActions,
      )
      return
   }

   var notifiedOnly by remember { mutableStateOf(true) }
   val filter = state.filter
   val sort = state.sort
   val visibleApps = remember(state.apps, notifiedOnly, filter, sort) {
      val notifiedApps = if (notifiedOnly) {
         state.apps.filter { it.lastNotification != null || it.ruleId != null }
      } else {
         state.apps
      }
      val filteredApps = when (filter) {
         NotificationFilter.All -> notifiedApps
         NotificationFilter.Enabled -> notifiedApps.filter { it.enabled }
         NotificationFilter.Disabled -> notifiedApps.filter { !it.enabled }
         NotificationFilter.Shown -> notifiedApps.filter { it.masterSwitch == MasterSwitch.SHOW }
         NotificationFilter.Silenced -> notifiedApps.filter { it.masterSwitch == MasterSwitch.MUTE }
         NotificationFilter.Hidden -> notifiedApps.filter { it.masterSwitch == MasterSwitch.HIDE }
      }
      when (sort) {
         NotificationSort.Recent -> filteredApps
         NotificationSort.NameAscending -> filteredApps.sortedBy { it.name.lowercase() }
         NotificationSort.NameDescending -> filteredApps.sortedByDescending { it.name.lowercase() }
      }
   }

   LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(
         top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding(),
         bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding() + 12.dp,
      ),
   ) {
      item {
         Column(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 8.dp)) {
            Text(
               text = stringResource(R.string.rules),
               style = MaterialTheme.typography.headlineLarge,
               modifier = Modifier.semantics { heading() },
            )
            Text(
               text = stringResource(R.string.showing_apps_count, visibleApps.size),
               color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
         }
      }

      item {
         Row(
            modifier = Modifier
               .fillMaxWidth()
               .horizontalScroll(rememberScrollState())
               .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
         ) {
            FilterChip(
               selected = notifiedOnly,
               onClick = { notifiedOnly = !notifiedOnly },
               label = { Text(stringResource(R.string.notified_only)) },
            )
            SortChip(
               selected = sort == NotificationSort.Recent,
               label = stringResource(R.string.sort_recent),
               onClick = { setSort(NotificationSort.Recent) },
            )
            SortChip(
               selected = sort == NotificationSort.NameAscending,
               label = stringResource(R.string.sort_name_ascending),
               onClick = { setSort(NotificationSort.NameAscending) },
            )
            SortChip(
               selected = sort == NotificationSort.NameDescending,
               label = stringResource(R.string.sort_name_descending),
               onClick = { setSort(NotificationSort.NameDescending) },
            )
            SortChip(
               selected = filter == NotificationFilter.All,
               label = stringResource(R.string.sort_all),
               onClick = { setFilter(NotificationFilter.All) },
            )
            SortChip(
               selected = filter == NotificationFilter.Enabled,
               label = stringResource(R.string.sort_enabled_first),
               onClick = { setFilter(NotificationFilter.Enabled) },
            )
            SortChip(
               selected = filter == NotificationFilter.Disabled,
               label = stringResource(R.string.sort_disabled_first),
               onClick = { setFilter(NotificationFilter.Disabled) },
            )
            SortChip(
               selected = filter == NotificationFilter.Shown,
               label = stringResource(R.string.sort_shown_first),
               onClick = { setFilter(NotificationFilter.Shown) },
            )
            SortChip(
               selected = filter == NotificationFilter.Silenced,
               label = stringResource(R.string.sort_silenced_first),
               onClick = { setFilter(NotificationFilter.Silenced) },
            )
            SortChip(
               selected = filter == NotificationFilter.Hidden,
               label = stringResource(R.string.sort_hidden_first),
               onClick = { setFilter(NotificationFilter.Hidden) },
            )
         }
      }

      item {
         ListItem(
            headlineContent = {
               Text(
                  text = stringResource(R.string.all_apps),
                  fontSize = 17.sp,
                  fontWeight = FontWeight.Medium,
               )
            },
            supportingContent = {
               Text(
                  text = ruleStatusText(state.defaultMasterSwitch),
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
               )
            },
            trailingContent = {
               Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  TextButton(onClick = { setAllEnabled(false) }) {
                     Text(stringResource(R.string.mute_all))
                  }
                  TextButton(onClick = { setAllEnabled(true) }) {
                     Text(stringResource(R.string.enable_all))
                  }
               }
            },
            shadowElevation = 0.dp,
         )
         HorizontalDivider()
      }

      items(
         items = visibleApps,
         key = { it.packageName },
      ) { app ->
         NotificationAppRow(
            app = app,
            timeProvider = timeProvider,
            onClick = { openAppDetails(app) },
            onEnabledChanged = { setAppEnabled(app, it) },
         )
      }

      if (state.otherRules.isNotEmpty()) {
         item {
            SectionHeader(
               title = stringResource(R.string.other_rules),
               subtitle = stringResource(R.string.other_rules_description),
            )
         }

         items(items = state.otherRules, key = { "rule-${it.id}" }) { rule ->
            EditableRuleRow(rule.id, rule.name, ruleActions)
         }
      }
   }
}

@Composable
private fun NotificationTypeListScreen(
   outcome: Outcome<NotificationAppDetailsState>,
   timeProvider: TimeProvider,
   onBack: () -> Unit,
   setAppMasterSwitch: (MasterSwitch) -> Unit,
   setGroupMasterSwitch: (NotificationChannelGroupState, MasterSwitch) -> Unit,
   setChannelMasterSwitch: (NotificationChannelRuleState, MasterSwitch) -> Unit,
   ruleActions: RuleActions,
) {
   BackHandler(onBack = onBack)

   LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(
         top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding(),
         bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding() + 12.dp,
      ),
   ) {
      item {
         Column(Modifier.padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 8.dp)) {
            TextButton(onClick = onBack) {
               Text(stringResource(R.string.back))
            }
         }
      }

      when (outcome) {
         is Outcome.Progress -> item {
            Box(
               modifier = Modifier
                  .fillMaxWidth()
                  .padding(32.dp),
               contentAlignment = Alignment.Center,
            ) {
               CircularProgressIndicator()
            }
         }

         is Outcome.Error -> item {
            Text(
               text = outcome.exception.localizedMessage ?: stringResource(R.string.generic_error),
               color = MaterialTheme.colorScheme.error,
               modifier = Modifier.padding(16.dp),
            )
         }

         is Outcome.Success -> appDetails(
            details = outcome.data,
            timeProvider = timeProvider,
            setAppMasterSwitch = setAppMasterSwitch,
            setGroupMasterSwitch = setGroupMasterSwitch,
            setChannelMasterSwitch = setChannelMasterSwitch,
            ruleActions = ruleActions,
         )
      }
   }
}

private fun LazyListScope.appDetails(
   details: NotificationAppDetailsState,
   timeProvider: TimeProvider,
   setAppMasterSwitch: (MasterSwitch) -> Unit,
   setGroupMasterSwitch: (NotificationChannelGroupState, MasterSwitch) -> Unit,
   setChannelMasterSwitch: (NotificationChannelRuleState, MasterSwitch) -> Unit,
   ruleActions: RuleActions,
) {
   item {
      AppDetailsHeader(details)
   }

   item {
      RuleControlRow(
         title = stringResource(R.string.all_notifications),
         subtitle = if (details.appWide.explicit) {
            stringResource(R.string.direct_setting)
         } else {
            stringResource(R.string.using_default_setting)
         },
         masterSwitch = details.appWide.masterSwitch,
         onMasterSwitch = setAppMasterSwitch,
      )
   }

   if (details.groups.isEmpty()) {
      item {
         Text(
            text = stringResource(R.string.no_notification_types),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
         )
      }
   }

   for (group in details.groups) {
      item(key = "group-${group.id}") {
         ChannelGroupHeader(group, onMasterSwitch = { setGroupMasterSwitch(group, it) })
      }

      items(
         items = group.channels,
         key = { "channel-${it.id}" },
      ) { channel ->
         RuleControlRow(
            title = channel.title,
            subtitle = channelSubtitle(channel, group, timeProvider),
            masterSwitch = channel.masterSwitch,
            onMasterSwitch = { setChannelMasterSwitch(channel, it) },
         )
      }
   }

   appRuleActions(details, ruleActions)
}

private fun LazyListScope.appRuleActions(details: NotificationAppDetailsState, ruleActions: RuleActions) {
   if (details.filters.isNotEmpty()) {
      item {
         SectionHeader(title = stringResource(R.string.filters), subtitle = null)
      }
      items(items = details.filters, key = { "filter-${it.id}" }) { filter ->
         EditableRuleRow(filter.id, filter.name, ruleActions)
      }
   }

   item {
      ActionRow(
         title = stringResource(R.string.add_filter),
         subtitle = stringResource(R.string.add_filter_description),
         onClick = ruleActions.addFilter,
      )
   }

   item {
      ActionRow(
         title = stringResource(R.string.advanced_app_rule),
         subtitle = stringResource(R.string.advanced_app_rule_description),
         onClick = ruleActions.openAdvanced,
      )
   }
}

@Composable
private fun SectionHeader(title: String, subtitle: String?) {
   Column(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 8.dp)) {
      Text(
         text = title,
         style = MaterialTheme.typography.titleMedium,
         color = MaterialTheme.colorScheme.primary,
         modifier = Modifier.semantics { heading() },
      )
      if (subtitle != null) {
         Text(text = subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
   }
   HorizontalDivider()
}

@Composable
private fun ActionRow(title: String, subtitle: String, onClick: () -> Unit) {
   ListItem(
      headlineContent = { Text(title) },
      supportingContent = { Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant) },
      shadowElevation = 0.dp,
      modifier = Modifier.clickable(onClick = onClick),
   )
   HorizontalDivider()
}

@Composable
private fun EditableRuleRow(id: Int, name: String, ruleActions: RuleActions) {
   var confirmDelete by remember { mutableStateOf(false) }
   if (confirmDelete) {
      AlertDialog(
         title = { Text(stringResource(R.string.delete_rule)) },
         text = { Text(stringResource(R.string.delete_confirmation_text, name)) },
         onDismissRequest = { confirmDelete = false },
         confirmButton = {
            TextButton(onClick = {
               confirmDelete = false
               ruleActions.deleteRule(id)
            }) {
               Text(stringResource(R.string.delete_rule))
            }
         },
         dismissButton = {
            TextButton(onClick = { confirmDelete = false }) {
               Text(stringResource(sharedR.string.cancel))
            }
         },
      )
   }

   ListItem(
      headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
      trailingContent = {
         IconButton(onClick = { confirmDelete = true }) {
            Icon(
               painterResource(sharedR.drawable.ic_delete),
               contentDescription = stringResource(R.string.delete_rule_named, name),
            )
         }
      },
      shadowElevation = 0.dp,
      modifier = Modifier.clickable(
         onClickLabel = stringResource(R.string.edit_rule_named, name),
         onClick = { ruleActions.openRule(id) },
      ),
   )
   HorizontalDivider()
}

@Composable
private fun AppDetailsHeader(details: NotificationAppDetailsState) {
   ListItem(
      leadingContent = {
         AppIcon(
            packageName = details.packageName,
            modifier = Modifier
               .size(46.dp)
               .clip(RoundedCornerShape(10.dp))
               .background(MaterialTheme.colorScheme.surfaceVariant),
         )
      },
      headlineContent = {
         Text(
            text = details.appName,
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
         )
      },
      supportingContent = {
         Text(stringResource(R.string.notification_types))
      },
      shadowElevation = 0.dp,
   )
   HorizontalDivider()
}

@Composable
private fun ChannelGroupHeader(
   group: NotificationChannelGroupState,
   onMasterSwitch: (MasterSwitch) -> Unit,
) {
   val title = group.title ?: stringResource(R.string.other_channels)
   Column(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 8.dp)) {
      Text(
         text = title,
         style = MaterialTheme.typography.titleMedium,
         color = MaterialTheme.colorScheme.primary,
         modifier = Modifier.semantics { heading() },
      )
      if (group.id != null) {
         Text(
            text = when {
               group.mixed -> stringResource(R.string.group_setting_mixed)
               group.explicit -> stringResource(R.string.direct_setting)
               else -> stringResource(R.string.using_app_setting)
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
         )
         MasterSwitchChips(title, group.masterSwitch, onMasterSwitch)
      }
   }
   HorizontalDivider()
}

@Composable
private fun channelSubtitle(
   channel: NotificationChannelRuleState,
   group: NotificationChannelGroupState,
   timeProvider: TimeProvider,
): String {
   val setting = when {
      channel.explicit -> stringResource(R.string.direct_setting)
      group.explicit -> stringResource(R.string.using_group_setting)
      else -> stringResource(R.string.using_app_setting)
   }
   val lastNotification = channel.lastNotificationTime?.let { time ->
      val age = DateUtils.getRelativeTimeSpanString(
         time.toEpochMilli(),
         timeProvider.currentTimeMillis(),
         DateUtils.MINUTE_IN_MILLIS,
      )
      listOfNotNull(channel.lastNotificationTitle, age).joinToString(" · ")
   }
   return listOfNotNull(
      setting,
      stringResource(R.string.channel_removed).takeIf { channel.removed },
      channel.description,
      lastNotification,
   ).joinToString("\n")
}

@Composable
private fun RuleControlRow(
   title: String,
   subtitle: String,
   masterSwitch: MasterSwitch,
   onMasterSwitch: (MasterSwitch) -> Unit,
) {
   ListItem(
      headlineContent = {
         Text(
            text = title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
         )
      },
      supportingContent = {
         Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
               text = subtitle,
               color = MaterialTheme.colorScheme.onSurfaceVariant,
               maxLines = 4,
               overflow = TextOverflow.Ellipsis,
            )
            MasterSwitchChips(title, masterSwitch, onMasterSwitch)
         }
      },
      shadowElevation = 0.dp,
   )
   HorizontalDivider()
}

@Composable
private fun MasterSwitchChips(
   name: String,
   masterSwitch: MasterSwitch,
   onMasterSwitch: (MasterSwitch) -> Unit,
) {
   Row(
      modifier = Modifier.horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
   ) {
      MasterSwitchChip(
         selected = masterSwitch == MasterSwitch.SHOW,
         label = stringResource(R.string.shown),
         name = name,
         onClick = { onMasterSwitch(MasterSwitch.SHOW) },
      )
      MasterSwitchChip(
         selected = masterSwitch == MasterSwitch.MUTE,
         label = stringResource(R.string.silenced),
         name = name,
         onClick = { onMasterSwitch(MasterSwitch.MUTE) },
      )
      MasterSwitchChip(
         selected = masterSwitch == MasterSwitch.HIDE,
         label = stringResource(R.string.hidden),
         name = name,
         onClick = { onMasterSwitch(MasterSwitch.HIDE) },
      )
   }
}

@Composable
private fun MasterSwitchChip(
   selected: Boolean,
   label: String,
   name: String,
   onClick: () -> Unit,
) {
   // Many rows share the same three chips; naming the row lets a screen reader tell them apart.
   FilterChip(
      selected = selected,
      onClick = onClick,
      label = { Text(label) },
      modifier = Modifier.semantics { contentDescription = "$label: $name" },
   )
}

@Composable
private fun SortChip(
   selected: Boolean,
   label: String,
   onClick: () -> Unit,
) {
   FilterChip(
      selected = selected,
      onClick = onClick,
      label = { Text(label) },
   )
}

@Composable
private fun NotificationAppRow(
   app: NotificationAppState,
   timeProvider: TimeProvider,
   onClick: () -> Unit,
   onEnabledChanged: (Boolean) -> Unit,
) {
   val lastSeen = app.lastNotification?.let { lastNotification ->
      val localDateTime = lastNotification.atZone(timeProvider.systemDefaultZoneId()).toLocalDateTime()
      java.time.format.DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).format(localDateTime)
   } ?: stringResource(R.string.never_seen)
   val status = ruleStatusText(app.masterSwitch)

   ListItem(
      leadingContent = {
         AppIcon(
            packageName = app.packageName,
            modifier = Modifier
               .size(42.dp)
               .clip(RoundedCornerShape(10.dp))
               .background(MaterialTheme.colorScheme.surfaceVariant),
         )
      },
      headlineContent = {
         Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
               text = app.name,
               fontSize = 17.sp,
               modifier = Modifier.weight(1f, fill = false),
               maxLines = 1,
               overflow = TextOverflow.Ellipsis,
            )
            if (app.notificationCount > 0) {
               Badge(modifier = Modifier.padding(horizontal = 7.dp)) {
                  Text(app.notificationCount.toString())
               }
            }
         }
      },
      supportingContent = {
         Text(
            text = "$status - $lastSeen",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontSize = 12.sp,
         )
      },
      trailingContent = {
         Switch(
            checked = app.enabled,
            onCheckedChange = onEnabledChanged,
         )
      },
      shadowElevation = 0.dp,
      modifier = Modifier.clickable(onClick = onClick),
   )
   HorizontalDivider()
}

@Composable
private fun AppIcon(packageName: String?, modifier: Modifier = Modifier) {
   if (LocalInspectionMode.current) {
      Box(modifier.background(Color.Red))
      return
   }

   if (packageName == null) {
      Box(modifier)
      return
   }

   var icon by remember(packageName) { mutableStateOf<Drawable?>(null) }
   val context = LocalContext.current

   LaunchedEffect(packageName, context) {
      icon = withContext(Dispatchers.Default) {
         runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
      }
   }

   val drawable = icon
   if (drawable == null) {
      Box(modifier)
   } else {
      Image(
         painter = rememberDrawablePainter(drawable),
         contentDescription = null,
         modifier = modifier.padding(4.dp),
      )
   }
}

@Composable
private fun ruleStatusText(masterSwitch: MasterSwitch): String {
   return when (masterSwitch) {
      MasterSwitch.SHOW -> stringResource(R.string.shown)
      MasterSwitch.MUTE -> stringResource(R.string.silenced)
      MasterSwitch.HIDE -> stringResource(R.string.hidden)
   }
}

// Not registered with Showkase, so the screenshot tests need no new reference images.
@FullScreenPreviews
@Composable
internal fun RuleListScreenPreview() {
   PreviewTheme {
      RuleListScreenContent(
         state = RuleListState(
            apps = listOf(
               previewApp("com.opsgenie", "Opsgenie", MasterSwitch.SHOW, lastNotification = 2_000L),
               previewApp("com.chat", "Chat", MasterSwitch.MUTE, lastNotification = 1_000L),
               previewApp("com.bank", "Bank", MasterSwitch.HIDE, lastNotification = null),
            ),
            defaultEnabled = true,
            defaultMasterSwitch = MasterSwitch.SHOW,
            otherRules = listOf(RuleMetadata(7, "Copy of Default Settings")),
         ),
         appDetailsOutcome = null,
         timeProvider = FakeAndroidTimeProvider(),
         setSort = {},
         setFilter = {},
         setAllEnabled = {},
         setAppEnabled = { _, _ -> },
         openAppDetails = {},
         closeAppDetails = {},
         setAppMasterSwitch = {},
         setGroupMasterSwitch = { _, _ -> },
         setChannelMasterSwitch = { _, _ -> },
         ruleActions = previewRuleActions,
      )
   }
}

@FullScreenPreviews
@Composable
internal fun RuleListAppSheetPreview() {
   val high = listOf(
      previewChannel("high_now", "Immediately", MasterSwitch.SHOW, explicit = true, lastNotification = "P1 - DB down"),
      previewChannel("high_later", "2 minutes later", MasterSwitch.MUTE),
   )
   PreviewTheme {
      RuleListScreenContent(
         state = RuleListState(emptyList(), defaultEnabled = true, defaultMasterSwitch = MasterSwitch.SHOW),
         appDetailsOutcome = Outcome.Success(
            NotificationAppDetailsState(
               packageName = "com.opsgenie",
               appName = "Opsgenie",
               appWide = NotificationAppWideRuleState(MasterSwitch.SHOW, explicit = false),
               groups = listOf(
                  NotificationChannelGroupState("high", "High priority", MasterSwitch.MUTE, true, true, high),
                  NotificationChannelGroupState(
                     id = "low",
                     title = "Low priority",
                     masterSwitch = MasterSwitch.SHOW,
                     explicit = false,
                     mixed = false,
                     channels = listOf(previewChannel("low_now", "Immediately", MasterSwitch.SHOW)),
                  ),
                  NotificationChannelGroupState(
                     id = null,
                     title = null,
                     masterSwitch = MasterSwitch.SHOW,
                     explicit = false,
                     mixed = false,
                     channels = listOf(
                        previewChannel("old", "old", MasterSwitch.HIDE, explicit = true, removed = true),
                     ),
                  ),
               ),
               filters = listOf(AppFilterState(5, "Opsgenie: promo")),
            )
         ),
         timeProvider = FakeAndroidTimeProvider(),
         setSort = {},
         setFilter = {},
         setAllEnabled = {},
         setAppEnabled = { _, _ -> },
         openAppDetails = {},
         closeAppDetails = {},
         setAppMasterSwitch = {},
         setGroupMasterSwitch = { _, _ -> },
         setChannelMasterSwitch = { _, _ -> },
         ruleActions = previewRuleActions,
      )
   }
}

private const val PREVIEW_AGE_SECONDS = 7_200L

private fun previewApp(packageName: String, name: String, masterSwitch: MasterSwitch, lastNotification: Long?) =
   NotificationAppState(
      packageName = packageName,
      name = name,
      notificationCount = 3,
      lastNotification = lastNotification?.let { Instant.ofEpochMilli(it) },
      enabled = masterSwitch == MasterSwitch.SHOW,
      masterSwitch = masterSwitch,
      ruleId = null,
   )

private fun previewChannel(
   id: String,
   title: String,
   masterSwitch: MasterSwitch,
   explicit: Boolean = false,
   removed: Boolean = false,
   lastNotification: String? = null,
) = NotificationChannelRuleState(
   id = id,
   title = title,
   description = "What this channel is for".takeIf { !removed },
   masterSwitch = masterSwitch,
   explicit = explicit,
   removed = removed,
   lastNotificationTitle = lastNotification,
   lastNotificationTime = lastNotification?.let { Instant.now().minusSeconds(PREVIEW_AGE_SECONDS) },
)
