package com.matejdro.pebblenotificationcenter.notification

import com.matejdro.pebblenotificationcenter.notification.model.Action
import kotlinx.coroutines.flow.Flow

interface ActionOrderRepository {

   /**
    * Get a list of all known actions, sorted
    */
   fun getList(): Flow<List<ActionOrderEntry>>

   /**
    * Move the action with the given id onto another index
    */
   suspend fun moveOrder(id: String, toIndex: Int)

   suspend fun setEnabled(id: String, enabled: Boolean)

   /**
    * Sort the provided list with the order of the actions in this repository, dropping disabled actions
    * (Dismiss is never dropped)
    */
   suspend fun sort(list: List<Action>): List<Action>
}

data class ActionOrderEntry(
   val id: String,
   val title: String,
   val enabled: Boolean,
   val canDisable: Boolean,
)
