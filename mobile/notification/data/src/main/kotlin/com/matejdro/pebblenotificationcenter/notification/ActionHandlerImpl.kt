package com.matejdro.pebblenotificationcenter.notification

import android.app.PendingIntent
import android.content.res.Resources
import com.matejdro.pebble.bluetooth.common.di.WatchappConnectionScope
import com.matejdro.pebblenotificationcenter.bluetooth.SubmenuController
import com.matejdro.pebblenotificationcenter.bluetooth.SubmenuItem
import com.matejdro.pebblenotificationcenter.bluetooth.SubmenuType
import com.matejdro.pebblenotificationcenter.bluetooth.images.ImageSender
import com.matejdro.pebblenotificationcenter.notification.model.Action
import com.matejdro.pebblenotificationcenter.notification.model.ProcessedNotification
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.RulesRepository
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.setTo
import com.matejdro.pebblenotificationcenter.submenus.ReplySubmenuPayload
import com.matejdro.pebblenotificationcenter.tasker.TaskerTaskStarter
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first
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
) : ActionHandler {
   override suspend fun handleAction(notificationId: Int, actionId: Int): Boolean {
      val notification = notificationRepository.getNotification(notificationId)
      if (notification == null) {
         logcat { "Got action for unknown notificationId: $notificationId, skipping..." }
         return false
      }

      // The top bit only tells the watch that the action dismisses; it is not part of the id.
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
            notifications.forEach { notificationRepository.dismissFromWatch(it.bucketId) }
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
            notificationRepository.dismissFromWatch(notification.bucketId)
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
      val appRuleId = rulesRepository.getAll()
         .first()
         .data
         .orEmpty()
         .firstOrNull { rule ->
            val preferences = rulesRepository.getRulePreferences(rule.id).first()
            preferences[RuleOption.conditionAppPackage] == notification.systemData.pkg &&
               preferences[RuleOption.conditionNotificationChannels].isEmpty()
         }
         ?.id
         ?: rulesRepository.insert(notification.systemData.title.ifBlank { notification.systemData.pkg })

      rulesRepository.updateRulePreferences(
         appRuleId,
         RuleOption.conditionAppPackage setTo notification.systemData.pkg,
         RuleOption.conditionNotificationChannels setTo emptySet(),
         RuleOption.masterSwitch setTo MasterSwitch.MUTE,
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

private const val ACTION_ID_MASK = 0x7F

// Same numbers as the watch's group_actions.h
private const val GROUP_ACTION_DISMISS = 0
private const val GROUP_ACTION_DISMISS_FROM_WATCH = 1
private const val GROUP_ACTION_MUTE_APP = 2
private const val GROUP_ACTION_ALWAYS_MUTE_APP = 3
