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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
   private val sending = Mutex()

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
            sendNoIcon(bucketId)
         }
      }
   }

   /** A photo is wanted on screen now: it goes first, and the watch asks for the icon again later. */
   fun cancel() {
      transfer?.cancel()
   }

   /**
    * Sends the icons of the newest apps in the list unasked, once the watch has the list, so they are there before
    * the rows are drawn. Apps without an icon are skipped; the watch asks for those (and any beyond these) itself.
    */
   fun prefetch() {
      coroutineScope.launch {
         if (watchMetadata.watchBufferSize <= 0 || !preferenceStore.data.first()[GlobalPreferenceKeys.watchRealAppIcons]) {
            return@launch
         }
         val newestPerApp = notificationRepository.getAllActiveNotifications()
            .filter { it.bucketId > 0 }
            .sortedByDescending { it.systemData.timestamp }
            .distinctBy { it.systemData.pkg }
            .take(PREFETCH_APPS)
         for (notification in newestPerApp) {
            try {
               val image = icon(notification.systemData.pkg, PREFETCH_SIZE, PREFETCH_SIZE) ?: continue
               sendIcon(notification.bucketId, image)
            } catch (e: CancellationException) {
               throw e
            } catch (e: Exception) {
               logcat { "App icon prefetch for ${notification.bucketId} failed: ${e.message}" }
            }
         }
      }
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
         icon(pkg, width, height)
      } else {
         null
      }

      if (image == null) {
         sendNoIcon(bucketId)
      } else {
         sendIcon(bucketId, image)
      }
   }

   private suspend fun icon(pkg: String, width: Int, height: Int): WatchImage? {
      val key = CacheKey(pkg, width, height)
      if (cache.containsKey(key)) {
         return cache[key]
      }
      return withDefault { drawableExtractor.convertAppIcon(pkg, width, height, watchMetadata.colorWatch) }
         .also { cache[key] = it }
   }

   // The watch decodes one icon at a time, so a prefetched and a requested icon must not interleave their chunks.
   private suspend fun sendIcon(bucketId: Int, image: WatchImage) = sending.withLock {
      packetQueue.sendWatchImage(PACKET_ID, bucketId, image, watchMetadata.watchBufferSize, PRIORITY_APP_ICON)
   }

   private suspend fun sendNoIcon(bucketId: Int) = sending.withLock {
      packetQueue.sendNoWatchImage(PACKET_ID, bucketId, PRIORITY_APP_ICON)
   }

   private data class CacheKey(val pkg: String, val width: Int, val height: Int)
}

private const val PACKET_ID: UByte = 19u
private const val MAX_DIMENSION = 64
// shortcut: the watch's APP_ICON_SLOTS and APP_ICON_SIZE (app_icon.h), repeated here; send them in the hello if they
// ever vary by watch.
private const val PREFETCH_APPS = 8
private const val PREFETCH_SIZE = 25

/** Behind text and photos, and behind the buzz: an icon is only cosmetic. */
private const val PRIORITY_APP_ICON = -2
