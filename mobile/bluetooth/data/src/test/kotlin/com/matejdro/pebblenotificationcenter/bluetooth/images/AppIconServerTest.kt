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

   private fun notification(pkg: String) = ProcessedNotification(
      ParsedNotification(key = pkg, pkg = pkg, title = "", subtitle = "", body = "", timestamp = Instant.EPOCH)
   )

   private fun iconPacket(bucketId: Int) =
      packet(byteArrayOf(bucketId.toByte(), 0x03, 0, 0, 0, 2, 0, 1, 2, 0xC0.toByte(), 0xFF.toByte(), 0x01))

   private fun noImage(bucketId: Int) = packet(byteArrayOf(bucketId.toByte(), 0x04, 0, 0))

   private fun packet(data: ByteArray) = mapOf(
      0u to PebbleDictionaryItem.UInt8(19u),
      1u to PebbleDictionaryItem.Bytes(data),
   )
}
