package com.matejdro.pebblenotificationcenter.notification

import com.matejdro.pebblenotificationcenter.notification.model.Action
import kotlinx.coroutines.flow.Flow

interface ActionOrderRepository {

   /**
    * Get the built-in actions and seen Tasker tasks, sorted. Apps' own actions are not listed; the "other" entry
    * marks where they go.
    */
   fun getList(): Flow<List<ActionOrderEntry>>

   /**
    * Move the action with the given id onto another index
    */
   suspend fun moveOrder(id: String, toIndex: Int)

   suspend fun setEnabled(id: String, enabled: Boolean)

   /**
    * Sort the provided list with the order of the actions in this repository, dropping disabled actions
    * (Dismiss and apps' own actions are never dropped). Apps' own actions stay one block at the "other" entry,
    * in the app's order. The enabled mute actions are replaced by the list's "Mute & hide" menu when there is more
    * than one of them.
    */
   suspend fun sort(list: List<Action>): List<Action>
}

data class ActionOrderEntry(
   val id: String,
   val title: String,
   val enabled: Boolean,
   val canDisable: Boolean,
   /** The actions shown inside this entry in a fixed order; they move with it and are switched off one by one. */
   val members: List<ActionOrderEntry> = emptyList(),
)
