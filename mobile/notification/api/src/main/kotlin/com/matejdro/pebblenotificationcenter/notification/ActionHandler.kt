package com.matejdro.pebblenotificationcenter.notification

interface ActionHandler {
   suspend fun handleAction(notificationId: Int, actionIndex: Int): Boolean

   /** One action for every listed notification of an app stack; [kind] is the watch's group action number. */
   suspend fun handleGroupAction(kind: Int, notificationIds: List<Int>): Boolean
}
