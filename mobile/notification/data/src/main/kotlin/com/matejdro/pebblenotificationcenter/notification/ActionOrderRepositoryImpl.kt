package com.matejdro.pebblenotificationcenter.notification

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.matejdro.pebblenotificationcenter.notification.model.Action
import com.matejdro.pebblenotificationcenter.rules.GlobalPreferenceKeys
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.set
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
class ActionOrderRepositoryImpl(
   private val context: Context,
   private val preferenceStore: DataStore<Preferences>,
) : ActionOrderRepository {
   // Insertion order is the default order
   private val builtInTitles = linkedMapOf(
      ID_DISMISS to R.string.dismiss,
      ID_SHOW_IMAGE to R.string.show_image,
      ID_OTHER to R.string.other_actions,
      ID_SNOOZE to R.string.snooze,
      ID_PAUSE_APP to R.string.pause_app,
      ID_SILENCE_APP to R.string.silence_app,
      ID_PAUSE_CONVERSATION to R.string.pause_conversation,
   )

   private var checkedForMigration: Boolean = false

   override fun getList(): Flow<List<ActionOrderEntry>> {
      return preferenceStore.data
         .onStart { migrateAndAddDefaults() }
         .map { prefs ->
            val disabled = prefs[GlobalPreferenceKeys.disabledActions]
            prefs[GlobalPreferenceKeys.actionOrder].filterNot { it.startsWith(APP_PREFIX) }.map { id ->
               val canDisable = canDisable(id)
               ActionOrderEntry(
                  id = id,
                  title = builtInTitles[id]?.let { context.getString(it) } ?: id.substringAfter(':'),
                  enabled = !canDisable || id !in disabled,
                  canDisable = canDisable,
               )
            }
         }
         .distinctUntilChanged()
   }

   private suspend fun migrateAndAddDefaults() {
      if (checkedForMigration) return

      preferenceStore.edit { prefs ->
         var list = prefs[GlobalPreferenceKeys.actionOrder]
         if (prefs[GlobalPreferenceKeys.actionOrderVersion] < ACTION_ORDER_VERSION_IDS) {
            val titleToId = OLD_ENGLISH_TITLES + currentTitles()
            list = list.map { titleToId[it] ?: "$APP_PREFIX$it" }.distinct()
            prefs[GlobalPreferenceKeys.actionOrderVersion] = ACTION_ORDER_VERSION_IDS
         }
         prefs[GlobalPreferenceKeys.actionOrder] = list + (builtInTitles.keys - list.toSet())
         // App actions can no longer be switched off
         prefs[GlobalPreferenceKeys.disabledActions] =
            prefs[GlobalPreferenceKeys.disabledActions].filterNot { it.startsWith(APP_PREFIX) }.toSet()
      }
      checkedForMigration = true
   }

   private fun currentTitles(): Map<String, String> {
      return builtInTitles.entries.associate { (id, title) -> context.getString(title) to id } +
         mapOf(
            context.getString(R.string.unpause_app) to ID_PAUSE_APP,
            context.getString(R.string.unpause_conversation) to ID_PAUSE_CONVERSATION,
         )
   }

   override suspend fun moveOrder(id: String, toIndex: Int) {
      migrateAndAddDefaults()
      preferenceStore.edit { prefs ->
         val order = prefs[GlobalPreferenceKeys.actionOrder] - id
         // toIndex counts listed rows only; hidden app: placeholders sit between them
         val target = order.filterNot { it.startsWith(APP_PREFIX) }.getOrNull(toIndex)
         val insertAt = if (target == null) order.size else order.indexOf(target)
         prefs[GlobalPreferenceKeys.actionOrder] = order.toMutableList().apply { add(insertAt, id) }
      }
   }

   override suspend fun setEnabled(id: String, enabled: Boolean) {
      preferenceStore.edit { prefs ->
         val disabled = prefs[GlobalPreferenceKeys.disabledActions]
         prefs[GlobalPreferenceKeys.disabledActions] = if (enabled) disabled - id else disabled + id
      }
   }

   override suspend fun sort(list: List<Action>): List<Action> {
      migrateAndAddDefaults()

      val ids = list.map { it.orderId() }
      var prefs = preferenceStore.data.first()
      if (ids.any { it !in prefs[GlobalPreferenceKeys.actionOrder] }) {
         prefs = preferenceStore.edit { mutablePrefs ->
            // The title migration can't tell Tasker tasks from app actions, so a task first comes back as app:<name>
            val existing = mutablePrefs[GlobalPreferenceKeys.actionOrder].map { id ->
               val asTask = TASKER_PREFIX + id.removePrefix(APP_PREFIX)
               if (id.startsWith(APP_PREFIX) && asTask in ids && asTask !in mutablePrefs[GlobalPreferenceKeys.actionOrder]) {
                  asTask
               } else {
                  id
               }
            }
            mutablePrefs[GlobalPreferenceKeys.actionOrder] = existing.toMutableList().apply {
               addAll(existing.indexOf(ID_OTHER) + 1, ids.distinct() - existing.toSet())
            }
         }
      }

      val order = prefs[GlobalPreferenceKeys.actionOrder]
      val disabled = prefs[GlobalPreferenceKeys.disabledActions]
      return list
         .filter { !canDisable(it.orderId()) || it.orderId() !in disabled }
         .sortedBy { order.indexOf(it.orderId()) }
   }

   private fun canDisable(id: String) = id != ID_DISMISS && id != ID_OTHER

   private fun Action.orderId(): String = when (this) {
      is Action.Dismiss -> ID_DISMISS
      is Action.Snooze -> ID_SNOOZE
      is Action.ShowImage -> ID_SHOW_IMAGE
      is Action.PauseApp -> ID_PAUSE_APP
      is Action.PauseConversation -> ID_PAUSE_CONVERSATION
      is Action.SilenceApp -> ID_SILENCE_APP
      is Action.TaskerTask -> "$TASKER_PREFIX$title"
      // One block at the marker, never disabled; the stable sort keeps the app's own order
      is Action.Native, is Action.Reply -> ID_OTHER
   }
}

private const val ID_DISMISS = "dismiss"
private const val ID_SHOW_IMAGE = "show_image"
private const val ID_OTHER = "other"
private const val ID_SNOOZE = "snooze"
private const val ID_PAUSE_APP = "pause_app"
private const val ID_SILENCE_APP = "silence_app"
private const val ID_PAUSE_CONVERSATION = "pause_conversation"
private const val TASKER_PREFIX = "tasker:"

// The title migration couldn't tell Tasker tasks from app actions. These entries are never listed or sorted on;
// they only keep a task's old position until the task is seen and claims it.
// shortcut: entries that were app actions stay forever, harmless; drop them if Tasker tasks become enumerable here.
private const val APP_PREFIX = "app:"

private const val ACTION_ORDER_VERSION_IDS = 1

// Titles stored before the switch to ids; the strings have since been renamed, so the current ones don't match.
private val OLD_ENGLISH_TITLES = mapOf(
   "Dismiss" to ID_DISMISS,
   "Show image" to ID_SHOW_IMAGE,
   "Other actions" to ID_OTHER,
   "Snooze" to ID_SNOOZE,
   "Pause app" to ID_PAUSE_APP,
   "Unpause app" to ID_PAUSE_APP,
   "Silence app" to ID_SILENCE_APP,
   "Pause convo" to ID_PAUSE_CONVERSATION,
   "Unpause convo" to ID_PAUSE_CONVERSATION,
)
