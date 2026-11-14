package com.matejdro.pebblenotificationcenter.bluetooth.images

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.matejdro.pebble.bluetooth.WatchMetadata
import com.matejdro.pebble.bluetooth.common.PacketQueue
import com.matejdro.pebble.bluetooth.common.di.WatchappConnectionScope
import com.matejdro.pebblenotificationcenter.notification.NotificationRepository
import com.matejdro.pebblenotificationcenter.rules.GlobalPreferenceKeys
import com.matejdro.pebblenotificationcenter.rules.keys.get
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import dispatch.core.withDefault
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import logcat.logcat
import java.util.Collections

/**
 * Answers the watch's requests for an app's real launcher icon (packet 19): "the icon for the app of bucket N at
 * W x H", answered in the same chunks as the photos of [NotificationImageServer] (on packet 19), or "no image" when
 * the Real app icons setting is off or the icon can't be had. One instance per watch connection, so its cache of
 * converted icons goes away when the watch disconnects.
 */
@Inject
@SingleIn(WatchappConnectionScope::class)
class AppIconServer(
   private val coroutineScope: CoroutineScope,
   private val packetQueue: PacketQueue,
   private val watchMetadata: WatchMetadata,
   private val notificationRepository: NotificationRepository,
   private val preferenceStore: DataStore<Preferences>,
   private val drawableExtractor: DrawableExtractor,
) {
   // A cancelled transfer can still be storing its result while the next one reads, possibly on another thread.
   private val cache: MutableMap<CacheKey, WatchImage?> = Collections.synchronizedMap(HashMap())
   private var transfer: Job? = null

   fun onIconRequested(bucketId: Int, width: Int, height: Int) {
      // The watch has one icon request in flight; a new one means it gave up on the previous.
      transfer?.cancel()
      transfer = coroutineScope.launch {
         try {
            send(bucketId, width, height)
         } catch (e: CancellationException) {
            throw e
         } catch (e: Exception) {
            logcat { "App icon for $bucketId failed: ${e.message}" }
            packetQueue.sendNoWatchImage(PACKET_ID, bucketId, PRIORITY_APP_ICON)
         }
      }
   }

   /** A photo is wanted on screen now: it goes first, and the watch asks for the icon again later. */
   fun cancel() {
      transfer?.cancel()
   }

   private suspend fun send(bucketId: Int, width: Int, height: Int) {
      val pkg = notificationRepository.getNotification(bucketId)?.systemData?.pkg
      val image = if (
         width in 1..MAX_DIMENSION &&
         height in 1..MAX_DIMENSION &&
         watchMetadata.watchBufferSize > 0 &&
         pkg != null &&
         preferenceStore.data.first()[GlobalPreferenceKeys.watchRealAppIcons]
      ) {
         val key = CacheKey(pkg, width, height)
         if (cache.containsKey(key)) {
            cache[key]
         } else {
            withDefault { drawableExtractor.convertAppIcon(pkg, width, height, watchMetadata.colorWatch) }
               .also { cache[key] = it }
         }
      } else {
         null
      }

      if (image == null) {
         packetQueue.sendNoWatchImage(PACKET_ID, bucketId, PRIORITY_APP_ICON)
      } else {
         packetQueue.sendWatchImage(PACKET_ID, bucketId, image, watchMetadata.watchBufferSize, PRIORITY_APP_ICON)
      }
   }

   private data class CacheKey(val pkg: String, val width: Int, val height: Int)
}

private const val PACKET_ID: UByte = 19u
private const val MAX_DIMENSION = 64

/** Behind text and photos, and behind the buzz: an icon is only cosmetic. */
private const val PRIORITY_APP_ICON = -2
