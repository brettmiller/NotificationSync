package com.matejdro.pebblenotificationcenter.notification

import android.app.PendingIntent
import android.content.res.Resources
import com.matejdro.pebble.bluetooth.common.di.WatchappConnectionScope
import com.matejdro.pebblenotificationcenter.bluetooth.SubmenuController
import com.matejdro.pebblenotificationcenter.bluetooth.SubmenuItem
import com.matejdro.pebblenotificationcenter.bluetooth.SubmenuType
import com.matejdro.pebblenotificationcenter.bluetooth.images.ImageSender
import com.matejdro.pebblenotificationcenter.notification.model.Action
import com.matejdro.pebblenotificationcenter.notification.model.isInMuteMenu
import com.matejdro.pebblenotificationcenter.notification.model.ProcessedNotification
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.RulesRepository
import com.matejdro.pebblenotificationcenter.rules.clearMasterSwitch
import com.matejdro.pebblenotificationcenter.rules.setAppRule
import com.matejdro.pebblenotificationcenter.rules.setChannelRule
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.submenus.ReplySubmenuPayload
import com.matejdro.pebblenotificationcenter.tasker.TaskerTaskStarter
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import logcat.logcat
import kotlin.time.Duration.Companion.minutes

@ContributesBinding(WatchappConnectionScope::class)
@Inject
class ActionHandlerImpl(
   private val notificationRepository: NotificationRepository,
   private val serviceController: NotificationServiceController,
   private val submenuController: SubmenuController,
   private val ruleResolver: RuleResolver,
   private val rulesRepository: RulesRepository,
   private val resources: Resources,
   private val pauseController: PauseController,
   private val imageSender: ImageSender,
   private val taskerTaskStarter: TaskerTaskStarter,
   private val actionOrderRepository: ActionOrderRepository,
) : ActionHandler {
   override suspend fun handleAction(notificationId: Int, actionId: Int): Boolean {
      val notification = notificationRepository.getNotification(notificationId)
      if (notification == null) {
         logcat { "Got action for unknown notificationId: $notificationId, skipping..." }
         return false
      }

      val action = notification.actions.firstOrNull { it.id == (actionId and ACTION_ID_MASK).toUByte() }
      if (action == null) {
         logcat { "Got action for unknown actionIndex: $actionId, notification has ${notification.actions.size} actions..." }
         return false
      }

      return handleAction(notification, action)
   }

   override suspend fun handleGroupAction(kind: Int, notificationIds: List<Int>): Boolean {
      val notifications = notificationIds.mapNotNull { notificationRepository.getNotification(it) }
      val first = notifications.firstOrNull() ?: return false
      logcat { "Handle group action $kind for ${notifications.size} notifications" }

      when (kind) {
         GROUP_ACTION_DISMISS -> {
            // Android refuses to cancel ongoing notifications; they stay on the phone and the watch
            notifications.filterNot { it.systemData.isOngoing }
               .forEach { serviceController.cancelNotification(it.systemData.key) }
         }

         GROUP_ACTION_DISMISS_FROM_WATCH -> {
            notifications.forEach { serviceController.dismissFromWatch(it.bucketId) }
         }

         GROUP_ACTION_MUTE_APP -> {
            // The watch always offers "mute", so an app that is already muted must not be toggled back on
            if (!pauseController.computePauseStatus(first.systemData).app) {
               pauseController.toggleAppPause(first.systemData)
            }
         }

         GROUP_ACTION_ALWAYS_MUTE_APP -> silenceApp(first)

         else -> return false
      }
      return true
   }

   private suspend fun handleAction(notification: ProcessedNotification, action: Action): Boolean {
      logcat { "Handle action: $action" }
      return when (action) {
         is Action.Dismiss -> {
            serviceController.cancelNotification(notification.systemData.key)
         }

         is Action.DismissFromWatch -> {
            serviceController.dismissFromWatch(notification.bucketId)
         }

         is Action.Native -> {
            serviceController.triggerAction(action.intent)
         }

         is Action.Reply -> {
            handleReplyAction(action, notification)
         }

         is Action.PauseApp -> {
            pauseController.toggleAppPause(notification.systemData)
            true
         }

         is Action.PauseConversation -> {
            pauseController.toggleConversationPause(notification.systemData)
            true
         }

         is Action.SilenceApp -> {
            silenceApp(notification)
         }

         is Action.MuteChannel -> {
            toggleChannelMute(notification, action)
         }

         is Action.HideChannel -> {
            showHideConfirmation(notification, SubmenuType.HIDE_CHANNEL_CONFIRM, action.channelName, action)
         }

         is Action.HideApp -> {
            val appName = notification.systemData.title.ifBlank { notification.systemData.pkg }
            showHideConfirmation(notification, SubmenuType.HIDE_APP_CONFIRM, appName, action)
         }

         is Action.MuteMenu -> {
            showMuteMenu(notification)
         }

         is Action.Snooze -> {
            handleSnoozeAction(notification)
         }

         is Action.ShowImage -> {
            handleShowImageAction(notification)
         }

         is Action.TaskerTask -> {
            taskerTaskStarter.startTask(action.title, notification.systemData)
         }
      }
   }

   private suspend fun handleReplyAction(
      action: Action.Reply,
      notification: ProcessedNotification,
   ): Boolean {
      val voiceItem = if (action.allowFreeFormInput) {
         listOf(
            SubmenuItem(
               resources.getString(R.string.voice),
               ReplySubmenuPayload("", action.intent as PendingIntent, action.remoteInputResultKey),
               voiceInput = true
            )
         )
      } else {
         emptyList()
      }

      val userTexts = if (action.allowFreeFormInput) {
         val preferences = ruleResolver.resolveRules(notification.systemData).preferences
         preferences[RuleOption.replyCannedTexts]
      } else {
         emptyList()
      }

      val cannedTexts = userTexts + action.cannedTexts
      val listItems = voiceItem + cannedTexts.map { cannedText ->
         SubmenuItem(
            cannedText,
            ReplySubmenuPayload(cannedText, action.intent as PendingIntent, action.remoteInputResultKey)
         )
      }

      submenuController.showSubmenuOnTheWatch(
         notification.bucketId.toUByte(),
         SubmenuType.REPLY_ANSWERS,
         listItems
      )

      return true
   }

   private suspend fun silenceApp(notification: ProcessedNotification): Boolean {
      rulesRepository.setAppRule(
         notification.systemData.pkg,
         notification.systemData.title.ifBlank { notification.systemData.pkg },
         MasterSwitch.MUTE,
      )
      return true
   }

   private suspend fun toggleChannelMute(notification: ProcessedNotification, action: Action.MuteChannel): Boolean {
      val pkg = notification.systemData.pkg
      if (action.muted) {
         rulesRepository.clearMasterSwitch(pkg, channelId = action.channelId)
      } else {
         val appName = notification.systemData.title.ifBlank { pkg }
         rulesRepository.setChannelRule(pkg, "$appName: ${action.channelName}", action.channelId, MasterSwitch.MUTE)
      }
      // Rule changes are not watched: re-check the notifications so the title flips and the mute applies
      serviceController.resyncActiveNotifications()
      return true
   }

   private suspend fun showHideConfirmation(
      notification: ProcessedNotification,
      type: SubmenuType,
      name: String,
      action: Action,
   ): Boolean {
      // Cancel comes first, so a second press of Select doesn't hide anything
      submenuController.showSubmenuOnTheWatch(
         notification.bucketId.toUByte(),
         type,
         listOf(
            SubmenuItem(resources.getString(R.string.cancel), Unit),
            SubmenuItem(resources.getString(R.string.hide_channel_confirm, name), action),
         )
      )
      return true
   }

   private suspend fun showMuteMenu(notification: ProcessedNotification): Boolean {
      val members = actionOrderRepository.sort(notification.actions.filterNot { it is Action.MuteMenu })
         .filter { it.isInMuteMenu() }
      submenuController.showSubmenuOnTheWatch(
         notification.bucketId.toUByte(),
         SubmenuType.MUTE_MENU,
         members.map { SubmenuItem(it.title, it.id) }
      )
      return true
   }

   private suspend fun handleSnoozeAction(notification: ProcessedNotification): Boolean {
      val preferences = ruleResolver.resolveRules(notification.systemData).preferences

      val listItems = preferences[RuleOption.snoozeIntervals].map { snoozeMinutes ->
         SubmenuItem(
            resources.getString(R.string.minutes_suffix_short, snoozeMinutes),
            snoozeMinutes.minutes
         )
      }

      submenuController.showSubmenuOnTheWatch(
         notification.bucketId.toUByte(),
         SubmenuType.SNOOZE,
         listItems
      )

      return true
   }

   private suspend fun handleShowImageAction(notification: ProcessedNotification): Boolean {
      val image = notification.systemData.largeImage ?: return false
      imageSender.showImageOnTheWatch(image)
      return true
   }
}

// The top bits only tell the watch that the action dismisses or opens a submenu; they are not part of the id.
private const val ACTION_ID_MASK = 0x3F

// Same numbers as the watch's group_actions.h
private const val GROUP_ACTION_DISMISS = 0
private const val GROUP_ACTION_DISMISS_FROM_WATCH = 1
private const val GROUP_ACTION_MUTE_APP = 2
private const val GROUP_ACTION_ALWAYS_MUTE_APP = 3
