package com.matejdro.pebblenotificationcenter.notification

import com.matejdro.pebblenotificationcenter.notification.model.ProcessedNotification

interface NotificationRepository {
   fun getAllActiveNotifications(): Collection<ProcessedNotification>
   fun getNotification(bucketId: Int): ProcessedNotification?
   fun pollNextVibration(): NextVibration?

   /**
    * If the next vibration is null, re-set it to the set value
    */
   fun resetNextVibration(value: NextVibration)

   suspend fun markAsRead(bucketId: Int)

   suspend fun notifyPackagePauseStatusChanged(pkg: String)

   /**
    * Removes the notification from the watch only. It stays off the watch until its content changes or it is
    * removed from the phone.
    */
   suspend fun dismissFromWatch(bucketId: Int): Boolean
}

/**
 * [bucketId] is the notification that buzzed, so the watch shows that one instead of guessing.
 */
class NextVibration(val pattern: IntArray, val bucketId: Int?)
