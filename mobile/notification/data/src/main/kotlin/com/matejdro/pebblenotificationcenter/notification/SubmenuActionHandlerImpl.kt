package com.matejdro.pebblenotificationcenter.notification

import com.matejdro.pebble.bluetooth.common.di.WatchappConnectionScope
import com.matejdro.pebblenotificationcenter.bluetooth.SubmenuController
import com.matejdro.pebblenotificationcenter.bluetooth.SubmenuType
import com.matejdro.pebblenotificationcenter.notification.model.Action
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RulesRepository
import com.matejdro.pebblenotificationcenter.rules.setAppRule
import com.matejdro.pebblenotificationcenter.rules.setChannelRule
import com.matejdro.pebblenotificationcenter.submenus.ReplySubmenuPayload
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlin.time.Duration

@Inject
@ContributesBinding(WatchappConnectionScope::class)
class SubmenuActionHandlerImpl(
   private val submenuController: SubmenuController,
   private val serviceController: NotificationServiceController,
   private val notificationRepository: NotificationRepository,
   private val actionHandler: ActionHandler,
   private val rulesRepository: RulesRepository,
) : SubmenuActionHandler {
   override suspend fun handleSubmenuAction(
      notificationId: UByte,
      menu: SubmenuType,
      index: Int,
      voiceInputText: String?,
   ): Boolean {
      val payload = submenuController.getPayloadForMenuItem<Any>(notificationId, menu, index) ?: return false

      return when (menu) {
         SubmenuType.REPLY_ANSWERS -> handleReplyMenuAction(payload, voiceInputText)
         SubmenuType.SNOOZE -> handleSnoozeMenuAction(payload, notificationId)
         SubmenuType.MUTE_MENU -> actionHandler.handleAction(notificationId.toInt(), (payload as UByte).toInt())
         SubmenuType.HIDE_CHANNEL_CONFIRM -> {
            if (payload is Action.HideChannel) hideChannel(payload, notificationId) else true
         }
         SubmenuType.HIDE_APP_CONFIRM -> {
            if (payload is Action.HideApp) hideApp(notificationId) else true
         }
      }
   }

   private suspend fun hideChannel(action: Action.HideChannel, notificationId: UByte): Boolean {
      val notification = notificationRepository.getNotification(notificationId.toInt()) ?: return false
      val pkg = notification.systemData.pkg
      val appName = notification.systemData.title.ifBlank { pkg }
      rulesRepository.setChannelRule(pkg, "$appName: ${action.channelName}", action.channelId, MasterSwitch.HIDE)
      // Rule changes are not watched: re-check the notifications so the hidden ones leave the watch
      serviceController.resyncActiveNotifications()
      return true
   }

   private suspend fun hideApp(notificationId: UByte): Boolean {
      val notification = notificationRepository.getNotification(notificationId.toInt()) ?: return false
      val pkg = notification.systemData.pkg
      rulesRepository.setAppRule(pkg, notification.systemData.title.ifBlank { pkg }, MasterSwitch.HIDE)
      // Rule changes are not watched: re-check the notifications so the hidden ones leave the watch
      serviceController.resyncActiveNotifications()
      return true
   }

   private fun handleReplyMenuAction(payload: Any, voiceInputText: String?): Boolean {
      payload as ReplySubmenuPayload

      return serviceController.triggerReplyAction(
         pendingIntent = payload.intent,
         remoteInputKey = payload.remoteInputResultKey,
         text = voiceInputText ?: payload.text
      )
   }

   private fun handleSnoozeMenuAction(payload: Any, notificationId: UByte): Boolean {
      payload as Duration

      val notification = notificationRepository.getNotification(notificationId.toInt()) ?: return false

      return serviceController.snoozeNotificationNotification(
         notification.systemData.key,
         payload
      )
   }
}
