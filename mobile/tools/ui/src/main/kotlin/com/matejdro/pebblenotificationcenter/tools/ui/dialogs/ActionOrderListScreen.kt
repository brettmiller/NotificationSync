package com.matejdro.pebblenotificationcenter.tools.ui.dialogs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.airbnb.android.showkase.annotation.ShowkaseComposable
import com.matejdro.pebblenotificationcenter.navigation.keys.ActionOrderListScreenKey
import com.matejdro.pebblenotificationcenter.notification.ActionOrderEntry
import com.matejdro.pebblenotificationcenter.notification.ActionOrderRepository
import com.matejdro.pebblenotificationcenter.tools.ui.R
import com.matejdro.pebblenotificationcenter.ui.components.AlertDialogInnerContent
import com.matejdro.pebblenotificationcenter.ui.debugging.FullScreenPreviews
import com.matejdro.pebblenotificationcenter.ui.debugging.PreviewTheme
import com.matejdro.pebblenotificationcenter.ui.lists.ReorderableListContainer
import kotlinx.coroutines.launch
import si.inova.kotlinova.navigation.instructions.goBack
import si.inova.kotlinova.navigation.navigator.Navigator
import si.inova.kotlinova.navigation.screens.InjectNavigationScreen
import si.inova.kotlinova.navigation.screens.Screen
import com.matejdro.pebblenotificationcenter.sharedresources.R as sharedR

@InjectNavigationScreen
class ActionOrderListScreen(
   private val navigator: Navigator,
   private val actionOrderRepository: ActionOrderRepository,
) : Screen<ActionOrderListScreenKey>() {
   @Composable
   override fun Content(key: ActionOrderListScreenKey) {
      val list = actionOrderRepository.getList().collectAsState(initial = emptyList()).value

      val scope = rememberCoroutineScope()
      ActionOrderListScreenContent(
         list,
         dismiss = { navigator.goBack() },
         move = { value, to ->
            scope.launch {
               actionOrderRepository.moveOrder(value, to)
            }
         },
         setEnabled = { id, enabled ->
            scope.launch {
               actionOrderRepository.setEnabled(id, enabled)
            }
         },
      )
   }
}

@Composable
private fun ActionOrderListScreenContent(
   list: List<ActionOrderEntry>,
   dismiss: () -> Unit,
   move: (id: String, to: Int) -> Unit,
   setEnabled: (id: String, enabled: Boolean) -> Unit,
) {
   AlertDialogInnerContent(
      title = {
         Text(text = stringResource(sharedR.string.setting_action_order))
      },
      confirmButton = {
         TextButton(
            onClick = {
               dismiss()
            },
         ) {
            Text(stringResource(sharedR.string.ok))
         }
      },
      content = {
         val listState = rememberLazyListState()
         ReorderableListContainer(list, listState) { shownList ->

            LazyColumn(
               Modifier
                  .fillMaxWidth(),
               state = listState,
            ) {
               item(key = 1) {
                  // If user attempts to drag the first item, Lazy List will attempt to scroll down to keep
                  // the list scroll position the same (first item at the same position on the screen)
                  // To counteract that, we add a dummy first item to the start of the list, so the list
                  // hooks on that item instead of on the ordered item

                  Spacer(
                     Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                  )
               }

               items(shownList, key = { it.id }) { entry ->
                  ReorderableListItem(
                     entry.id,
                     entry,
                     move,
                     popupBackground = MaterialTheme.colorScheme.surfaceContainerHigh
                  ) { modifier, _ ->
                     ActionRow(entry, setEnabled, modifier)
                  }
               }
            }
         }
      },
   )
}

@Composable
private fun ActionRow(
   entry: ActionOrderEntry,
   setEnabled: (id: String, enabled: Boolean) -> Unit,
   modifier: Modifier = Modifier,
   showDragHandle: Boolean = true,
) {
   if (entry.members.isNotEmpty()) {
      // A fixed group: it moves as one, its actions are only switched on and off
      Column(modifier) {
         ActionRow(entry.copy(members = emptyList()), setEnabled)
         for (member in entry.members) {
            ActionRow(member, setEnabled, Modifier.padding(start = 16.dp), showDragHandle = false)
         }
      }
      return
   }

   Row(
      modifier
         .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
         .fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
   ) {
      Column(Modifier.weight(1f)) {
         Text(entry.title)

         val description = when (entry.id) {
            "pause_app" -> stringResource(R.string.action_pause_app_description)
            "pause_conversation" -> stringResource(R.string.action_pause_conversation_description)
            "other" -> stringResource(R.string.action_other_description)
            else -> null
         }
         if (description != null) {
            Text(
               description,
               style = MaterialTheme.typography.bodySmall,
               color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
         }
      }

      if (entry.canDisable) {
         Switch(
            checked = entry.enabled,
            onCheckedChange = { setEnabled(entry.id, it) },
            modifier = Modifier.semantics { contentDescription = entry.title },
         )
      }

      if (showDragHandle) {
         Icon(
            painterResource(R.drawable.drag_handle),
            contentDescription = stringResource(R.string.action_drag_handle, entry.title),
            modifier = Modifier.padding(start = 8.dp),
         )
      } else {
         // Keeps the switches lined up with the rows that have a handle
         Spacer(Modifier.padding(start = 8.dp).size(24.dp))
      }
   }
}

@ShowkaseComposable(group = "test")
@Composable
@FullScreenPreviews
internal fun ActionOrderListScreenPreview() {
   PreviewTheme {
      Box {
         ActionOrderListScreenContent(
            listOf(
               ActionOrderEntry("dismiss", "Dismiss", enabled = true, canDisable = false),
               ActionOrderEntry("other", "Apps' own actions (Reply, Archive…) go here", enabled = true, canDisable = false),
               ActionOrderEntry(
                  "mute_menu",
                  "Mute & hide",
                  enabled = true,
                  canDisable = false,
                  members = listOf(
                     ActionOrderEntry("pause_app", "Mute app for now", enabled = true, canDisable = true),
                     ActionOrderEntry("mute_channel", "Mute channel", enabled = true, canDisable = true),
                     ActionOrderEntry("silence_app", "Always mute app", enabled = false, canDisable = true),
                  ),
               ),
            ),
            { },
            { _, _ -> },
            { _, _ -> },
         )
      }
   }
}
