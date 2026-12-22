@file:Suppress("MagicNumber")

package com.matejdro.pebblenotificationcenter.bluetooth

import android.graphics.drawable.Drawable
import com.matejdro.pebble.bluetooth.WatchMetadata
import com.matejdro.pebble.bluetooth.common.PacketQueue
import com.matejdro.pebble.bluetooth.common.di.WatchappConnectionScope
import com.matejdro.pebble.bluetooth.common.util.LimitingStringEncoder
import com.matejdro.pebble.bluetooth.common.util.fixPebbleIndentation
import com.matejdro.pebble.bluetooth.common.util.writeUByte
import com.matejdro.pebble.bluetooth.common.util.writeUShort
import com.matejdro.pebblenotificationcenter.bluetooth.images.DrawableExtractor
import com.matejdro.pebblenotificationcenter.notification.ActionOrderRepository
import com.matejdro.pebblenotificationcenter.notification.NextVibration
import com.matejdro.pebblenotificationcenter.notification.NotificationRepository
import com.matejdro.pebblenotificationcenter.notification.NotificationServiceController
import com.matejdro.pebblenotificationcenter.notification.model.Action
import com.matejdro.pebblenotificationcenter.notification.model.ProcessedNotification
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CoroutineScope
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import io.rebble.pebblekit2.common.util.sizeInBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import logcat.logcat
import okio.Buffer
import si.inova.kotlinova.core.exceptions.UnknownCauseException
import si.inova.kotlinova.core.reporting.ErrorReporter

