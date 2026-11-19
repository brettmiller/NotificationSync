package com.matejdro.pebblenotificationcenter.notification

import com.matejdro.pebblenotificationcenter.notification.model.Action
import kotlinx.coroutines.flow.Flow

/**
 * Keys actions by their title instead of by id, so tests can address any action directly.
 */
class FakeActionOrderRepository : ActionOrderRepository {
   private val orderOverrides = HashMap<String, Int>()
   private val disabled = HashSet<String>()

   override suspend fun sort(list: List<Action>): List<Action> {
      val neverDropped = { action: Action -> action is Action.Dismiss || action is Action.Native || action is Action.Reply }
      return list.filter { neverDropped(it) || it.title !in disabled }.sortedWith { first, second ->
         (orderOverrides[first.title] ?: 0).compareTo((orderOverrides[second.title] ?: 0))
      }
   }

   override suspend fun moveOrder(id: String, toIndex: Int) {
      orderOverrides[id] = toIndex
   }

   override suspend fun setEnabled(id: String, enabled: Boolean) {
      if (enabled) disabled.remove(id) else disabled.add(id)
   }

   override fun getList(): Flow<List<ActionOrderEntry>> {
      throw UnsupportedOperationException("Not supported in tests ")
   }
}
