package com.matejdro.pebblenotificationcenter.notification

import com.matejdro.pebblenotificationcenter.notification.model.ProcessedNotification

class FakeNotificationRepository : NotificationRepository {
   private val notifications = HashMap<Int, ProcessedNotification?>()
   val notificationsMarkedAsRead = ArrayList<Int>()
   var nextVibration: IntArray? = null
   var nextVibrationBucketIds: List<Int> = emptyList()

   val notifiedPackageStatusesChanged = ArrayList<String>()

   override fun getNotification(bucketId: Int): ProcessedNotification? {
      return notifications[bucketId]
   }

   override fun getAllActiveNotifications(): Collection<ProcessedNotification> {
      return notifications.values.filterNotNull()
   }

   override fun pollNextVibration(): NextVibration? {
      val nextVibrationLocal = nextVibration?.let { NextVibration(it, nextVibrationBucketIds) }
      nextVibration = null
      nextVibrationBucketIds = emptyList()
      return nextVibrationLocal
   }

   override fun resetNextVibration(value: NextVibration) {
      nextVibration = value.pattern
      nextVibrationBucketIds = value.bucketIds
   }

   fun putNotification(bucketId: Int, processedNotification: ProcessedNotification) {
      notifications[bucketId] = processedNotification
   }

   fun removeNotification(bucketId: Int) {
      notifications.remove(bucketId)
   }

   override suspend fun markAsRead(bucketId: Int) {
      notificationsMarkedAsRead.add(bucketId)
   }

   override suspend fun notifyPackagePauseStatusChanged(pkg: String) {
      notifiedPackageStatusesChanged.add(pkg)
   }

   val dismissedFromWatch = ArrayList<Int>()

   override suspend fun dismissFromWatch(bucketId: Int): Boolean {
      dismissedFromWatch.add(bucketId)
      return true
   }
}
