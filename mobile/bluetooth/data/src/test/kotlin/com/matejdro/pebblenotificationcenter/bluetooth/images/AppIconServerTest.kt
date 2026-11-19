package com.matejdro.pebblenotificationcenter.bluetooth.images

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import com.matejdro.pebble.bluetooth.WatchMetadata
import com.matejdro.pebble.bluetooth.common.PacketQueue
import com.matejdro.pebble.bluetooth.common.test.FakePebbleSender
import com.matejdro.pebble.bluetooth.common.test.sentData
import com.matejdro.pebblenotificationcenter.bluetooth.api.WATCHAPP_UUID
import com.matejdro.pebblenotificationcenter.common.test.InMemoryDataStore
import com.matejdro.pebblenotificationcenter.notification.FakeNotificationRepository
import com.matejdro.pebblenotificationcenter.notification.model.ParsedNotification
import com.matejdro.pebblenotificationcenter.notification.model.ProcessedNotification
import com.matejdro.pebblenotificationcenter.rules.GlobalPreferenceKeys
import com.matejdro.pebblenotificationcenter.rules.keys.set
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import io.rebble.pebblekit2.common.model.WatchIdentifier
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import si.inova.kotlinova.core.test.TestScopeWithDispatcherProvider
import si.inova.kotlinova.core.test.time.virtualTimeProvider
import java.time.Instant

class AppIconServerTest {
   private val scope = TestScopeWithDispatcherProvider()

   private val sender = FakePebbleSender(scope.virtualTimeProvider())
   private val packetQueue = PacketQueue(sender, WatchIdentifier("watch"), WATCHAPP_UUID)
   private val watchMetadata = WatchMetadata(watchBufferSize = 1000, colorWatch = true)
   private val notifications = FakeNotificationRepository()
   private val preferences = InMemoryDataStore(emptyPreferences())
   private val drawableExtractor = FakeDrawableExtractor()

   private val icon = WatchImage(
      width = 2,
      height = 1,
      palette = byteArrayOf(0xC0.toByte(), 0xFF.toByte()),
      pixels = byteArrayOf(0x01),
   )

   private fun server() = AppIconServer(
      scope.backgroundScope,
      packetQueue,
      watchMetadata,
      notifications,
      preferences,
      drawableExtractor,
   )

   @BeforeEach
   fun setUp() {
      scope.backgroundScope.launch { packetQueue.runQueue() }
      notifications.putNotification(3, notification("com.ynab"))
      notifications.putNotification(4, notification("com.ynab"))
      drawableExtractor.registerAppIcon("com.ynab", 25, 25, colorWatch = true, icon)
   }

   @Test
   fun `Answer with the app's icon in the photo chunk format`() = scope.runTest {
      server().onIconRequested(bucketId = 3, width = 25, height = 25)
      runCurrent()

      sender.sentData.shouldContainExactly(iconPacket(3))
   }

   @Test
   fun `Render each app's icon only once`() = scope.runTest {
      val server = server()
      server.onIconRequested(bucketId = 3, width = 25, height = 25)
      runCurrent()
      server.onIconRequested(bucketId = 4, width = 25, height = 25)
      runCurrent()

      drawableExtractor.appIconRenders.shouldContainExactly("com.ynab")
      sender.sentData.shouldContainExactly(iconPacket(3), iconPacket(4))
   }

   @Test
   fun `Answer no image when real app icons are off`() = scope.runTest {
      preferences.edit { it[GlobalPreferenceKeys.watchRealAppIcons] = false }

      server().onIconRequested(bucketId = 3, width = 25, height = 25)
      runCurrent()

      sender.sentData.shouldContainExactly(noImage(3))
      drawableExtractor.appIconRenders.shouldBeEmpty()
   }

   @Test
   fun `Answer no image for an app that is not installed`() = scope.runTest {
      notifications.putNotification(5, notification("com.gone"))

      server().onIconRequested(bucketId = 5, width = 25, height = 25)
      runCurrent()

      sender.sentData.shouldContainExactly(noImage(5))
   }

