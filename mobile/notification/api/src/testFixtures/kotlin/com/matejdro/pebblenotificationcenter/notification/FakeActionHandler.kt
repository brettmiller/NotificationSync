package com.matejdro.pebblenotificationcenter.notification

class FakeActionHandler : ActionHandler {
   var returnValue: Boolean = true
   var lastHandledAction: HandledAction? = null

   override suspend fun handleAction(notificationId: Int, actionIndex: Int): Boolean {
      lastHandledAction = HandledAction(notificationId, actionIndex)
      return returnValue
   }

   var lastGroupAction: Pair<Int, List<Int>>? = null

   override suspend fun handleGroupAction(kind: Int, notificationIds: List<Int>): Boolean {
      lastGroupAction = kind to notificationIds
      return returnValue
   }

   data class HandledAction(val notificationId: Int, val actionIndex: Int)
}
