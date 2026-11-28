package com.matejdro.pebblenotificationcenter

import com.matejdro.pebblenotificationcenter.notification.NotificationServiceController
import com.matejdro.pebblenotificationcenter.notification.model.LightNotificationChannel
import com.matejdro.pebblenotificationcenter.notification.model.LightNotificationChannelGroup
import com.matejdro.pebblenotificationcenter.notification.model.NativeAction
import kotlin.time.Duration

class FakeNotificationServiceController : NotificationServiceController {
   private val providedChannels = HashMap<String, List<LightNotificationChannel>>()
   private val providedChannelGroups = HashMap<String, List<LightNotificationChannelGroup>>()

   var returnValue: Boolean = true
   var lastCancelledNotification: String? = null
   val cancelledNotifications = ArrayList<String>()
   var lastDismissedFromWatch: Int? = null
   val dismissedFromWatch = ArrayList<Int>()
   var lastTriggeredIntent: Any? = null
   var lastTriggeredReplyAction: NativeAction? = null
   var lastSnooze: Pair<String, Duration>? = null
   var resyncActiveNotificationsCalled = false
   var resyncActiveNotificationsNowCalled = false
   var resyncNotificationNowCalledForKey: String? = null
   var onResyncActiveNotificationsNow: (suspend () -> Unit)? = null
   var onResyncNotificationNow: (suspend (String) -> Unit)? = null

   override fun resyncActiveNotifications(): Boolean {
      resyncActiveNotificationsCalled = true
      return returnValue
   }

   override suspend fun resyncActiveNotificationsNow(): Boolean {
      resyncActiveNotificationsNowCalled = true
      onResyncActiveNotificationsNow?.invoke()
      return returnValue
   }

   override suspend fun resyncNotificationNow(key: String): Boolean {
      resyncNotificationNowCalledForKey = key
      onResyncNotificationNow?.invoke(key)
      return returnValue
   }

   override suspend fun dismissFromWatch(bucketId: Int): Boolean {
      lastDismissedFromWatch = bucketId
      dismissedFromWatch += bucketId
      return returnValue
   }

   override fun cancelNotification(key: String): Boolean {
      lastCancelledNotification = key
      cancelledNotifications += key
      return returnValue
   }

   override fun triggerAction(pendingIntent: Any): Boolean {
      lastTriggeredIntent = pendingIntent
      return returnValue
   }

   fun putNotificationChannels(pkg: String, channels: List<LightNotificationChannel>) {
      providedChannels[pkg] = channels
   }

   override fun getNotificationChannels(pkg: String): List<LightNotificationChannel> {
      return providedChannels[pkg] ?: error("Channels for the package $pkg not faked")
   }

   fun putNotificationChannelGroups(pkg: String, groups: List<LightNotificationChannelGroup>) {
      providedChannelGroups[pkg] = groups
   }

   override fun getNotificationChannelGroups(pkg: String): List<LightNotificationChannelGroup> {
      return providedChannelGroups[pkg].orEmpty()
   }

   override fun snoozeNotificationNotification(key: String, duration: Duration): Boolean {
      lastSnooze = key to duration
      return true
   }

   override fun triggerReplyAction(
      pendingIntent: Any,
      remoteInputKey: String,
      text: String,
   ): Boolean {
      lastTriggeredReplyAction = NativeAction(text, pendingIntent, remoteInputKey)
      return returnValue
   }
}