   @Test
   fun `Answer no image for an unknown bucket`() = scope.runTest {
      server().onIconRequested(bucketId = 9, width = 25, height = 25)
      runCurrent()

      sender.sentData.shouldContainExactly(noImage(9))
   }

   @Test
   fun `Answer no image for an out of range size`() = scope.runTest {
      val server = server()
      server.onIconRequested(bucketId = 3, width = 0, height = 25)
      runCurrent()
      server.onIconRequested(bucketId = 3, width = 25, height = 500)
      runCurrent()

      sender.sentData.shouldContainExactly(noImage(3), noImage(3))
      drawableExtractor.appIconRenders.shouldBeEmpty()
   }

   @Test
   fun `Render again after the watch reconnects`() = scope.runTest {
      // Each watch connection gets its own server, so the cache goes away with the old connection.
      server().onIconRequested(bucketId = 3, width = 25, height = 25)
      runCurrent()
      server().onIconRequested(bucketId = 3, width = 25, height = 25)
      runCurrent()

      drawableExtractor.appIconRenders.shouldContainExactly("com.ynab", "com.ynab")
   }

   @Test
   fun `Prefetch the icons in the watch's list order, one per app, up to eight`() = scope.runTest {
      putApps(10)
      // A second notification of the first app: that app is sent once, for its first row.
      notifications.putNotification(20, notification("app9", bucketId = 20))

      server().prefetch(listOf(19, 20) + (18 downTo 10)) {}
      runCurrent()

      sender.sentData.shouldContainExactly((19 downTo 12).map { iconPacket(it) })
   }

   @Test
   fun `Prefetch the rows on screen before the next step, the rest after it`() = scope.runTest {
      putApps(7)
      var sentBeforeNextStep = -1

      server().prefetch((10..16).toList()) { sentBeforeNextStep = sender.sentData.size }
      runCurrent()

      sentBeforeNextStep shouldBe 5
      sender.sentData.shouldContainExactly((10..16).map { iconPacket(it) })
   }

   @Test
   fun `Prefetch nothing when real app icons are off, but still run the next step`() = scope.runTest {
      preferences.edit { it[GlobalPreferenceKeys.watchRealAppIcons] = false }
      notifications.putNotification(3, notification("com.ynab", bucketId = 3))
      var nextStepRan = false

      server().prefetch(listOf(3)) { nextStepRan = true }
      runCurrent()

      sender.sentData.shouldBeEmpty()
      nextStepRan shouldBe true
   }

   @Test
   fun `Prefetch skips apps without an icon, without telling the watch`() = scope.runTest {
      notifications.putNotification(3, notification("com.ynab", bucketId = 3))
      notifications.removeNotification(4)
      notifications.putNotification(5, notification("com.gone", bucketId = 5, second = 1))

      server().prefetch(listOf(5, 3)) {}
      runCurrent()

      sender.sentData.shouldContainExactly(iconPacket(3))
   }

   @Test
   fun `A request goes ahead of the prefetch icons not sent yet, which then skip it`() = scope.runTest {
      putApps(7)
      val server = server()
      sender.pauseSending = true

      launch { server.prefetch((10..16).toList()) {} }
      runCurrent()
      server.onIconRequested(bucketId = 16, width = 25, height = 25)
      runCurrent()
      sender.pauseSending = false
      runCurrent()

      sender.sentData.shouldContainExactly(listOf(10, 16, 11, 12, 13, 14, 15).map { iconPacket(it) })
   }

