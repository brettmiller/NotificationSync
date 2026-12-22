@file:Suppress("LongMethod")

package com.matejdro.pebblenotificationcenter.notification

import android.app.Notification
import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.matejdro.pebblenotificationcenter.bluetooth.WatchSyncer
import com.matejdro.pebblenotificationcenter.bluetooth.WatchappOpenController
import com.matejdro.pebblenotificationcenter.bluetooth.StockNotificationAction
import com.matejdro.pebblenotificationcenter.common.di.AndroidVersion
import com.matejdro.pebblenotificationcenter.notification.history.HideReason
import com.matejdro.pebblenotificationcenter.notification.history.HistoryInserter
import com.matejdro.pebblenotificationcenter.notification.history.MuteReason
import com.matejdro.pebblenotificationcenter.notification.model.Action
import com.matejdro.pebblenotificationcenter.notification.model.ParsedNotification
import com.matejdro.pebblenotificationcenter.notification.model.PauseStatus
import com.matejdro.pebblenotificationcenter.notification.model.ProcessedNotification
import com.matejdro.pebblenotificationcenter.notification.model.SHADE_CATEGORY_NEWS
import com.matejdro.pebblenotificationcenter.notification.model.SHADE_CATEGORY_PROMOTIONS
import com.matejdro.pebblenotificationcenter.notification.model.SHADE_CATEGORY_SOCIAL
import com.matejdro.pebblenotificationcenter.notification.model.SHADE_CATEGORY_SUGGESTED
import com.matejdro.pebblenotificationcenter.notification.model.any
import com.matejdro.pebblenotificationcenter.notification.utils.parseVibrationPattern
import com.matejdro.pebblenotificationcenter.rules.GlobalPreferenceKeys
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.set
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import dispatch.core.DefaultCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import logcat.logcat
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class NotificationProcessor(
   private val context: Context,
   private val watchSyncer: WatchSyncer,
   private val openController: WatchappOpenController,
   private val ruleResolver: RuleResolver,
   private val globalPreferenceStore: DataStore<Preferences>,
   private val pauseController: PauseController,
   private val historyInserter: HistoryInserter,
   private val phoneStateDetector: PhoneStateDetector,
   private val defaultScope: DefaultCoroutineScope,
   private val serviceController: NotificationServiceController,
   @AndroidVersion
   private val androidVersion: Int,
) : NotificationRepository {
   private val notifications = ConcurrentHashMap<Int, ProcessedNotification>()

   // When each notification last popped the watch app open, and which of those have since been removed. An app
   // that removes and re-posts the same notification every few seconds would otherwise keep pulling you out of
   // whatever you're doing on the watch. (Updating a notification in place, as chat apps do, isn't affected.)
   private val lastPopUpByKey = ConcurrentHashMap<String, Long>()
   private val removedSincePopUp = ConcurrentHashMap.newKeySet<String>()
   private val notificationIdsByKeys = ConcurrentHashMap<String, Int>()
   private val appliedSettings = ConcurrentHashMap<String, Pair<Preferences, Int>>()

   // Notifications left off the watch (with the rules they were judged by), so reconciles can skip them cheaply.
   private val hiddenNotifications = ConcurrentHashMap<String, Pair<ParsedNotification, Preferences>>()

   // Copies of notifications dismissed from the watch, so a compact re-post merges the same richer fields before it
   // is compared. Only since the app started; the saved hashes alone carry dismissals across restarts.
   private val dismissedFromWatchCopies = ConcurrentHashMap<String, ParsedNotification>()

   // Resyncs re-post every active notification (with suppressVibration). Those are not new notifications and
   // must not be written to history again, otherwise history fills with duplicates and the per-app counts on the
   // Notifications tab keep changing, which makes the app list jump around.
   private val historyLoggedKeys = object : LinkedHashMap<String, Unit>() {
      override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?): Boolean {
         return size > MAX_HISTORY_LOGGED_KEYS
      }
   }

   private suspend fun insertHistoryOnce(
      key: String,
      suppressVibration: Boolean,
      insert: suspend () -> Unit,
   ) {
      val alreadyLogged = synchronized(historyLoggedKeys) { historyLoggedKeys.containsKey(key) }
      if (suppressVibration && alreadyLogged) {
         return
      }
      synchronized(historyLoggedKeys) { historyLoggedKeys[key] = Unit }
      insert()
   }

   private val nextVibration: AtomicReference<PendingVibration?> = AtomicReference(null)

   init {
      defaultScope.launch {
         // Grouping and category choices change how every notification is sent (or whether it is): send them all
         // again, in order with everything else.
         globalPreferenceStore.data
            .map { preferences -> WATCH_LAYOUT_KEYS.map { preferences[it] } }
            .distinctUntilChanged()
            .drop(1)
            .collect {
               watchSyncer.invalidateEncodings()
               NotificationService.instance?.requestReconcile()
            }
      }
      defaultScope.launch {
         watchSyncer.stockNotificationActions.collect { action ->
            try {
               when (action) {
                  is StockNotificationAction.Dismiss -> {
                     val service = NotificationService.instance
                     val cancelledOnPhone = service != null && service.isListenerBound &&
                        service.cancelIfActive(action.key)
                     if (!cancelledOnPhone) {
                        // No listener to report the removal back, or it is already gone from the phone.
                        onNotificationDismissed(action.key)
                     }
                     // Otherwise Android reports the removal through the listener, which updates the mirror in
                     // order with everything else. Ongoing notifications cannot be dismissed and stay.
                  }
               }
            } catch (e: CancellationException) {
               throw e
            } catch (e: Exception) {
               logcat { "Stock dismiss failed: $e" }
            }
         }
      }
   }

   suspend fun onNotificationPosted(
      parsedNotification: ParsedNotification,
      suppressVibration: Boolean = false,
      rules: RuleSnapshot? = null,
   ) {
      val previousNotification = notificationIdsByKeys[parsedNotification.key]?.let { notifications[it] }
      val notification = parsedNotification.withRicherFieldsFrom(
         previousNotification?.systemData ?: dismissedFromWatchCopies[parsedNotification.key]
      )
      val resolvedRules = if (rules != null) {
         ruleResolver.resolveRules(notification, rules)
      } else {
         ruleResolver.resolveRules(notification)
      }
      val dismissedHash = dismissedFromWatchHash(notification.key)
      if (dismissedHash != null) {
         if (dismissedHash == notification.withRegexesReplaced(resolvedRules.preferences).contentHash()) {
            // Dismissed from the watch and unchanged: it stays off, with no sync, buzz or pop-up.
            return
         }
         forgetDismissedFromWatch { it != notification.key }
      }
      // Read once, before syncing: a wipe that happens meanwhile must make the next reconcile send this again.
      val mirrorGeneration = watchSyncer.mirrorGeneration
      if (suppressVibration && previousNotification != null &&
         appliedSettings[notification.key] == (resolvedRules.preferences to mirrorGeneration) &&
         previousNotification.systemData.isSameContentAs(notification, resolvedRules.preferences)
      ) {
         // A reconcile found this notification exactly as the watch already has it: nothing to send.
         return
      }
      if (suppressVibration && previousNotification == null &&
         hiddenNotifications[notification.key]?.let { (hidden, preferences) ->
            preferences == resolvedRules.preferences && hidden.isSameContentAs(notification, preferences)
         } == true
      ) {
         // A reconcile found a hidden notification (ongoing, summary, hidden app...) unchanged: still hidden.
         return
      }
      val affectedRules = resolvedRules.involvedRules
      val settings = resolvedRules.preferences
      logcat { "Notification ${notification.key} rules: $affectedRules" }
      if (!suppressVibration) {
         for (setting in settings.asMap()) {
            logcat { "   ${setting.key} = ${setting.value}" }
         }
      }

      val hideReason = shouldHide(notification, settings) ?: categoryHideReason(notification)
      if (hideReason != null) {
         insertHistoryOnce(notification.key, suppressVibration) {
            historyInserter.insertHistoryEntry(
               notification,
               affectedRules,
               hideReason,
               null,
               resolvedRules.masterSwitchRule,
            )
         }
         onNotificationDismissed(notification.key)
         hiddenNotifications[notification.key] = notification to settings
         return
      }


      val isUpdate = previousNotification != null
      val pauseStatusBeforeInsert = pauseController.computePauseStatus(notification)
      if (!isUpdate) {
         pauseController.onNewNotification(notification, settings)
      }
      val pauseStatus = pauseController.computePauseStatus(notification)

      val regexReplacedParsedNotification = notification.withRegexesReplaced(settings)

      // Built from the stored copy, because a later pause change rebuilds the mute titles from that copy's app name
      val channelMuted = settings[RuleOption.masterSwitch] == MasterSwitch.MUTE &&
         resolvedRules.masterSwitchRule == MasterSwitchRule.Channel
      val actions = processActions(regexReplacedParsedNotification, pauseStatus, settings, channelMuted)

      val (muteReason, vibrationPattern) = getVibrationPattern(
         previousNotification,
         // Compared with the stored copy, which already has the replacements applied.
         regexReplacedParsedNotification,
         suppressVibration,
         settings,
         pauseStatusBeforeInsert,
         resolvedRules.hasExplicitShowRule,
      )

      val initialProcessedNotification = ProcessedNotification(
         regexReplacedParsedNotification,
         0,
         actions,
         unread = if (suppressVibration && previousNotification != null) previousNotification.unread else !suppressVibration,
         paused = pauseStatus,
         vibrated = if (suppressVibration && previousNotification != null) {
            previousNotification.vibrated
         } else {
            vibrationPattern != null
         }
      )
      val bucketId = watchSyncer.syncNotification(initialProcessedNotification, settings)

      val processedNotification = initialProcessedNotification.copy(bucketId = bucketId)

      logcat {
         "Notification flags: " +
            "suppress=$suppressVibration " +
            "silent=${parsedNotification.isSilent} " +
            "dnd=${parsedNotification.isFilteredByDoNotDisturb}"
      }
      if (previousNotification != null && previousNotification.bucketId != bucketId) {
         notifications.remove(previousNotification.bucketId)
      }
      notifications[bucketId] = processedNotification
      notificationIdsByKeys[notification.key] = bucketId
      hiddenNotifications.remove(notification.key)
      appliedSettings[notification.key] = settings to mirrorGeneration
      if (vibrationPattern != null && !usingStockPebbleOsNotifications() &&
         globalPreferenceStore.data.first()[GlobalPreferenceKeys.popUpOnWatch]
      ) {
         logcat { "Vibrating with ${vibrationPattern.contentToString()}" }
         // Every bucket that buzzed before the watch heard about it stays queued, so none is skipped in a burst.
         nextVibration.updateAndGet { pending ->
            val earlier = pending?.takeIf { it.isFresh() }?.bucketIds.orEmpty() - bucketId
            PendingVibration(vibrationPattern, earlier + bucketId, System.currentTimeMillis())
         }
         val now = System.currentTimeMillis()
         val lastPopUp = lastPopUpByKey[notification.key]
         val reposted = removedSincePopUp.remove(notification.key)
         if (reposted && lastPopUp != null && now - lastPopUp < REPEAT_POP_UP_COOLDOWN_MILLIS) {
            logcat { "${notification.key} was removed and re-posted ${now - lastPopUp}ms after popping up; not opening again" }
         } else {
            lastPopUpByKey[notification.key] = now
            if (lastPopUpByKey.size > MAX_POP_UP_KEYS) {
               lastPopUpByKey.entries.removeIf { now - it.value >= REPEAT_POP_UP_COOLDOWN_MILLIS }
               removedSincePopUp.retainAll(lastPopUpByKey.keys)
            }
            openController.setNextWatchappOpenNotificationBucket(bucketId)
            openController.openWatchapp()
         }
      }

      insertHistoryOnce(notification.key, suppressVibration) {
         historyInserter.insertHistoryEntry(
            regexReplacedParsedNotification,
            affectedRules,
            null,
            muteReason,
            resolvedRules.masterSwitchRule,
         )
      }
   }

   private fun ParsedNotification.withRegexesReplaced(settings: Preferences): ParsedNotification {
      val regexesToReplace = settings[RuleOption.regexReplacements]
      return copy(
         title = replaceRegexes(title, regexesToReplace),
         subtitle = replaceRegexes(subtitle, regexesToReplace),
         body = replaceRegexes(body, regexesToReplace),
      )
   }

   /**
    * `this` is the stored copy (replacements applied), [fresh] a new parse of the same notification.
    */
   private fun ParsedNotification.isSameContentAs(fresh: ParsedNotification, settings: Preferences): Boolean {
      return contentFields() == fresh.withRegexesReplaced(settings).contentFields()
   }

   private fun ParsedNotification.contentFields(): List<Any?> = listOf(
      title,
      subtitle,
      body,
      timestamp,
      isSilent,
      isFilteredByDoNotDisturb,
      isSuspended,
      isOngoing,
      channel,
      shadeSection,
      shadeCategory,
      groupKey,
      largeImage == null,
      nativeActions.map { it.text to it.remoteInputResultKey },
   )

   // Saved across restarts, so built from toString() (stable between runs) rather than hashCode().
   private fun ParsedNotification.contentHash(): Int = contentFields().toString().hashCode()

   private fun ParsedNotification.withRicherFieldsFrom(previous: ParsedNotification?): ParsedNotification {
      if (previous == null) {
         return this
      }

      val sameConversation = pkg == previous.pkg && title == previous.title && subtitle == previous.subtitle
      val compactPrefix = body.isNotBlank() && previous.body.length > body.length && previous.body.startsWith(body)
      val lostRichActions = nativeActions.isEmpty() && previous.nativeActions.isNotEmpty()
      // A compact snapshot can omit expanded text and reply actions. Preserve them only when its content is
      // demonstrably the same prefix; unrelated shorter messages and photo replacements remain authoritative.
      val usePreviousDetails = sameConversation && compactPrefix && largeImage == null &&
         (timestamp == previous.timestamp || lostRichActions)
      return copy(
         body = if (usePreviousDetails) previous.body else body,
         nativeActions = if (usePreviousDetails && nativeActions.isEmpty()) previous.nativeActions else nativeActions,
         iconDrawable = iconDrawable ?: previous.iconDrawable,
      )
   }

   /** Android 16 categories the user turned off for the watch. */
   private suspend fun categoryHideReason(notification: ParsedNotification): HideReason? {
      val key = when (notification.shadeCategory) {
         SHADE_CATEGORY_SUGGESTED -> GlobalPreferenceKeys.watchShowSuggested
         SHADE_CATEGORY_PROMOTIONS -> GlobalPreferenceKeys.watchShowPromotions
         SHADE_CATEGORY_NEWS -> GlobalPreferenceKeys.watchShowNews
         SHADE_CATEGORY_SOCIAL -> GlobalPreferenceKeys.watchShowSocial
         else -> return null
      }
      if (notification.forceVibrate || globalPreferenceStore.data.first()[key]) {
         return null
      }
      logcat { "Hiding: category turned off" }
      return HideReason.CATEGORY_OFF
   }

   private fun shouldHide(
      notification: ParsedNotification,
      preferences: Preferences,
   ): HideReason? {
      if (notification.forceVibrate) {
         logcat { "Force notification: always show" }
         return null
      }

      if (preferences[RuleOption.masterSwitch] == MasterSwitch.HIDE) {
         logcat { "Hiding: master switch is hidden" }
         return HideReason.MASTER_SWITCH
      }

      if (notification.isSuspended) {
         // Paused by Digital Wellbeing or a Focus mode: the phone hides it from the shade, so the mirror does too.
         logcat { "Hiding: app paused on the phone" }
         return HideReason.APP_PAUSED
      }

      if (notification.isPebbleAppInternal()) {
         // The Pebble app's service notifications are about the watch itself, and it shows permission requests
         // on the watch already. Mirroring a request popped this app over the watch app that asked, which
         // re-posted the request, in a loop.
         logcat { "Hiding: Pebble app's own notification" }
         return HideReason.PEBBLE_APP_INTERNAL
      }

      // Some apps (Todoist) post reminders as ongoing. Keyed on category, never the free-form tag.
      if (notification.isOngoing &&
         notification.category != Notification.CATEGORY_REMINDER &&
         preferences[RuleOption.hideOngoingNotifications]
      ) {
         logcat { "Hiding: ongoing" }
         return HideReason.ONGOING_NOTIFICATION
      }

      // The phone never shows a summary's text, only its children.
      if (notification.groupSummary) {
         logcat { "Hiding: group summary" }
         return HideReason.GROUP_SUMMARY_NOTIFICATION
      }

      if (notification.localOnly && preferences[RuleOption.hideLocalOnlyNotifications]) {
         logcat { "Hiding: local only" }
         return HideReason.LOCAL_ONLY_NOTIFICATION
      }

      if (notification.media && preferences[RuleOption.hideMediaNotifications]) {
         logcat { "Hiding: media" }
         return HideReason.MEDIA_NOTIFICATION
      }

      return null
   }

   private suspend fun shouldSkipBecausePhoneUnlocked(): Boolean {
      return globalPreferenceStore.data.first()[GlobalPreferenceKeys.skipNotificationsWhenPhoneUnlocked] &&
         phoneStateDetector.isPhoneUnlocked()
   }

   private suspend fun usingStockPebbleOsNotifications(): Boolean {
      return globalPreferenceStore.data.first()[GlobalPreferenceKeys.stockPebbleOsNotifications]
   }

   @Suppress("CyclomaticComplexMethod", "CognitiveComplexMethod") // Lots of successive checks
   private suspend fun getVibrationPattern(
      previousNotification: ProcessedNotification?,
      notification: ParsedNotification,
      suppressVibration: Boolean,
      preferences: Preferences,
      pausedBeforeInsert: PauseStatus,
      hasExplicitShowRule: Boolean,
   ): Pair<MuteReason?, IntArray?> {
      val pattern = (
         notification.overrideVibrationPattern.takeIf { preferences[RuleOption.useNotificationVibrationPattern] }
            ?: parseVibrationPattern(preferences[RuleOption.vibrationPattern])
            ?: error("Invalid vibration pattern '${preferences[RuleOption.vibrationPattern]}'")
         )
         .map { it.toInt() }
         .toIntArray()

      if (notification.forceVibrate) {
         logcat { "Force notification: always vibrate" }
         return null to pattern
      }

      if (!suppressVibration && shouldSkipBecausePhoneUnlocked()) {
         // The user is looking at the phone: mirror it, but don't buzz the watch. (Leaving it out of the mirror
         // made the watch list notifications whose details and actions the phone then refused.)
         logcat { "Not vibrating: phone is unlocked" }
         return MuteReason.PHONE_UNLOCKED to null
      }

      if (suppressVibration) {
         logcat { "Not vibrating: suppressVibration flag" }
         return MuteReason.APP_STARTUP to null
      }

      if (globalPreferenceStore.data.first()[GlobalPreferenceKeys.muteWatch]) {
         logcat { "Not vibrating: watch muted" }
         return MuteReason.WATCH_MUTE to null
      }

      if (pausedBeforeInsert.any) {
         logcat { "Not vibrating: paused" }
         return MuteReason.PAUSE to null
      }

      if (preferences[RuleOption.masterSwitch] == MasterSwitch.MUTE) {
         logcat { "Not vibrating: master switch" }
         return MuteReason.MASTER_SWITCH to null
      }

      if (notification.isSilent && preferences[RuleOption.muteSilentNotifications] && !hasExplicitShowRule) {
         logcat { "Not vibrating: silent notification" }
         return MuteReason.SILENT_NOTIFICATION to null
      }

      if (notification.isFilteredByDoNotDisturb && preferences[RuleOption.muteDndNotifications]) {
         logcat { "Not vibrating: DND filter" }
         return MuteReason.DO_NOT_DISTURB to null
      }

      if (previousNotification != null && notification.onlyAlertOnce) {
         // Android only alerts for the first post of these (live scores, delivery status, edited messages).
         logcat { "Not vibrating: update of an alert-once notification" }
         return MuteReason.ALERT_ONCE to null
      }

      val identicalText = previousNotification != null &&
         previousNotification.systemData.title == notification.title &&
         previousNotification.systemData.subtitle == notification.subtitle &&
         previousNotification.systemData.body == notification.body

      if (identicalText && preferences[RuleOption.muteIdenticalNotifications]) {
         logcat { "Not vibrating: identical text notification" }
         return MuteReason.IDENTICAL_TEXT to null
      }

      return null to pattern
   }

   @Suppress("CognitiveComplexMethod") // A bunch of ifs for separate actions. Clearer when left together.
   private fun processActions(
      parsedNotification: ParsedNotification,
      pauseStatus: PauseStatus,
      settings: Preferences,
      channelMuted: Boolean,
   ): List<Action> {
      val ncActions = buildList {
         add(Action.Dismiss(title = context.getString(R.string.dismiss), id = size.toUByte()))
         add(Action.DismissFromWatch(title = context.getString(R.string.dismiss_from_watch), id = size.toUByte()))

         if (androidVersion >= Build.VERSION_CODES.O) {
            add(Action.Snooze(title = context.getString(R.string.snooze), id = size.toUByte()))
         }

         if (parsedNotification.largeImage != null) {
            add(Action.ShowImage(title = context.getString(R.string.show_image), id = size.toUByte()))
         }

         if (!DIAGNOSTIC_COARSE_NOTIFICATION_ACTIONS_ONLY) {
            for (taskerTask in settings[RuleOption.taskerTaskActions]) {
               add(Action.TaskerTask(taskerTask, size.toUByte()))
            }

            add(
               Action.PauseApp(title = pauseAppTitle(parsedNotification.title, pauseStatus.app), id = size.toUByte())
            )
            add(
               Action.PauseConversation(title = pauseConversationTitle(pauseStatus.conversation), id = size.toUByte())
            )
            if (settings[RuleOption.masterSwitch] != MasterSwitch.MUTE) {
               add(
                  Action.SilenceApp(
                     title = titleNamingApp(parsedNotification.title, R.string.silence_app_named, R.string.silence_app),
                     id = size.toUByte()
                  )
               )
            }
            val channel = parsedNotification.channel
            if (channel != null) {
               val name = serviceController.getNotificationChannels(parsedNotification.pkg)
                  .firstOrNull { it.id == channel }
                  ?.title
                  ?.ifBlank { null }
                  ?: channel
               val muteTitle = if (channelMuted) R.string.unmute_channel_named else R.string.mute_channel_named
               add(Action.MuteChannel(context.getString(muteTitle, name), size.toUByte(), channel, name, channelMuted))
               add(Action.HideChannel(context.getString(R.string.hide_channel_named, name), size.toUByte(), channel, name))
            }
            add(
               Action.HideApp(
                  title = titleNamingApp(parsedNotification.title, R.string.hide_app_named, R.string.hide_app),
                  id = size.toUByte()
               )
            )
            add(Action.MuteMenu(title = context.getString(R.string.mute_menu), id = size.toUByte()))
         }
      }

      val appActions = parsedNotification.nativeActions.mapIndexed { index, action ->
         val text = appActionTitle(action.text, parsedNotification.title, ncActions)

         val id = (ncActions.size + index).toUByte()

         val remoteInputResultKey = action.remoteInputResultKey
         if (remoteInputResultKey == null) {
            Action.Native(title = text, intent = action.pendingIntent, id)
         } else {
            Action.Reply(
               title = text,
               intent = action.pendingIntent,
               remoteInputResultKey = remoteInputResultKey,
               cannedTexts = action.cannedTexts,
               allowFreeFormInput = action.allowFreeFormInput,
               id = id
            )
         }
      }

      return ncActions + appActions
   }

   override suspend fun notifyPackagePauseStatusChanged(pkg: String) {
      val activeMatchingNotifications = getAllActiveNotifications().filter { it.systemData.pkg == pkg }
      for (notificationIterator in activeMatchingNotifications) {
         val newNotification = notifications.compute(notificationIterator.bucketId) { _, oldNotification ->
            if (oldNotification == null) {
               return@compute null
            }
            val newPaused = pauseController.computePauseStatus(oldNotification.systemData)

            if (newPaused != oldNotification.paused) {
               oldNotification.copy(
                  paused = newPaused,
                  actions = oldNotification.actions.renamePauseActions(oldNotification.systemData.title, newPaused)
               )
            } else {
               oldNotification
            }
         }
         if (newNotification != null) {
            notifications[newNotification.bucketId] = newNotification

            if (newNotification != notificationIterator) {
               val preferences = ruleResolver.resolveRules(newNotification.systemData).preferences
               watchSyncer.syncNotification(newNotification, preferences)
            }
         }
      }
   }

   override suspend fun dismissFromWatch(bucketId: Int): Boolean {
      val notification = notifications[bucketId]?.systemData ?: return false
      val affectedRules = ruleResolver.resolveRules(notification).involvedRules
      onNotificationDismissed(notification.key)
      // The stored copy already has the regex replacements applied, like a re-post is compared after them.
      val entry = "${notification.contentHash()}:${notification.key}"
      globalPreferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.dismissedFromWatch] += entry
      }
      dismissedFromWatchCopies[notification.key] = notification
      historyInserter.insertHistoryEntry(notification, affectedRules, HideReason.DISMISSED_FROM_WATCH, null, null)
      return true
   }

   private suspend fun dismissedFromWatchHash(key: String): Int? {
      return globalPreferenceStore.data.first()[GlobalPreferenceKeys.dismissedFromWatch]
         .firstOrNull { it.dismissedKey() == key }
         ?.substringBefore(':')
         ?.toIntOrNull()
   }

   private suspend fun forgetDismissedFromWatch(keep: (key: String) -> Boolean) {
      dismissedFromWatchCopies.keys.removeIf { !keep(it) }
      if (globalPreferenceStore.data.first()[GlobalPreferenceKeys.dismissedFromWatch].all { keep(it.dismissedKey()) }) {
         return
      }
      globalPreferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.dismissedFromWatch] =
            prefs[GlobalPreferenceKeys.dismissedFromWatch].filterTo(HashSet()) { keep(it.dismissedKey()) }
      }
   }

   private fun String.dismissedKey(): String = substringAfter(':')

   suspend fun onNotificationDismissed(key: String) {
      appliedSettings.remove(key)
      forgetDismissedFromWatch { it != key }
      if (lastPopUpByKey.containsKey(key)) {
         removedSincePopUp.add(key)
      }
      if (hiddenNotifications.remove(key) != null && notificationIdsByKeys[key] == null) {
         // Already judged hidden in this session, so it is not on the watch: nothing to delete there.
         return
      }
      val notificationId = notificationIdsByKeys.remove(key)
      if (notificationId != null) {
         val processedNotification = notifications.remove(notificationId)
         if (processedNotification != null) {
            pauseController.onNotificationDismissed(processedNotification.systemData)
         }
      }

      watchSyncer.clearNotification(key)
   }

   suspend fun onActiveNotificationsResynced(
      activeNotifications: List<ParsedNotification>,
      skippedKeys: Set<String> = emptySet(),
   ) {
      if (activeNotifications.isEmpty() && skippedKeys.isEmpty()) {
         onNotificationsCleared()
         return
      }

      val activeKeys = activeNotifications.mapTo(HashSet()) { it.key } + skippedKeys
      val missingKeys = notificationIdsByKeys.keys
         .filterNot { it in activeKeys }
         .toList()

      for (key in missingKeys) {
         onNotificationDismissed(key)
      }
      forgetDismissedFromWatch { it in activeKeys }

      // The watch mirror is saved, but which notification each entry belongs to is only remembered in memory
      // since the app started. Anything removed while the app wasn't running (an update or restart also removes
      // the app's own test notifications) would otherwise stay on the watch with no phone notification behind it,
      // so its actions could never work.
      val leftovers = watchSyncer.syncedNotificationKeys()
         .filterNot { it in activeKeys || notificationIdsByKeys.containsKey(it) }
      for (key in leftovers) {
         logcat { "Removing $key from the watch: no longer on the phone" }
         watchSyncer.clearNotification(key)
      }

      val rules = ruleResolver.snapshot()
      for (notification in activeNotifications) {
         onNotificationPosted(notification, suppressVibration = true, rules = rules)
      }
   }

   suspend fun onNotificationsCleared() {
      notifications.clear()
      notificationIdsByKeys.clear()
      appliedSettings.clear()
      hiddenNotifications.clear()
      forgetDismissedFromWatch { false }

      watchSyncer.clearAllNotifications()
   }

   override fun getNotification(bucketId: Int): ProcessedNotification? {
      return notifications[bucketId]
   }

   override fun getAllActiveNotifications(): Collection<ProcessedNotification> {
      return notifications.values.toList()
   }

   fun getNotificationByKey(key: String): ProcessedNotification? {
      return notificationIdsByKeys[key]?.let { notifications[it] }
   }

   override fun pollNextVibration(): NextVibration? {
      return nextVibration.getAndSet(null)?.current()
   }

   fun peekNextVibration(): IntArray? {
      return nextVibration.get()?.current()?.pattern
   }

   override fun resetNextVibration(value: NextVibration) {
      nextVibration.updateAndGet { pending ->
         if (pending == null || !pending.isFresh()) {
            PendingVibration(value.pattern, value.bucketIds, System.currentTimeMillis())
         } else {
            val merged = value.bucketIds - pending.bucketIds.toSet() + pending.bucketIds
            PendingVibration(pending.pattern, merged, pending.createdAtMillis)
         }
      }
   }

   private fun PendingVibration.isFresh(): Boolean {
      return System.currentTimeMillis() - createdAtMillis < PENDING_VIBRATION_MAX_AGE_MILLIS
   }

   /**
    * A buzz that could not be delivered stays pending only while its notifications are still there and recent;
    * otherwise a later, unrelated update (or reconnect) would buzz for something old or already dismissed.
    */
   private fun PendingVibration.current(): NextVibration? {
      if (!isFresh()) return null
      val live = bucketIds.filter { notifications.containsKey(it) }
      if (bucketIds.isNotEmpty() && live.isEmpty()) return null
      return NextVibration(pattern, live)
   }

   private class PendingVibration(val pattern: IntArray, val bucketIds: List<Int>, val createdAtMillis: Long)

   override suspend fun markAsRead(bucketId: Int) {
      logcat { "Marking $bucketId as read" }
      val notification = notifications.computeIfPresent(bucketId) { _, value ->
         value.copy(unread = false)
      } ?: return

      val preferences = ruleResolver.resolveRules(notification.systemData).preferences

      watchSyncer.prepareNotificationReadStatus(notification, preferences)
   }

   private fun List<Action>.renamePauseActions(appName: String, newPausedStatus: PauseStatus): List<Action> {
      val renamed = map { action ->
         when (action) {
            is Action.PauseApp -> action.copy(title = pauseAppTitle(appName, newPausedStatus.app))
            is Action.PauseConversation -> action.copy(title = pauseConversationTitle(newPausedStatus.conversation))
            else -> action
         }
      }

      // A mute title that just changed can now equal one of the app's own actions
      val ncActions = renamed.filter { it !is Action.Native && it !is Action.Reply }
      return renamed.map { action ->
         when (action) {
            is Action.Native -> action.copy(title = appActionTitle(action.title, appName, ncActions))
            is Action.Reply -> action.copy(title = appActionTitle(action.title, appName, ncActions))
            else -> action
         }
      }
   }

   private fun appActionTitle(title: String, appName: String, ncActions: List<Action>): String {
      if (ncActions.none { it.title == title }) return title
      return if (appName.isBlank()) {
         context.getString(R.string.app_suffix, title)
      } else {
         context.getString(R.string.app_suffix_named, title, appName)
      }
   }

   private fun pauseAppTitle(appName: String, paused: Boolean): String = if (paused) {
      titleNamingApp(appName, R.string.unpause_app_named, R.string.unpause_app)
   } else {
      titleNamingApp(appName, R.string.pause_app_named, R.string.pause_app)
   }

   private fun pauseConversationTitle(paused: Boolean): String =
      context.getString(if (paused) R.string.unpause_conversation else R.string.pause_conversation)

   private fun titleNamingApp(appName: String, @StringRes named: Int, @StringRes generic: Int): String =
      if (appName.isBlank()) context.getString(generic) else context.getString(named, appName)
}