@Inject
@ContributesBinding(WatchappConnectionScope::class)
class NotificationDetailsPusherImpl(
   private val queue: PacketQueue,
   private val notificationRepository: NotificationRepository,
   private val notificationServiceController: NotificationServiceController,
   private val actionOrderRepository: ActionOrderRepository,
   private val drawableExtractor: DrawableExtractor,
   private val scope: CoroutineScope,
   private val errorReporter: ErrorReporter,
   private val watchMetadata: WatchMetadata,
) : NotificationDetailsPusher {
   private val stringEncoder = LimitingStringEncoder()
   private val vibrationSequence = java.util.concurrent.atomic.AtomicLong()
   private var previousVibrationSendingJob: Job? = null

   override fun pushNotificationDetails(bucketId: Int, maxPacketSize: Int, colorWatch: Boolean, prefetch: Boolean) {
      scope.launch {
         pushNotificationDetailsSafely(
            bucketId,
            maxPacketSize,
            DetailsSendMode.SendAndWait,
            markAsRead = !prefetch,
            includeVibration = !prefetch
         )
      }
   }

   override suspend fun preloadNotificationDetails(bucketId: Int, maxPacketSize: Int, colorWatch: Boolean) {
      pushNotificationDetailsSafely(
         bucketId,
         maxPacketSize,
         DetailsSendMode.Preload,
         markAsRead = false,
         includeVibration = false
      )
   }

   override suspend fun preloadOpenedNotificationDetails(bucketId: Int, maxPacketSize: Int, colorWatch: Boolean) {
      pushNotificationDetailsSafely(
         bucketId,
         maxPacketSize,
         DetailsSendMode.SendAndWait,
         markAsRead = true,
         includeVibration = true
      )
   }

   private suspend fun pushNotificationDetailsSafely(
      bucketId: Int,
      maxPacketSize: Int,
      sendMode: DetailsSendMode,
      markAsRead: Boolean,
      includeVibration: Boolean,
   ) {
      var vibration: NextVibration? = null
      var vibrationGeneration = 0L
      try {
         val notification = liveNotificationForDetails(bucketId) ?: return
         if (markAsRead) {
            notificationRepository.markAsRead(bucketId)
         }
         if (includeVibration) {
            vibration = notificationRepository.pollNextVibration()
            if (vibration != null) vibrationGeneration = vibrationSequence.incrementAndGet()
         }

         val detailsPackets = createDetailsPackets(
            bucketId = bucketId,
            // Same text the summary was cut from (see watchBody), so the summary is an exact prefix of this.
            bodyText = stringEncoder.encodeSizeLimited(
               notification.systemData.watchBody().replaceUnsupportedPebbleEmoji().fixPebbleIndentation(),
               watchMetadata.maxBodyTextBytes
            ).encodedString.toString(Charsets.UTF_8),
            // A watch that shows the photo in the notification itself (like PebbleOS) has no use for "Show image".
            actions = if (watchMetadata.inlineNotificationImages) {
               notification.actions.filterNot { it is Action.ShowImage }
            } else {
               notification.actions
            },
            maxPacketSize = maxPacketSize,
         )

         logcat {
            "Sending notification details for $bucketId: ${detailsPackets.packets.size} packet(s), " +
               "${detailsPackets.packets.first().sizeInBytes()} first packet bytes " +
               "(${detailsPackets.encodedActionCount}/${detailsPackets.totalActionCount} actions)"
         }

         val priority = when (sendMode) {
            DetailsSendMode.SendAndWait -> PRIORITY_WATCH_TEXT
            DetailsSendMode.Preload -> PRIORITY_PRELOAD_WATCH_TEXT
         }
         queue.sendPackets(detailsPackets.packets, priority)

         if (vibrationGeneration == vibrationSequence.get()) pushVibration(vibration)
      } catch (e: CancellationException) {
         vibration?.let(notificationRepository::resetNextVibration)
         throw e
      } catch (e: Exception) {
         vibration?.let(notificationRepository::resetNextVibration)
         errorReporter.report(UnknownCauseException("Failed to push notification details", e))
      }
   }

   private suspend fun liveNotificationForDetails(bucketId: Int): ProcessedNotification? {
      var notification = notificationRepository.getNotification(bucketId)
      if (notification == null && notificationServiceController.resyncActiveNotificationsNow()) {
         notification = notificationRepository.getNotification(bucketId)
      }
      if (notification == null) {
         logcat { "Skipping details for $bucketId; no matching live phone notification" }
      }
      return notification
   }

   // Magic numbers are a whole point of this function (protocol constants).
   // Use is not required for memory-only Buffer.
   @Suppress("MagicNumber", "MissingUseCall")
   private suspend fun createDetailsPackets(
      bucketId: Int,
      bodyText: String,
      actions: List<Action>,
      maxPacketSize: Int,
   ): NotificationDetailsPackets {
      val buffer = Buffer()
      buffer.writeUByte(bucketId.toUByte())

      // An id that needs the flag bits can't be sent back unambiguously (it would come back as another action)
      val sortedActions = actionOrderRepository.sort(actions).filter { it.id < SUBMENU_ACTION_ID_BIT }
      val bodyReserveBytes = if (bodyText.isNotEmpty()) {
         DETAIL_BODY_RESERVE_BYTES
      } else {
         0
      }
      val encodedActions = encodedActionsThatFit(bucketId, sortedActions, maxPacketSize, bodyReserveBytes)

      buffer.writeUByte(encodedActions.size.toUByte())

      for (action in encodedActions) {
         buffer.writeUByte(action.action.watchId())
         buffer.write(action.encodedTitle)
         buffer.writeUByte(0u)
      }

      val iconBytes = ByteArray(0)

      buffer.writeUShort(iconBytes.size.toUShort())
      buffer.write(iconBytes)

      val packets = bodyPacketsThatFit(
         bucketId = bucketId,
         bodyText = bodyText,
         encodedActions = encodedActions,
         iconBytes = iconBytes,
         buffer = buffer,
         maxPacketSize = maxPacketSize,
      )

      return NotificationDetailsPackets(
         packets = packets,
         encodedActionCount = encodedActions.size,
         totalActionCount = sortedActions.size,
      )
   }

   private fun bodyPacketsThatFit(
      bucketId: Int,
      bodyText: String,
      encodedActions: List<EncodedNotificationAction>,
      iconBytes: ByteArray,
      buffer: Buffer,
      maxPacketSize: Int,
   ): List<Map<UInt, PebbleDictionaryItem>> {
      val packetBeforeText = mapOf(
         0u to PebbleDictionaryItem.UInt8(5u),
         1u to PebbleDictionaryItem.Bytes(ByteArray(buffer.size.toInt())),
      )

      val maxTextSize = maxPacketSize - packetBeforeText.sizeInBytes()
      val encodedText = if (maxTextSize > 0) {
         stringEncoder.encodeSizeLimited(bodyText, maxTextSize)
      } else {
         LimitingStringEncoder.Result(ByteArray(0), bodyText.isNotEmpty())
      }

      if (encodedText.wasTrimmed) {
         return createChunkedDetailsPackets(
            bucketId = bucketId,
            bodyText = bodyText,
            encodedActions = encodedActions,
            iconBytes = iconBytes,
            maxPacketSize = maxPacketSize,
         )
      }

      buffer.write(encodedText.encodedString)
      return listOf(
         packetBeforeText + mapOf(
            1u to PebbleDictionaryItem.Bytes(buffer.readByteArray()),
         ),
      )
   }

   private fun encodedActionsThatFit(
      bucketId: Int,
      sortedActions: List<Action>,
      maxPacketSize: Int,
      bodyReserveBytes: Int,
   ): List<EncodedNotificationAction> {
      val sortedActionsLimited = sortedActions.take(MAX_ACTIONS_TO_SEND)
      val encodedInRequestedOrder = encodeActionsThatFit(
         bucketId,
         sortedActionsLimited,
         maxPacketSize,
         bodyReserveBytes
      )
      val allCoreActionsIncluded = sortedActions
         .filter { it.isCoreWatchAction() }
         .all { coreAction -> sortedActionsLimited.any { it.id == coreAction.id } }
      if (encodedInRequestedOrder.size == sortedActionsLimited.size && allCoreActionsIncluded) {
         return encodedInRequestedOrder
      }

      val coreFirstActions = sortedActions.stableCoreActionOrder().take(MAX_ACTIONS_TO_SEND)
      if (coreFirstActions == sortedActionsLimited) {
         return encodedInRequestedOrder
      }

      return encodeActionsThatFit(bucketId, coreFirstActions, maxPacketSize, bodyReserveBytes)
   }

   private fun encodeActionsThatFit(
      bucketId: Int,
      actionsToEncode: List<Action>,
      maxPacketSize: Int,
      bodyReserveBytes: Int,
   ): List<EncodedNotificationAction> {
      val encodedActions = ArrayList<EncodedNotificationAction>(actionsToEncode.size)
      var payloadSize = 1 + 1 + 1 + 2 // bucket id, v2 chunk count, action count, empty icon length.

      for (action in actionsToEncode) {
         val encodedTitle =
            stringEncoder.encodeSizeLimited(action.title.replaceUnsupportedPebbleEmoji(), MAX_ACTIONS_TEXT_BYTES)
               .encodedString
         val candidatePayloadSize = payloadSize + 1 + encodedTitle.size + 1
         val candidatePacketSize = packetSizeForPayloadSize(candidatePayloadSize + bodyReserveBytes)

         if (candidatePacketSize <= maxPacketSize) {
            encodedActions += EncodedNotificationAction(action, encodedTitle)
            payloadSize = candidatePayloadSize
         } else {
            logcat {
               "Skipping action '${action.title}' for $bucketId; " +
                  "details packet would be $candidatePacketSize/$maxPacketSize bytes before body"
            }
         }
      }

      return encodedActions
   }

   // The top bits tell the watch the action removes the notification from it or opens a submenu; the phone masks
   // them off again.
   private fun Action.watchId(): UByte {
      val dismisses = this is Action.Dismiss || this is Action.DismissFromWatch
      val opensSubmenu = this is Action.Snooze || this is Action.MuteMenu
      return when {
         dismisses -> id or DISMISS_ACTION_ID_BIT
         opensSubmenu -> id or SUBMENU_ACTION_ID_BIT
         else -> id
      }
   }

   private fun List<Action>.stableCoreActionOrder(): List<Action> {
      return filter { it.isCoreWatchAction() } + filterNot { it.isCoreWatchAction() }
   }

   private fun Action.isCoreWatchAction(): Boolean {
      return when (this) {
         is Action.Dismiss,
         is Action.DismissFromWatch,
         is Action.Snooze,
         is Action.PauseApp,
         is Action.PauseConversation,
         is Action.SilenceApp,
         is Action.MuteChannel,
         is Action.HideChannel,
         is Action.HideApp,
         is Action.MuteMenu,
         is Action.ShowImage,
         -> true

         is Action.Native,
         is Action.Reply,
         is Action.TaskerTask,
         -> false
      }
   }

   private fun iconBytesThatFit(
      bucketId: Int,
      iconDrawable: Any?,
      colorWatch: Boolean,
      payloadSizeBeforeIcon: Int,
      maxPacketSize: Int,
   ): ByteArray {
      val iconBytes = encodeNotificationIcon(iconDrawable, colorWatch)
      if (iconBytes.isEmpty()) {
         return iconBytes
      }

      val candidatePayloadSize = payloadSizeBeforeIcon + ICON_LENGTH_BYTES + iconBytes.size
      val candidatePacketSize = packetSizeForPayloadSize(candidatePayloadSize)
      if (candidatePacketSize <= maxPacketSize) {
         return iconBytes
      }

      logcat {
         "Skipping icon for $bucketId; details packet would be $candidatePacketSize/$maxPacketSize bytes before body"
      }
      return ByteArray(0)
   }

   private fun createChunkedDetailsPackets(
      bucketId: Int,
      bodyText: String,
      encodedActions: List<EncodedNotificationAction>,
      iconBytes: ByteArray,
      maxPacketSize: Int,
   ): List<Map<UInt, PebbleDictionaryItem>> {
      val bodyBytes = stringEncoder.encodeSizeLimited(bodyText, watchMetadata.maxBodyTextBytes).encodedString
      val initialPayloadWithoutText = Buffer()
      initialPayloadWithoutText.writeUByte(bucketId.toUByte())
      initialPayloadWithoutText.writeUByte(1u) // Replaced with the final chunk count below.
      initialPayloadWithoutText.writeUByte(encodedActions.size.toUByte())
      for (action in encodedActions) {
         initialPayloadWithoutText.writeUByte(action.action.watchId())
         initialPayloadWithoutText.write(action.encodedTitle)
         initialPayloadWithoutText.writeUByte(0u)
      }
      initialPayloadWithoutText.writeUShort(iconBytes.size.toUShort())
      initialPayloadWithoutText.write(iconBytes)

      val initialHeader = initialPayloadWithoutText.readByteArray()
      val firstChunkSize = (maxPacketSize - packetSizeForPayloadSize(initialHeader.size)).coerceAtLeast(0)
      val continuationChunkSize =
         (maxPacketSize - packetSizeForPayloadSize(CONTINUATION_PAYLOAD_HEADER_BYTES)).coerceAtLeast(0)
      val bodyChunks = splitBodyBytes(bodyBytes, firstChunkSize, continuationChunkSize)
      val totalChunks = bodyChunks.size.coerceAtMost(UByte.MAX_VALUE.toInt()).toUByte()
      initialHeader[1] = totalChunks.toByte()

      val initialPayload = Buffer()
      initialPayload.write(initialHeader)
      initialPayload.write(bodyChunks.first())

      val packets = ArrayList<Map<UInt, PebbleDictionaryItem>>(bodyChunks.size)
      packets += mapOf(
         0u to PebbleDictionaryItem.UInt8(PACKET_NOTIFICATION_DETAILS_V2),
         1u to PebbleDictionaryItem.Bytes(initialPayload.readByteArray())
      )

      bodyChunks.drop(1).forEachIndexed { index, chunk ->
         val payload = Buffer()
         payload.writeUByte(bucketId.toUByte())
         payload.writeUByte((index + 1).toUByte())
         payload.writeUByte(totalChunks)
         payload.write(chunk)
         packets += mapOf(
            0u to PebbleDictionaryItem.UInt8(PACKET_NOTIFICATION_DETAILS_CONTINUATION),
            1u to PebbleDictionaryItem.Bytes(payload.readByteArray())
         )
      }

      return packets
   }

   private fun splitBodyBytes(bodyBytes: ByteArray, firstChunkSize: Int, continuationChunkSize: Int): List<ByteArray> {
      if (bodyBytes.isEmpty()) {
         return listOf(ByteArray(0))
      }

      val chunks = ArrayList<ByteArray>()
      val firstChunkEnd = firstChunkSize.coerceAtMost(bodyBytes.size)
      chunks += bodyBytes.copyOfRange(0, firstChunkEnd)

      if (firstChunkEnd >= bodyBytes.size || continuationChunkSize <= 0) {
         return chunks
      }

      var offset = firstChunkEnd
      while (offset < bodyBytes.size && chunks.size < UByte.MAX_VALUE.toInt()) {
         val end = (offset + continuationChunkSize).coerceAtMost(bodyBytes.size)
         chunks += bodyBytes.copyOfRange(offset, end)
         offset = end
      }

      return chunks
   }

   private fun encodeNotificationIcon(iconDrawable: Any?, colorWatch: Boolean): ByteArray {
      if (iconDrawable !is Drawable) {
         return ByteArray(0)
      }

      return try {
         drawableExtractor.convertIconDrawableToBitmapBytes(
            iconDrawable,
            NOTIFICATION_ICON_SIZE_PX,
            NOTIFICATION_ICON_SIZE_PX,
            colorWatch,
         )
      } catch (e: Exception) {
         logcat { "Failed to encode notification icon: $e" }
         ByteArray(0)
      }
   }

   // Magic numbers are a whole point of this function (protocol constants).
   // Use is not required for memory-only Buffer
   @Suppress("MagicNumber", "MissingUseCall")
   private fun pushVibration(vibration: NextVibration?) {
      logcat { "Next vibration: ${vibration?.pattern?.contentToString() ?: "null"} for ${vibration?.bucketIds}" }
      if (vibration == null) {
         return
      }

      previousVibrationSendingJob?.cancel()
      previousVibrationSendingJob = scope.launch {
         val buffer = Buffer()
         for (entry in vibration.pattern) {
            buffer.writeUShort(entry.toUShort())
         }

         val packet = listOfNotNull(
            0u to PebbleDictionaryItem.UInt8(7u),
            1u to PebbleDictionaryItem.Bytes(buffer.readByteArray()),
            vibration.bucketId?.let { 2u to PebbleDictionaryItem.UInt8(it.toUByte()) },
            // Key 3: every bucket that buzzed, oldest first (key 2 is the newest, for older watch apps).
            vibration.bucketIds.takeIf { it.isNotEmpty() }
               ?.let { ids -> 3u to PebbleDictionaryItem.Bytes(ByteArray(ids.size) { ids[it].toByte() }) },
         ).toMap()
         @Suppress("SuspendFunSwallowedCancellation") // Reset vibration before re-throwing
         try {
            queue.sendPacket(packet, priority = PRIORITY_VIBRATION)
         } catch (e: CancellationException) {
            notificationRepository.resetNextVibration(vibration)
            throw e
         } catch (e: Exception) {
            notificationRepository.resetNextVibration(vibration)
            errorReporter.report(UnknownCauseException("Failed to send vibration", e))
         }
      }
   }
}

