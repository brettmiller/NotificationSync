package com.matejdro.pebblenotificationcenter.notification.history

import android.content.Context
import com.matejdro.pebblenotificationcenter.history.HistoryEntry
import com.matejdro.pebblenotificationcenter.history.HistoryRepository
import com.matejdro.pebblenotificationcenter.notification.MasterSwitchRule
import com.matejdro.pebblenotificationcenter.notification.NotificationServiceController
import com.matejdro.pebblenotificationcenter.notification.R
import com.matejdro.pebblenotificationcenter.notification.model.ParsedNotification
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import si.inova.kotlinova.core.time.TimeProvider

interface HistoryInserter {
   suspend fun insertHistoryEntry(
      notification: ParsedNotification,
      affectedRules: List<String>,
      hideReason: HideReason?,
      muteReason: MuteReason?,
      masterSwitchRule: MasterSwitchRule?,
   )
}

@Inject
@ContributesBinding(AppScope::class)
class HistoryInserterImpl(
   private val historyRepository: HistoryRepository,
   private val context: Context,
   private val timeProvider: TimeProvider,
   private val notificationServiceController: NotificationServiceController,
) : HistoryInserter {
   override suspend fun insertHistoryEntry(
      notification: ParsedNotification,
      affectedRules: List<String>,
      hideReason: HideReason?,
      muteReason: MuteReason?,
      masterSwitchRule: MasterSwitchRule?,
   ) {
      historyRepository.addHistoryEntry(
         HistoryEntry(
            notificationTitle = notification.title,
            notificationSubtitle = notification.subtitle,
            time = timeProvider.currentInstant(),
            affectedRules = affectedRules,
            muteReason = muteReason?.getDescription(notification, masterSwitchRule),
            hideReason = hideReason?.getDescription(notification, masterSwitchRule),
            // Our own notifications that get this far are test notifications, which carry made-up app names:
            // without a package they never become a Rules row or a target for a rule.
            packageName = notification.pkg.takeIf { it != context.packageName },
            channelId = notification.channel,
            channelGroupId = notification.channelGroup,
         )
      )
   }

   private fun MuteReason.getDescription(notification: ParsedNotification, masterSwitchRule: MasterSwitchRule?): String {
      return when (this) {
         MuteReason.APP_STARTUP -> context.getString(R.string.reason_app_startup)
         MuteReason.WATCH_MUTE -> context.getString(R.string.reason_watch_mute)
         MuteReason.PAUSE -> context.getString(R.string.reason_paused)
         MuteReason.MASTER_SWITCH -> describeMasterSwitch(notification, masterSwitchRule, muted = true)
         MuteReason.SILENT_NOTIFICATION -> context.getString(R.string.reason_silent_notification)
         MuteReason.DO_NOT_DISTURB -> context.getString(R.string.reason_dnd)
         MuteReason.IDENTICAL_TEXT -> context.getString(R.string.reason_identical)
         MuteReason.ALERT_ONCE -> context.getString(R.string.reason_alert_once)
         MuteReason.PHONE_UNLOCKED -> context.getString(R.string.reason_phone_unlocked)
      }
   }

   private fun HideReason.getDescription(notification: ParsedNotification, masterSwitchRule: MasterSwitchRule?): String {
      return when (this) {
         HideReason.MASTER_SWITCH -> describeMasterSwitch(notification, masterSwitchRule, muted = false)
         HideReason.ONGOING_NOTIFICATION -> context.getString(R.string.reason_ongoing)
         HideReason.GROUP_SUMMARY_NOTIFICATION -> context.getString(R.string.reason_group_summary)
         HideReason.LOCAL_ONLY_NOTIFICATION -> context.getString(R.string.reason_local_only)
         HideReason.MEDIA_NOTIFICATION -> context.getString(R.string.reason_media)
         HideReason.PHONE_UNLOCKED -> context.getString(R.string.reason_phone_unlocked)
         HideReason.APP_PAUSED -> context.getString(R.string.reason_app_paused)
         HideReason.CATEGORY_OFF -> context.getString(R.string.reason_category_off)
         HideReason.DISMISSED_FROM_WATCH -> context.getString(R.string.reason_dismissed_from_watch)
         HideReason.PEBBLE_APP_INTERNAL -> context.getString(R.string.reason_pebble_app_internal)
      }
   }

   private fun describeMasterSwitch(
      notification: ParsedNotification,
      masterSwitchRule: MasterSwitchRule?,
      muted: Boolean,
   ): String {
      fun string(mutedId: Int, hiddenId: Int, vararg args: Any) = context.getString(if (muted) mutedId else hiddenId, *args)

      return when (masterSwitchRule) {
         null -> context.getString(R.string.reason_master_switch)
         MasterSwitchRule.Default -> string(R.string.reason_muted_by_default, R.string.reason_hidden_by_default)
         MasterSwitchRule.App -> string(R.string.reason_muted_by_app_rule, R.string.reason_hidden_by_app_rule, notification.title)
         MasterSwitchRule.ChannelGroup -> {
            val groupId = notification.channelGroup.orEmpty()
            val group = notificationServiceController.getNotificationChannelGroups(notification.pkg)
               .firstOrNull { it.id == groupId }
            val name = group?.title.nameOr(groupId)
            string(R.string.reason_muted_by_group_rule, R.string.reason_hidden_by_group_rule, name)
         }

         MasterSwitchRule.Channel -> {
            val channelId = notification.channel.orEmpty()
            val channel = notificationServiceController.getNotificationChannels(notification.pkg)
               .firstOrNull { it.id == channelId }
            val name = channel?.title.nameOr(channelId)
            string(R.string.reason_muted_by_channel_rule, R.string.reason_hidden_by_channel_rule, name)
         }

         is MasterSwitchRule.Named -> string(R.string.reason_muted_by_rule, R.string.reason_hidden_by_rule, masterSwitchRule.name)
      }
   }
}

private fun String?.nameOr(id: String): String = this?.ifBlank { null } ?: id
