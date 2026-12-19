package com.matejdro.pebblenotificationcenter.notification

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.matejdro.pebblenotificationcenter.notification.model.Action
import com.matejdro.pebblenotificationcenter.notification.model.MUTE_MENU_ORDER
import com.matejdro.pebblenotificationcenter.notification.model.isInMuteMenu
import com.matejdro.pebblenotificationcenter.rules.GlobalPreferenceKeys
import com.matejdro.pebblenotificationcenter.rules.RULE_ID_DEFAULT_SETTINGS
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.RulesRepository
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.set
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import dispatch.core.DefaultCoroutineScope
import dispatch.core.DispatcherProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import kotlin.coroutines.EmptyCoroutineContext

@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
class ActionOrderRepositoryImpl(
   private val context: Context,
   private val preferenceStore: DataStore<Preferences>,
   private val rulesRepository: RulesRepository,
   private val defaultScope: DefaultCoroutineScope,
) : ActionOrderRepository {
   // Insertion order is the default order
   private val builtInTitles = linkedMapOf(
      ID_DISMISS to R.string.dismiss,
      ID_DISMISS_FROM_WATCH to R.string.dismiss_from_watch,
      ID_SHOW_IMAGE to R.string.show_image,
      ID_OTHER to R.string.other_actions,
      ID_SNOOZE to R.string.snooze,
      ID_MUTE_MENU to R.string.mute_menu,
   )

   // Shown and sent in this fixed order inside the "Mute & hide" entry; each can still be switched off
   private val muteMenuTitles = linkedMapOf(
      ID_PAUSE_APP to R.string.pause_app,
      ID_PAUSE_CONVERSATION to R.string.pause_conversation,
      ID_MUTE_CHANNEL to R.string.mute_channel,
      ID_HIDE_CHANNEL to R.string.hide_channel,
      ID_HIDE_APP to R.string.hide_app,
      ID_SILENCE_APP to R.string.silence_app,
   )

   private var checkedForMigration: Boolean = false

   override fun getList(): Flow<List<ActionOrderEntry>> {
      return preferenceStore.data
         .onStart { migrateAndAddDefaults() }
         .map { prefs ->
            val disabled = prefs[GlobalPreferenceKeys.disabledActions]
            prefs[GlobalPreferenceKeys.actionOrder].map { id ->
               val canDisable = canDisable(id)
               ActionOrderEntry(
                  id = id,
                  title = builtInTitles[id]?.let { context.getString(it) } ?: id.substringAfter(':'),
                  enabled = !canDisable || id !in disabled,
                  canDisable = canDisable,
                  members = if (id == ID_MUTE_MENU) {
                     muteMenuTitles.map { (memberId, title) ->
                        ActionOrderEntry(memberId, context.getString(title), memberId !in disabled, canDisable = true)
                     }
                  } else {
                     emptyList()
                  },
               )
            }
         }
         .distinctUntilChanged()
   }

   private suspend fun migrateAndAddDefaults() {
      if (checkedForMigration) return

      // Rules are read outside the edit so the order store isn't held while other stores are queried
      val needsAppCleanup = preferenceStore.data.first()[GlobalPreferenceKeys.actionOrderVersion] < ACTION_ORDER_VERSION_NO_APP
      val taskNames = if (needsAppCleanup) configuredTaskerTasks() else emptySet()

      preferenceStore.edit { prefs ->
         var list = prefs[GlobalPreferenceKeys.actionOrder]
         val version = prefs[GlobalPreferenceKeys.actionOrderVersion]
         if (version < ACTION_ORDER_VERSION_IDS) {
            val titleToId = OLD_ENGLISH_TITLES + currentTitles()
            list = list.map { titleToId[it] ?: "$APP_PREFIX$it" }.distinct()
         }
         if (version < ACTION_ORDER_VERSION_NO_APP) {
            // The title migration couldn't tell Tasker tasks from app actions; only configured tasks are kept
            fun resolve(id: String): String? {
               if (!id.startsWith(APP_PREFIX)) return id
               val name = id.removePrefix(APP_PREFIX)
               return if (name in taskNames) "$TASKER_PREFIX$name" else null
            }
            list = list.mapNotNull(::resolve).distinct()
            prefs[GlobalPreferenceKeys.disabledActions] =
               prefs[GlobalPreferenceKeys.disabledActions].mapNotNull(::resolve).toSet()
            prefs[GlobalPreferenceKeys.actionOrderVersion] = ACTION_ORDER_VERSION_NO_APP
         }
         if (version < ACTION_ORDER_VERSION_MUTE_MENU) {
            list = list.withMuteActionsGrouped()
            prefs[GlobalPreferenceKeys.actionOrderVersion] = ACTION_ORDER_VERSION_MUTE_MENU
         }
         val missing = builtInTitles.keys - list.toSet()
         list = list + (missing - ID_DISMISS_FROM_WATCH)
         if (ID_DISMISS_FROM_WATCH in missing) {
            // Added after the id switch: existing orders get it next to Dismiss, not at the end.
            list = list.toMutableList().apply { add(indexOf(ID_DISMISS) + 1, ID_DISMISS_FROM_WATCH) }
         }
         prefs[GlobalPreferenceKeys.actionOrder] = list
      }
      checkedForMigration = true
   }

   // The mute actions became one entry, where the first of them was
   private fun List<String>.withMuteActionsGrouped(): List<String> {
      val first = indexOfFirst { it in muteMenuTitles }
      if (first < 0) return this
      return filterNot { it in muteMenuTitles }.toMutableList().apply { add(first, ID_MUTE_MENU) }
   }

   // The rules store needs the app's dispatchers in context, and the Actions screen collects from plain UI scope
   private suspend fun configuredTaskerTasks(): Set<String> = withContext(
      defaultScope.coroutineContext[DispatcherProvider] ?: EmptyCoroutineContext
   ) {
      val ruleIds = rulesRepository.getAll().first().data.orEmpty().map { it.id } + RULE_ID_DEFAULT_SETTINGS
      ruleIds.distinct().flatMap { rulesRepository.getRulePreferences(it).first()[RuleOption.taskerTaskActions] }.toSet()
   }

   private fun currentTitles(): Map<String, String> {
      return (builtInTitles + muteMenuTitles).entries.associate { (id, title) -> context.getString(title) to id } +
         mapOf(
            context.getString(R.string.unpause_app) to ID_PAUSE_APP,
            context.getString(R.string.unpause_conversation) to ID_PAUSE_CONVERSATION,
         )
   }

   override suspend fun moveOrder(id: String, toIndex: Int) {
      migrateAndAddDefaults()
      preferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.actionOrder] = prefs[GlobalPreferenceKeys.actionOrder].toMutableList().apply {
            remove(id)
            // The screen's list can be stale if sort() learned a task meanwhile
            add(toIndex.coerceAtMost(size), id)
         }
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
            val existing = mutablePrefs[GlobalPreferenceKeys.actionOrder]
            mutablePrefs[GlobalPreferenceKeys.actionOrder] = existing.toMutableList().apply {
               addAll(existing.indexOf(ID_OTHER) + 1, ids.distinct() - existing.toSet())
            }
         }
      }

      val order = prefs[GlobalPreferenceKeys.actionOrder]
      val disabled = prefs[GlobalPreferenceKeys.disabledActions]
      val sorted = list
         .filter { !canDisable(it.disableId()) || it.disableId() !in disabled }
         .sortedWith(compareBy({ order.indexOf(it.orderId()) }, { MUTE_MENU_ORDER.indexOf(it::class) }))

      // The menu sits at the mute entry's place and replaces its actions only when it would hold more than one
      val menu = sorted.firstOrNull { it is Action.MuteMenu } ?: return sorted
      val members = sorted.filter { it.isInMuteMenu() }
      return if (members.size > 1) sorted - members.toSet() else sorted - menu
   }

   private fun canDisable(id: String) = id != ID_DISMISS && id != ID_OTHER && id != ID_MUTE_MENU

   private fun Action.disableId(): String = when (this) {
      is Action.PauseApp -> ID_PAUSE_APP
      is Action.PauseConversation -> ID_PAUSE_CONVERSATION
      is Action.MuteChannel -> ID_MUTE_CHANNEL
      is Action.HideChannel -> ID_HIDE_CHANNEL
      is Action.HideApp -> ID_HIDE_APP
      is Action.SilenceApp -> ID_SILENCE_APP
      else -> orderId()
   }

   private fun Action.orderId(): String = when (this) {
      is Action.Dismiss -> ID_DISMISS
      is Action.DismissFromWatch -> ID_DISMISS_FROM_WATCH
      is Action.Snooze -> ID_SNOOZE
      is Action.ShowImage -> ID_SHOW_IMAGE
      is Action.PauseApp,
      is Action.PauseConversation,
      is Action.MuteChannel,
      is Action.HideChannel,
      is Action.HideApp,
      is Action.SilenceApp,
      is Action.MuteMenu,
      -> ID_MUTE_MENU
      is Action.TaskerTask -> "$TASKER_PREFIX$title"
      // One block at the marker, never disabled; the stable sort keeps the app's own order
      is Action.Native, is Action.Reply -> ID_OTHER
   }
}

