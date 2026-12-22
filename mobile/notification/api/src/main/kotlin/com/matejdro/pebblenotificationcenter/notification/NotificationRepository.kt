package com.matejdro.pebblenotificationcenter.notification

import com.matejdro.pebblenotificationcenter.notification.model.ProcessedNotification

interface NotificationRepository {
   fun getAllActiveNotifications(): Collection<ProcessedNotification>
   fun getNotification(bucketId: Int): ProcessedNotification?
   fun pollNextVibration(): NextVibration?

   /**
    * Puts back a vibration that could not be sent: its buckets go ahead of any that buzzed since, and a newer
    * pattern wins.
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
 * [bucketIds] are the notifications that buzzed since the last vibration was sent, oldest first, so the watch shows
 * them in that order instead of guessing.
 */
class NextVibration(val pattern: IntArray, val bucketIds: List<Int>) {
   val bucketId: Int? get() = bucketIds.lastOrNull()
}