   @Test
   fun `A request for the icon being prefetched is answered by that transfer`() = scope.runTest {
      notifications.putNotification(3, notification("com.ynab", bucketId = 3))
      val server = server()
      sender.pauseSending = true

      launch { server.prefetch(listOf(3)) {} }
      runCurrent()
      server.onIconRequested(bucketId = 3, width = 25, height = 25)
      runCurrent()
      sender.pauseSending = false
      runCurrent()

      sender.sentData.shouldContainExactly(iconPacket(3))

      // Asked again later (the watch dropped it): sent again.
      server.onIconRequested(bucketId = 3, width = 25, height = 25)
      runCurrent()

      sender.sentData.shouldContainExactly(iconPacket(3), iconPacket(3))
   }

   @Test
   fun `A request during a prefetch never interleaves the two transfers' chunks`() = scope.runTest {
      // Each icon takes several chunks.
      val smallWatch = WatchMetadata(watchBufferSize = 30, colorWatch = true)
      val wide = WatchImage(width = 25, height = 2, palette = byteArrayOf(0xC0.toByte()), pixels = ByteArray(26))
      drawableExtractor.registerAppIcon("com.ynab", 25, 25, colorWatch = true, wide)
      notifications.putNotification(3, notification("com.ynab", bucketId = 3))
      notifications.removeNotification(4)
      notifications.putNotification(5, notification("com.mail", bucketId = 5))
      drawableExtractor.registerAppIcon("com.mail", 25, 25, colorWatch = true, wide)
      val server = AppIconServer(
         scope.backgroundScope,
         packetQueue,
         smallWatch,
         notifications,
         preferences,
         drawableExtractor,
      )

      launch { server.prefetch(listOf(3, 5)) {} }
      server.onIconRequested(bucketId = 5, width = 25, height = 25)
      runCurrent()
      launch { server.prefetch(listOf(3, 5)) {} }
      server.onIconRequested(bucketId = 9, width = 25, height = 25) // "no image" waits its turn too
      runCurrent()

      // Each transfer runs from its first chunk to its last without another bucket's chunk in between.
      val chunks = sender.sentData.map { (it.getValue(1u) as PebbleDictionaryItem.Bytes).value }
      val transfers = mutableListOf<MutableList<ByteArray>>()
      for (chunk in chunks) {
         if (chunk[1].toInt() and 0x05 != 0) transfers += mutableListOf<ByteArray>()
         transfers.last() += chunk
      }
      // Icons already sent since they were wanted are skipped, so fewer than six transfers may go out.
      transfers.size shouldBeGreaterThan 2
      transfers.map { transfer -> transfer.map { it[0].toInt() }.distinct().size } shouldBe List(transfers.size) { 1 }
      transfers.map { transfer -> transfer.last()[1].toInt() and 0x06 != 0 } shouldBe List(transfers.size) { true }
   }

   /** Apps app0.. with one notification each, in buckets 10.. */
   private fun putApps(count: Int) {
      notifications.removeNotification(3)
      notifications.removeNotification(4)
      for (i in 0 until count) {
         notifications.putNotification(10 + i, notification("app$i", bucketId = 10 + i))
         drawableExtractor.registerAppIcon("app$i", 25, 25, colorWatch = true, icon)
      }
   }

   private fun notification(pkg: String, bucketId: Int = 0, second: Long = 0) = ProcessedNotification(
      ParsedNotification(
         key = pkg + bucketId,
         pkg = pkg,
         title = "",
         subtitle = "",
         body = "",
         timestamp = Instant.ofEpochSecond(second),
      ),
      bucketId = bucketId,
   )

   private fun iconPacket(bucketId: Int) =
      packet(byteArrayOf(bucketId.toByte(), 0x03, 0, 0, 0, 2, 0, 1, 2, 0xC0.toByte(), 0xFF.toByte(), 0x01))

   private fun noImage(bucketId: Int) = packet(byteArrayOf(bucketId.toByte(), 0x04, 0, 0))

   private fun packet(data: ByteArray) = mapOf(
      0u to PebbleDictionaryItem.UInt8(19u),
      1u to PebbleDictionaryItem.Bytes(data),
   )
}