private const val ID_DISMISS = "dismiss"
private const val ID_DISMISS_FROM_WATCH = "dismiss_from_watch"
private const val ID_SHOW_IMAGE = "show_image"
private const val ID_OTHER = "other"
private const val ID_SNOOZE = "snooze"
private const val ID_PAUSE_APP = "pause_app"
private const val ID_SILENCE_APP = "silence_app"
private const val ID_PAUSE_CONVERSATION = "pause_conversation"
private const val ID_MUTE_CHANNEL = "mute_channel"
private const val ID_HIDE_CHANNEL = "hide_channel"
private const val ID_HIDE_APP = "hide_app"
private const val ID_MUTE_MENU = "mute_menu"
private const val TASKER_PREFIX = "tasker:"

// Only an intermediate step of the migrations; nothing is stored with it afterwards
private const val APP_PREFIX = "app:"

private const val ACTION_ORDER_VERSION_IDS = 1
private const val ACTION_ORDER_VERSION_NO_APP = 2
private const val ACTION_ORDER_VERSION_MUTE_MENU = 3

// English titles from before the switch to ids, plus every English name since, so no stored title is left unmapped.
private val OLD_ENGLISH_TITLES = mapOf(
   "Dismiss" to ID_DISMISS,
   "Show image" to ID_SHOW_IMAGE,
   "Other actions" to ID_OTHER,
   "Snooze" to ID_SNOOZE,
   "Pause app" to ID_PAUSE_APP,
   "Unpause app" to ID_PAUSE_APP,
   "Mute for now" to ID_PAUSE_APP,
   "Mute app for now" to ID_PAUSE_APP,
   "Unmute app" to ID_PAUSE_APP,
   "Silence app" to ID_SILENCE_APP,
   "Mute app" to ID_SILENCE_APP,
   "Pause convo" to ID_PAUSE_CONVERSATION,
   "Unpause convo" to ID_PAUSE_CONVERSATION,
   "Mute chat for now" to ID_PAUSE_CONVERSATION,
   "Unmute chat" to ID_PAUSE_CONVERSATION,
   "Mute updates/thread" to ID_PAUSE_CONVERSATION,
   "Unmute thread" to ID_PAUSE_CONVERSATION,
)