private const val DIAGNOSTIC_COARSE_NOTIFICATION_ACTIONS_ONLY = false
private const val MAX_HISTORY_LOGGED_KEYS = 500
private const val PENDING_VIBRATION_MAX_AGE_MILLIS = 60_000L

private val WATCH_LAYOUT_KEYS = listOf(
   GlobalPreferenceKeys.watchGroupSections,
   GlobalPreferenceKeys.watchStackApps,
   GlobalPreferenceKeys.watchShowSuggested,
   GlobalPreferenceKeys.watchShowPromotions,
   GlobalPreferenceKeys.watchShowNews,
   GlobalPreferenceKeys.watchShowSocial,
)

private const val REPEAT_POP_UP_COOLDOWN_MILLIS = 60_000L
private const val MAX_POP_UP_KEYS = 200

/** Phone apps that run the Pebble watch connection (Core Devices, Rebble/Cobble and the original Pebble apps). */
private val PEBBLE_APP_PACKAGES = setOf(
   "coredevices.coreapp",
   "io.rebble.cobble",
   "com.getpebble.android.basalt",
   "com.getpebble.android",
)

private const val PEBBLE_APP_PERMISSION_CHANNEL = "app_permission_requests"

private fun ParsedNotification.isPebbleAppInternal(): Boolean {
   return pkg in PEBBLE_APP_PACKAGES && (isOngoing || channel == PEBBLE_APP_PERMISSION_CHANNEL)
}