private enum class DetailsSendMode {
   SendAndWait,
   Preload,
}

private data class EncodedNotificationAction(
   val action: Action,
   val encodedTitle: ByteArray,
)

private data class NotificationDetailsPackets(
   val packets: List<Map<UInt, PebbleDictionaryItem>>,
   val encodedActionCount: Int,
   val totalActionCount: Int,
)

private fun packetSizeForPayloadSize(payloadSize: Int): Int {
   return mapOf(
      0u to PebbleDictionaryItem.UInt8(5u),
      1u to PebbleDictionaryItem.Bytes(ByteArray(payloadSize))
   ).sizeInBytes()
}

private const val ICON_LENGTH_BYTES = 2
private const val PACKET_NOTIFICATION_DETAILS_V2 = 13
private const val PACKET_NOTIFICATION_DETAILS_CONTINUATION = 14
private const val CONTINUATION_PAYLOAD_HEADER_BYTES = 3
private const val NOTIFICATION_ICON_SIZE_PX = 32
private const val MAX_ACTIONS_TO_SEND = 20
private const val DISMISS_ACTION_ID_BIT: UByte = 0x80u
private const val SUBMENU_ACTION_ID_BIT: UByte = 0x40u
private const val MAX_ACTIONS_TEXT_BYTES = 40
private const val DETAIL_BODY_RESERVE_BYTES = 16

interface NotificationDetailsPusher {
   fun pushNotificationDetails(bucketId: Int, maxPacketSize: Int, colorWatch: Boolean, prefetch: Boolean = false)
   suspend fun preloadNotificationDetails(bucketId: Int, maxPacketSize: Int, colorWatch: Boolean)
   suspend fun preloadOpenedNotificationDetails(bucketId: Int, maxPacketSize: Int, colorWatch: Boolean)
}
