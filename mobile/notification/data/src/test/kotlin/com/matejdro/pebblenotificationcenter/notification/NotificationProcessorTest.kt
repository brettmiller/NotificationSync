package com.matejdro.pebblenotificationcenter.notification

import android.app.Notification
import android.app.createPendingIntent
import android.graphics.drawable.Icon
import android.os.Build
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import com.matejdro.pebblenotificationcenter.FakeNotificationServiceController
import com.matejdro.pebblenotificationcenter.bluetooth.FakeWatchSyncer
import com.matejdro.pebblenotificationcenter.bluetooth.FakeWatchappOpenController
import com.matejdro.pebblenotificationcenter.common.test.InMemoryDataStore
import com.matejdro.pebblenotificationcenter.notification.history.FakeHistoryInserter
import com.matejdro.pebblenotificationcenter.notification.history.HideReason
import com.matejdro.pebblenotificationcenter.notification.history.MuteReason
import com.matejdro.pebblenotificationcenter.notification.model.Action
import com.matejdro.pebblenotificationcenter.notification.model.LightNotificationChannel
import com.matejdro.pebblenotificationcenter.notification.model.NativeAction
import com.matejdro.pebblenotificationcenter.notification.model.ParsedNotification
import com.matejdro.pebblenotificationcenter.notification.model.PauseStatus
import com.matejdro.pebblenotificationcenter.rules.FakeRulesRepository
import com.matejdro.pebblenotificationcenter.rules.GlobalPreferenceKeys
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RULE_ID_DEFAULT_SETTINGS
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.keys.set
import com.matejdro.pebblenotificationcenter.rules.keys.setTo
import dispatch.core.DefaultCoroutineScope
import io.kotest.assertions.assertSoftly
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveAtLeastSize
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import si.inova.kotlinova.core.test.fakes.FakeActivity
import java.time.Instant

class NotificationProcessorTest {
   private val watchSyncer = FakeWatchSyncer()

   private val context = FakeActivity()

   private val openController = FakeWatchappOpenController()

   private val rulesRepository = FakeRulesRepository()

   private val globalPreferences = InMemoryDataStore(emptyPreferences())

   private val pauseController = FakePauseController()

   private val serviceController = FakeNotificationServiceController()

   private val historyInserter = FakeHistoryInserter()

   private val phoneStateDetector = FakePhoneStateDetector()

   private val processorCoroutineScope = TestScope()

   private val processor = NotificationProcessor(
      context,
      watchSyncer,
      openController,
      RuleResolver(rulesRepository),
      globalPreferences,
      pauseController,
      historyInserter,
      phoneStateDetector,
      DefaultCoroutineScope(processorCoroutineScope.backgroundScope.coroutineContext),
      serviceController,
      androidVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM
   )

   @BeforeEach
   fun setUp() {
      context.resources.putString(R.string.dismiss, "Dismiss")
      context.resources.putString(R.string.dismiss_from_watch, "Dismiss from watch")
      context.resources.putString(R.string.pause_app, "Mute app for now")
      context.resources.putString(R.string.pause_app_named) { "Mute ${it.elementAt(0)} for now" }
      context.resources.putString(R.string.unpause_app, "Unmute app")
      context.resources.putString(R.string.unpause_app_named) { "Unmute ${it.elementAt(0)}" }
      context.resources.putString(R.string.pause_conversation, "Mute updates/thread")
      context.resources.putString(R.string.unpause_conversation, "Unmute updates/thread")
      context.resources.putString(R.string.app_suffix) { "${it.elementAt(0)} (App)" }
      context.resources.putString(R.string.app_suffix_named) { "${it.elementAt(0)} (${it.elementAt(1)})" }
      context.resources.putString(R.string.snooze, "Snooze")
      context.resources.putString(R.string.show_image, "Show image")
      context.resources.putString(R.string.silence_app, "Always mute app")
      context.resources.putString(R.string.silence_app_named) { "Always mute ${it.elementAt(0)}" }
      context.resources.putString(R.string.mute_menu, "Mute & hide")
      context.resources.putString(R.string.mute_channel_named) { "Mute channel (${it.elementAt(0)})" }
      context.resources.putString(R.string.unmute_channel_named) { "Unmute channel (${it.elementAt(0)})" }
      context.resources.putString(R.string.hide_channel_named) { "Hide channel (${it.elementAt(0)})" }
      context.resources.putString(R.string.hide_app, "Hide app")
      context.resources.putString(R.string.hide_app_named) { "Hide ${it.elementAt(0)}" }

      runBlocking {
         rulesRepository.insert("Default Rule")
      }
   }

   @Test
   fun `It should forward received notifications to the watch syncer`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.map { it.systemData }.shouldContainExactly(notification)
   }

   @Test
   fun `It should forward notification deletions to the watch syncer`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)
      processor.onNotificationDismissed("key")

      watchSyncer.clearedNotifications.shouldContainExactly("key")
   }

   @Test
   fun `It should forward notification clears to the watch syncer`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)
      processor.onNotificationsCleared()

      watchSyncer.clearAllCalled shouldBe true
   }

   @Test
   fun `Active notification resync should clear watch notifications when phone has no active notifications`() = runTest {
      processor.onActiveNotificationsResynced(emptyList())

      watchSyncer.clearAllCalled shouldBe true
      watchSyncer.clearedNotifications.shouldBeEmpty()
   }

   @Test
   fun `Cold active notification resync should sync live phone data without clearing first`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onActiveNotificationsResynced(listOf(notification))

      watchSyncer.clearAllCalled shouldBe false
      watchSyncer.syncedNotifications.map { it.systemData }.shouldContainExactly(notification)
      processor.getNotification(1).shouldNotBeNull()
   }

   @Test
   fun `Resync after a restart removes watch entries whose phone notification is gone`() = runTest {
      val live = ParsedNotification(
         "key-live",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         Instant.ofEpochSecond(1_767_554_305)
      )
      watchSyncer.leftoverKeys += listOf("key-gone", "key-live")

      processor.onActiveNotificationsResynced(listOf(live))

      watchSyncer.clearedNotifications.shouldContainExactly("key-gone")
      watchSyncer.clearAllCalled shouldBe false
   }

   @Test
   fun `Active notification resync should only delete known missing notifications`() = runTest {
      val notificationA = ParsedNotification(
         "key-a",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         Instant.ofEpochSecond(1_767_554_305)
      )
      val notificationB = notificationA.copy(key = "key-b")

      processor.onNotificationPosted(notificationA)
      processor.onNotificationPosted(notificationB)
      watchSyncer.clearedNotifications.clear()

      processor.onActiveNotificationsResynced(listOf(notificationB))

      watchSyncer.clearAllCalled shouldBe false
      watchSyncer.clearedNotifications.shouldContainExactly("key-a")
      processor.getNotification(1).shouldBeNull()
      processor.getNotification(2).shouldNotBeNull()
   }

   @Test
   fun `Active notification resync should not downgrade richer detail data for the same notification`() = runTest {
      val replyIntent = createPendingIntent()
      val richNotification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Conversation",
         "Alice: first message\nBob: second message",
         Instant.ofEpochSecond(1_767_554_305),
         nativeActions = listOf(NativeAction("Reply", replyIntent)),
      )
      val compactNotification = richNotification.copy(
         body = "Alice: first message",
         nativeActions = emptyList(),
      )

      processor.onNotificationPosted(richNotification)
      watchSyncer.nextBucketId = 1
      processor.onActiveNotificationsResynced(listOf(compactNotification))

      assertSoftly(processor.getNotification(1).shouldNotBeNull()) {
         systemData.body shouldBe richNotification.body
         actions.zeroIds().shouldContain(Action.Native("Reply", replyIntent, 0u))
      }
      watchSyncer.syncedNotifications.last().systemData.body shouldBe richNotification.body
   }

   @Test
   fun `Newer compact update should not drop richer notification actions`() = runTest {
      val replyIntent = createPendingIntent()
      val richNotification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Conversation",
         "Alice: first message\nBob: second message",
         Instant.ofEpochSecond(1_767_554_305),
         nativeActions = listOf(NativeAction("Reply", replyIntent)),
      )
      val compactUpdate = richNotification.copy(
         body = "Alice: first message",
         timestamp = richNotification.timestamp.plusSeconds(1),
         nativeActions = emptyList(),
      )

      processor.onNotificationPosted(richNotification)
      watchSyncer.nextBucketId = 1
      processor.onNotificationPosted(compactUpdate, suppressVibration = true)

      assertSoftly(processor.getNotification(1).shouldNotBeNull()) {
         systemData.body shouldBe richNotification.body
         actions.zeroIds().shouldContain(Action.Native("Reply", replyIntent, 0u))
      }
   }

   @Test
   fun `A shorter replacement message must not inherit old content or reply actions`() = runTest {
      val rich = ParsedNotification(
         "key", "com.app", "Title", "Conversation", "Original long message", Instant.EPOCH,
         nativeActions = listOf(NativeAction("Reply", createPendingIntent())),
      )
      processor.onNotificationPosted(rich)
      watchSyncer.nextBucketId = 1
      val replacement = rich.copy(body = "Photo", timestamp = Instant.EPOCH.plusSeconds(1), nativeActions = emptyList())
      processor.onNotificationPosted(replacement, suppressVibration = true)
      processor.getNotification(1).shouldNotBeNull().systemData.body shouldBe "Photo"
      processor.getNotification(1).shouldNotBeNull().systemData.nativeActions shouldBe emptyList()
   }

   @Test
   fun `It should allow getting received notifications`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)

      assertSoftly(processor.getNotification(1).shouldNotBeNull()) {
         systemData shouldBe ParsedNotification(
            "key",
            "com.app",
            "Title",
            "sTitle",
            "Body",
            // 19:18:25 GMT | Sunday, January 4, 2026
            Instant.ofEpochSecond(1_767_554_305)
         )

         bucketId shouldBe 1
      }
   }

   @Test
   fun `Dismissing notification should delete it from getNotification query`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)
      processor.onNotificationDismissed(notification.key)

      processor.getNotification(1).shouldBeNull()
   }

   @Test
   fun `Clearing should clear internal notifications`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)
      processor.onNotificationsCleared()

      processor.getNotification(1).shouldBeNull()
   }

   @Test
   fun `It should return default actions on every notification`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)

      processor.getNotification(1)?.actions shouldBe listOf(
         Action.Dismiss("Dismiss", 0u),
         Action.DismissFromWatch("Dismiss from watch", 1u),
         Action.Snooze("Snooze", 2u),
         Action.PauseApp("Mute Title for now", 3u),
         Action.PauseConversation("Mute updates/thread", 4u),
         Action.SilenceApp("Always mute Title", 5u),
         Action.HideApp("Hide Title", 6u),
         Action.MuteMenu("Mute & hide", 7u),
      )
   }

   @Test
   fun `It should not vibrate for the silent notifications by default`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)

      openController.watchappOpened shouldBe false
      processor.pollNextVibration() shouldBe null
      historyInserter.insertedEntries.shouldHaveSize(1).first().muteReason shouldBe MuteReason.SILENT_NOTIFICATION
   }

   @Test
   fun `A notification removed and re-posted right after popping up doesn't pop up again`() = runTest {
      rulesRepository.updateRulePreferences(RULE_ID_DEFAULT_SETTINGS, RuleOption.muteSilentNotifications setTo false)
      val notification = ParsedNotification("key", "com.app", "Title", "sTitle", "Body", Instant.ofEpochSecond(1_767_554_305))

      processor.onNotificationPosted(notification)
      openController.watchappOpened shouldBe true

      openController.watchappOpened = false
      processor.onNotificationDismissed("key")
      processor.onNotificationPosted(notification.copy(body = "Body again"))

      openController.watchappOpened shouldBe false
   }

   @Test
   fun `A notification updated in place still pops up for each new message`() = runTest {
      rulesRepository.updateRulePreferences(RULE_ID_DEFAULT_SETTINGS, RuleOption.muteSilentNotifications setTo false)
      val notification = ParsedNotification("key", "com.app", "Title", "sTitle", "Body", Instant.ofEpochSecond(1_767_554_305))

      processor.onNotificationPosted(notification)
      openController.watchappOpened = false
      processor.onNotificationPosted(notification.copy(body = "Second message"))

      openController.watchappOpened shouldBe true
   }

   @Test
   fun `It should vibrate for the silent notifications if that filter is disabled`() = runTest {
      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.muteSilentNotifications setTo false
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)

      openController.watchappOpened shouldBe true
      processor.pollNextVibration().shouldNotBeNull()
      historyInserter.insertedEntries.shouldHaveSize(1).first().muteReason shouldBe null
   }

   @Test
   fun `It should vibrate for silent notifications with an explicit show rule`() = runTest {
      val ruleId = rulesRepository.insert("Show Teams channel")
      rulesRepository.updateRulePreferences(
         ruleId,
         RuleOption.conditionAppPackage setTo "com.microsoft.teams",
         RuleOption.conditionNotificationChannels setTo setOf("messages"),
         RuleOption.masterSwitch setTo MasterSwitch.SHOW,
      )

      val notification = ParsedNotification(
         "key",
         "com.microsoft.teams",
         "Teams",
         "Chat",
         "Message",
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = true,
         channel = "messages",
      )
      serviceController.putNotificationChannels("com.microsoft.teams", emptyList())

      processor.onNotificationPosted(notification)

      openController.watchappOpened shouldBe true
      processor.pollNextVibration().shouldNotBeNull()
      historyInserter.insertedEntries.shouldHaveSize(1).first().muteReason shouldBe null
   }

   @Test
   fun `A matching rule without a master switch is not an explicit show rule`() = runTest {
      val ruleId = rulesRepository.insert("Teams channel vibration")
      rulesRepository.updateRulePreferences(
         ruleId,
         RuleOption.conditionAppPackage setTo "com.microsoft.teams",
         RuleOption.conditionNotificationChannels setTo setOf("messages"),
         RuleOption.vibrationPattern setTo "100",
      )

      val notification = ParsedNotification(
         "key",
         "com.microsoft.teams",
         "Teams",
         "Chat",
         "Message",
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = true,
         channel = "messages",
      )
      serviceController.putNotificationChannels("com.microsoft.teams", emptyList())

      processor.onNotificationPosted(notification)

      processor.pollNextVibration().shouldBeNull()
      historyInserter.insertedEntries.shouldHaveSize(1).first().muteReason shouldBe MuteReason.SILENT_NOTIFICATION
   }

   @Test
   fun `It should not vibrate for the loud but filtered by dnd notifications by default`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false,
         isFilteredByDoNotDisturb = true
      )

      processor.onNotificationPosted(notification)

      openController.watchappOpened shouldBe false
      processor.pollNextVibration() shouldBe null
      historyInserter.insertedEntries.shouldHaveSize(1).first().muteReason shouldBe MuteReason.DO_NOT_DISTURB
   }

   @Test
   fun `It should vibrate for the loud but filtered by dnd notifications if that filter is disabled`() = runTest {
      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.muteDndNotifications setTo false
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false,
         isFilteredByDoNotDisturb = true
      )

      processor.onNotificationPosted(notification)

      openController.watchappOpened shouldBe true
      processor.pollNextVibration().shouldNotBeNull()
   }

   @Test
   fun `It should vibrate for the non-silent notifications by default with jackhammer`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false
      )

      processor.onNotificationPosted(notification)

      openController.watchappOpened shouldBe true
      processor.pollNextVibration().shouldNotBeNull().pattern.toList().shouldContainExactly(
         50, 50, 50, 50, 50, 50, 50, 50, 50, 50
      )
      processor.getNotificationByKey("key").shouldNotBeNull()
         .vibrated shouldBe true
      historyInserter.insertedEntries.shouldHaveSize(1).first().muteReason shouldBe null
   }

   @Test
   fun `It should not vibrate for the loud notifications with the suppress flag on`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false,
      )

      processor.onNotificationPosted(notification, suppressVibration = true)

      openController.watchappOpened shouldBe false
      processor.pollNextVibration() shouldBe null
      historyInserter.insertedEntries.shouldHaveSize(1).first().muteReason shouldBe MuteReason.APP_STARTUP
   }

   @Test
   fun `Mirror notifications quietly when phone is unlocked and skip setting is enabled`() = runTest {
      globalPreferences.edit {
         it[GlobalPreferenceKeys.skipNotificationsWhenPhoneUnlocked] = true
      }
      phoneStateDetector.phoneUnlocked = true

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)

      // Still mirrored (so the watch can show it and act on it), but no buzz and no popup.
      watchSyncer.syncedNotifications.shouldHaveSize(1)
      openController.watchappOpened shouldBe false
      processor.getAllActiveNotifications().shouldHaveSize(1)
      historyInserter.insertedEntries.shouldHaveSize(1).first().muteReason shouldBe MuteReason.PHONE_UNLOCKED
   }

   @Test
   fun `It should not vibrate for the duplicate loud notifications `() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false,
      )

      processor.onNotificationPosted(notification)
      openController.watchappOpened = false
      processor.pollNextVibration()

      processor.onNotificationPosted(notification)
      openController.watchappOpened shouldBe false
      processor.pollNextVibration() shouldBe null
      historyInserter.insertedEntries.shouldHaveAtLeastSize(1).last().muteReason shouldBe MuteReason.IDENTICAL_TEXT
   }

   @Test
   fun `It should vibrate for the duplicate loud notifications if that filter is disabled`() = runTest {
      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.muteIdenticalNotifications setTo false
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false,
      )

      processor.onNotificationPosted(notification)
      openController.watchappOpened = false
      processor.pollNextVibration()

      processor.onNotificationPosted(notification)
      openController.watchappOpened shouldBe true
      processor.pollNextVibration().shouldNotBeNull()
   }

   @Test
   fun `It should return parsed native actions`() = runTest {
      val intent1 = createPendingIntent()
      val intent2 = createPendingIntent()

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         nativeActions = listOf(
            NativeAction("Action 1", intent1),
            NativeAction("Action 2", intent2),
         )
      )

      processor.onNotificationPosted(notification)

      processor.getNotification(1)?.actions.orEmpty().zeroIds().shouldContainAll(
         Action.Dismiss("Dismiss", 0u),
         Action.Native("Action 1", intent1, 0u),
         Action.Native("Action 2", intent2, 0u),
      )
   }

   @Test
   fun `Notification should have unread flag set by default`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)

      assertSoftly(processor.getNotification(1).shouldNotBeNull()) {
         unread shouldBe true
      }
   }

   @Test
   fun `Notification with suppressed vibration should not have unread flag set by default`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification, suppressVibration = true)

      assertSoftly(processor.getNotification(1).shouldNotBeNull()) {
         unread shouldBe false
      }
   }

   @Test
   fun `Notification should not be unread after marking as read`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      watchSyncer.nextBucketId = 1
      processor.onNotificationPosted(notification)
      processor.markAsRead(1)

      assertSoftly(processor.getNotification(1).shouldNotBeNull()) {
         unread shouldBe false
      }
      assertSoftly(processor.getNotificationByKey("key").shouldNotBeNull()) {
         unread shouldBe false
      }

      watchSyncer.syncedNotificationReadStatuses.shouldHaveSize(1).first().unread shouldBe false
   }

   @Test
   fun `It should forward received notifications to the watch syncer even with master switch set to MUTE`() = runTest {
      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.MUTE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.map { it.systemData }.shouldContainExactly(notification)
   }

   @Test
   fun `It should ignore received notifications with master switch set to hide`() = runTest {
      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldBeEmpty()
      historyInserter.insertedEntries.shouldHaveSize(1).first().apply {
         hideReason shouldBe HideReason.MASTER_SWITCH
         masterSwitchRule shouldBe MasterSwitchRule.Default
      }
   }

   @Test
   fun `It should not vibrate when the master switch is set to mute`() = runTest {
      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.MUTE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false
      )

      processor.onNotificationPosted(notification)

      openController.watchappOpened shouldBe false
      processor.pollNextVibration().shouldBeNull()
      historyInserter.insertedEntries.shouldHaveSize(1).first().apply {
         muteReason shouldBe MuteReason.MASTER_SWITCH
         masterSwitchRule shouldBe MasterSwitchRule.Default
      }
   }

   @Test
   fun `It should hide existing notification when an update has a hide master switch set`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)
      runCurrent()

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )
      processor.onNotificationPosted(notification)

      watchSyncer.clearedNotifications.shouldContainExactly("key")
   }

   @Test
   fun `It should not forward received notifications that are ongoing by default`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isOngoing = true
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldBeEmpty()
      historyInserter.insertedEntries.shouldHaveSize(1).first().hideReason shouldBe HideReason.ONGOING_NOTIFICATION
   }

   @Test
   fun `It should forward received notifications that are ongoing if this filter is disabled`() = runTest {
      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.hideOngoingNotifications setTo false
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isOngoing = true
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldNotBeEmpty()
   }

   @Test
   fun `It should forward ongoing reminders by default`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isOngoing = true,
         category = Notification.CATEGORY_REMINDER
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldNotBeEmpty()
   }

   @Test
   fun `It should forward ongoing reminders when the ongoing filter is disabled`() = runTest {
      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.hideOngoingNotifications setTo false
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isOngoing = true,
         category = Notification.CATEGORY_REMINDER
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldNotBeEmpty()
   }

   @Test
   fun `Pebble app's foreground service notification is hidden even with the ongoing filter disabled`() = runTest {
      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.hideOngoingNotifications setTo false
      )

      val notification = ParsedNotification(
         "key",
         "coredevices.coreapp",
         "Pebble",
         "Processing speech…",
         "",
         Instant.ofEpochSecond(1_767_554_305),
         channel = "inference_fg",
         isOngoing = true
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldBeEmpty()
      historyInserter.insertedEntries.shouldHaveSize(1).first().hideReason shouldBe HideReason.PEBBLE_APP_INTERNAL
   }

   @Test
   fun `Pebble app's permission request notification is hidden`() = runTest {
      val notification = ParsedNotification(
         "key",
         "coredevices.coreapp",
         "Pebble",
         "Permission request",
         "Allow Weather to access your location?",
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false,
         channel = "app_permission_requests"
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldBeEmpty()
      openController.watchappOpened shouldBe false
      historyInserter.insertedEntries.shouldHaveSize(1).first().hideReason shouldBe HideReason.PEBBLE_APP_INTERNAL
   }

   @Test
   fun `Pebble app's regular notifications are forwarded`() = runTest {
      val notification = ParsedNotification(
         "key",
         "coredevices.coreapp",
         "Pebble",
         "Noted",
         "Turn on the dining room light.",
         Instant.ofEpochSecond(1_767_554_305),
         channel = "index_action"
      )
      serviceController.putNotificationChannels("coredevices.coreapp", emptyList())

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldHaveSize(1)
      historyInserter.insertedEntries.shouldHaveSize(1).first().hideReason shouldBe null
   }

   @Test
   fun `It should not forward received notifications that are a group summary`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         groupSummary = true
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldBeEmpty()
      historyInserter.insertedEntries.shouldHaveSize(1).first().hideReason shouldBe HideReason.GROUP_SUMMARY_NOTIFICATION
   }

   @Test
   fun `It should not forward group summaries even with every filter disabled`() = runTest {
      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.hideOngoingNotifications setTo false,
         RuleOption.hideLocalOnlyNotifications setTo false,
         RuleOption.hideMediaNotifications setTo false,
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         groupSummary = true
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldBeEmpty()
      historyInserter.insertedEntries.shouldHaveSize(1).first().hideReason shouldBe HideReason.GROUP_SUMMARY_NOTIFICATION
   }

   @Test
   fun `It should not forward received notifications that are local only by default`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         localOnly = true
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldBeEmpty()
      historyInserter.insertedEntries.shouldHaveSize(1).first().hideReason shouldBe HideReason.LOCAL_ONLY_NOTIFICATION
   }

   @Test
   fun `It should forward received notifications that are local only when that filter is disabled`() = runTest {
      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.hideLocalOnlyNotifications setTo false
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         localOnly = true
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldNotBeEmpty()
   }

   @Test
   fun `It should not forward received media notifications by default`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         media = true
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldBeEmpty()
      historyInserter.insertedEntries.shouldHaveSize(1).first().hideReason shouldBe HideReason.MEDIA_NOTIFICATION
   }

   @Test
   fun `It should forward received media notifications when that filter is disabled`() = runTest {
      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.hideMediaNotifications setTo false
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         media = true
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldNotBeEmpty()
   }

   @Test
   fun `Force show & vibrate forced notifications regardless of the settings`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isOngoing = true,
         isSilent = true,
         forceVibrate = true
      )

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldNotBeEmpty()
      openController.watchappOpened shouldBe true
      processor.pollNextVibration().shouldNotBeNull()
   }

   @Test
   fun `It should vibrate with the override pattern for the non-silent notifications by default`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false,
         overrideVibrationPattern = listOf(10, 20, 30, 40)
      )

      processor.onNotificationPosted(notification)

      openController.watchappOpened shouldBe true
      processor.pollNextVibration().shouldNotBeNull().pattern.toList().shouldContainExactly(10, 20, 30, 40)
   }

   @Test
   fun `It should obey vibration pattern setting`() = runTest {
      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.vibrationPattern setTo "1, 2, 3, 4"
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false
      )

      processor.onNotificationPosted(notification)

      openController.watchappOpened shouldBe true
      processor.pollNextVibration().shouldNotBeNull().pattern.toList().shouldContainExactly(
         1, 2, 3, 4
      )
   }

   @Test
   fun `It should return parsed reply action`() = runTest {
      val intent = createPendingIntent()

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         nativeActions = listOf(
            NativeAction(
               "Action 1",
               intent,
               remoteInputResultKey = "inputKey",
               cannedTexts = listOf("A", "B"),
               allowFreeFormInput = false
            ),
         )
      )

      processor.onNotificationPosted(notification)

      processor.getNotification(1)?.actions.orEmpty().zeroIds().shouldContain(
         Action.Reply(
            title = "Action 1",
            intent = intent,
            remoteInputResultKey = "inputKey",
            cannedTexts = listOf("A", "B"),
            allowFreeFormInput = false,
            id = 0u,
         )
      )
   }

   @Test
   fun `It should not vibrate for any notifications when global watch mute is active`() = runTest {
      globalPreferences.edit {
         it[GlobalPreferenceKeys.muteWatch] = true
      }
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false
      )

      processor.onNotificationPosted(notification)

      openController.watchappOpened shouldBe false
      processor.pollNextVibration().shouldBeNull()
      historyInserter.insertedEntries.shouldHaveSize(1).first().muteReason shouldBe MuteReason.WATCH_MUTE
   }

   @Test
   fun `It should forward received new notifications to the pause controller`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)

      pauseController.newNotifications.shouldContainExactly(notification)
   }

   @Test
   fun `It should not forward updated notifications to the pause controller`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)
      pauseController.newNotifications.clear()

      processor.onNotificationPosted(notification)
      pauseController.newNotifications.shouldBeEmpty()
   }

   @Test
   fun `It should forward notification deletions to the pause controller`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)
      processor.onNotificationDismissed("key")

      pauseController.dismissedNotifications.shouldContainExactly(notification)
   }

   @Test
   fun `It should not vibrate for notifications that are app paused`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false
      )

      pauseController.pauseStatuses[notification] = PauseStatus(app = true)

      processor.onNotificationPosted(notification)

      openController.watchappOpened shouldBe false
      processor.pollNextVibration().shouldBeNull()
      historyInserter.insertedEntries.shouldHaveSize(1).first().muteReason shouldBe MuteReason.PAUSE
   }

   @Test
   fun `It should vibrate for notifications that get app paused on insert`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false
      )

      pauseController.becomeAppPausedOnNewCall = true

      processor.onNotificationPosted(notification)

      openController.watchappOpened shouldBe true
      processor.pollNextVibration().shouldNotBeNull()
   }

   @Test
   fun `It should mark app paused notifications as app paused`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false
      )

      pauseController.becomeAppPausedOnNewCall = true

      processor.onNotificationPosted(notification)

      processor.getNotification(1).shouldNotBeNull().apply {
         paused.app shouldBe true

         actions
            .zeroIds()
            .shouldContain(Action.PauseApp("Unmute Title", 0u))
            .shouldNotContain(Action.PauseApp("Mute Title for now", 0u))
      }
   }

   @Test
   fun `Refresh app paused status of all notifications of a specific package when notify pause change is called`() = runTest {
      val notificationA = ParsedNotification(
         "keyA",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      val notificationB = ParsedNotification(
         "keyB",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      val notificationC = ParsedNotification(
         "keyC",
         "another.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notificationA)
      processor.onNotificationPosted(notificationB)
      processor.onNotificationPosted(notificationC)
      runCurrent()

      pauseController.pauseStatuses[notificationA] = PauseStatus(app = true)
      pauseController.pauseStatuses[notificationB] = PauseStatus(app = true)
      processor.notifyPackagePauseStatusChanged("com.app")
      runCurrent()

      processor.getNotification(1).shouldNotBeNull().paused.app shouldBe true
      processor.getNotification(2).shouldNotBeNull().paused.app shouldBe true
      processor.getNotification(3).shouldNotBeNull().paused.app shouldBe false

      processor.getNotification(1)
         .shouldNotBeNull()
         .actions
         .zeroIds()
         .shouldContain(Action.PauseApp("Unmute Title", 0u))
         .shouldNotContain(Action.PauseApp("Mute Title for now", 0u))

      processor.getNotification(2)
         .shouldNotBeNull()
         .actions
         .zeroIds()
         .shouldContain(Action.PauseApp("Unmute Title", 0u))
         .shouldNotContain(Action.PauseApp("Mute Title for now", 0u))

      processor.getNotification(3)
         .shouldNotBeNull()
         .actions
         .zeroIds()
         .shouldContain(Action.PauseApp("Mute Title for now", 0u))
         .shouldNotContain(Action.PauseApp("Unmute Title", 0u))
   }

   @Test
   fun `Re-sync notifications with changed app pause status`() = runTest {
      val notificationA = ParsedNotification(
         "keyA",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      val notificationB = ParsedNotification(
         "keyB",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      val notificationC = ParsedNotification(
         "keyC",
         "another.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      pauseController.becomeAppPausedOnNewCall = true
      processor.onNotificationPosted(notificationA)
      pauseController.becomeAppPausedOnNewCall = false
      processor.onNotificationPosted(notificationB)
      processor.onNotificationPosted(notificationC)
      runCurrent()

      watchSyncer.syncedNotifications.clear()

      pauseController.pauseStatuses[notificationB] = PauseStatus(app = true)
      processor.notifyPackagePauseStatusChanged("com.app")
      runCurrent()

      watchSyncer.syncedNotifications.map { it.bucketId }.shouldContainExactly(2)
   }

   @Test
   fun `It should not vibrate for notifications that are conversation paused`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false
      )

      pauseController.pauseStatuses[notification] = PauseStatus(conversation = true)

      processor.onNotificationPosted(notification)

      openController.watchappOpened shouldBe false
      processor.pollNextVibration().shouldBeNull()
      historyInserter.insertedEntries.shouldHaveSize(1).first().muteReason shouldBe MuteReason.PAUSE
   }

   @Test
   fun `It should vibrate for notifications that get conversation paused on insert`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false
      )

      pauseController.becomeConversationPausedOnNewCall = true

      processor.onNotificationPosted(notification)

      openController.watchappOpened shouldBe true
      processor.pollNextVibration().shouldNotBeNull()
   }

   @Test
   fun `It should mark conversation paused notifications as conversation paused`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false
      )

      pauseController.becomeConversationPausedOnNewCall = true

      processor.onNotificationPosted(notification)

      processor.getNotification(1).shouldNotBeNull().apply {
         paused.conversation shouldBe true

         actions
            .zeroIds()
            .shouldContain(Action.PauseConversation("Unmute updates/thread", 0u))
            .shouldNotContain(Action.PauseConversation("Mute updates/thread", 0u))
      }
   }

   @Test
   fun `Refresh conversation paused status of a specific notification when notify pause change is called`() = runTest {
      val notificationA = ParsedNotification(
         "keyA",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      val notificationB = ParsedNotification(
         "keyB",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      val notificationC = ParsedNotification(
         "keyC",
         "another.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notificationA)
      processor.onNotificationPosted(notificationB)
      processor.onNotificationPosted(notificationC)
      runCurrent()

      pauseController.pauseStatuses[notificationA] = PauseStatus(conversation = true)
      pauseController.pauseStatuses[notificationB] = PauseStatus(conversation = true)
      processor.notifyPackagePauseStatusChanged("com.app")
      runCurrent()

      processor.getNotification(1).shouldNotBeNull().paused.conversation shouldBe true
      processor.getNotification(2).shouldNotBeNull().paused.conversation shouldBe true
      processor.getNotification(3).shouldNotBeNull().paused.conversation shouldBe false

      processor.getNotification(1)
         .shouldNotBeNull()
         .actions
         .zeroIds()
         .shouldContain(Action.PauseConversation("Unmute updates/thread", 0u))
         .shouldNotContain(Action.PauseConversation("Mute updates/thread", 0u))

      processor.getNotification(2)
         .shouldNotBeNull()
         .actions
         .zeroIds()
         .shouldContain(Action.PauseConversation("Unmute updates/thread", 0u))
         .shouldNotContain(Action.PauseConversation("Mute updates/thread", 0u))

      processor.getNotification(3)
         .shouldNotBeNull()
         .actions
         .zeroIds()
         .shouldContain(Action.PauseConversation("Mute updates/thread", 0u))
         .shouldNotContain(Action.PauseConversation("Unmute updates/thread", 0u))
   }

   @Test
   fun `Re-sync notifications with changed conversation pause status`() = runTest {
      val notificationA = ParsedNotification(
         "keyA",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      val notificationB = ParsedNotification(
         "keyB",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      val notificationC = ParsedNotification(
         "keyC",
         "another.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      pauseController.becomeConversationPausedOnNewCall = true
      processor.onNotificationPosted(notificationA)
      pauseController.becomeConversationPausedOnNewCall = false
      processor.onNotificationPosted(notificationB)
      processor.onNotificationPosted(notificationC)
      runCurrent()

      watchSyncer.syncedNotifications.clear()

      pauseController.pauseStatuses[notificationB] = PauseStatus(conversation = true)
      processor.notifyPackagePauseStatusChanged("com.app")
      runCurrent()

      watchSyncer.syncedNotifications.map { it.bucketId }.shouldContainExactly(2)
   }

   @Test
   fun `It should add App prefix to native actions that clash with the NC actions`() = runTest {
      val intent1 = "intent1"
      val intent2 = "intent2"

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         nativeActions = listOf(
            NativeAction("Action 1", intent1),
            NativeAction("Dismiss", intent2),
         )
      )

      processor.onNotificationPosted(notification)

      processor.getNotification(1)?.actions.orEmpty()
         .zeroIds()
         .shouldContainAll(
            Action.Dismiss("Dismiss", 0u),
            Action.Native("Action 1", intent1, 0u),
            Action.Native("Dismiss (Title)", intent2, 0u),
         )
         .shouldNotContain(
            Action.Native("Dismiss", intent2, 0u)
         )
   }

   @Test
   fun `Mute actions fall back to generic titles when the app name is blank`() = runTest {
      val notification = ParsedNotification("key", "com.app", " ", "sTitle", "Body", Instant.ofEpochSecond(1_767_554_305))

      processor.onNotificationPosted(notification)

      processor.getNotification(1)?.actions shouldBe listOf(
         Action.Dismiss("Dismiss", 0u),
         Action.DismissFromWatch("Dismiss from watch", 1u),
         Action.Snooze("Snooze", 2u),
         Action.PauseApp("Mute app for now", 3u),
         Action.PauseConversation("Mute updates/thread", 4u),
         Action.SilenceApp("Always mute app", 5u),
         Action.HideApp("Hide app", 6u),
         Action.MuteMenu("Mute & hide", 7u),
      )

      pauseController.pauseStatuses[notification] = PauseStatus(app = true)
      processor.notifyPackagePauseStatusChanged("com.app")

      processor.getNotification(1)?.actions.orEmpty().shouldContain(Action.PauseApp("Unmute app", 3u))
   }

   @Test
   fun `A notification with a channel gets mute and hide channel actions named after the channel`() = runTest {
      serviceController.putNotificationChannels("com.app", listOf(LightNotificationChannel("chat", "Chats")))
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         Instant.ofEpochSecond(1_767_554_305),
         channel = "chat",
      )

      processor.onNotificationPosted(notification)

      processor.getNotification(1)?.actions.orEmpty()
         .shouldContain(Action.MuteChannel("Mute channel (Chats)", 6u, "chat", "Chats", muted = false))
         .shouldContain(Action.HideChannel("Hide channel (Chats)", 7u, "chat", "Chats"))
   }

   @Test
   fun `Every notification gets a Hide app action naming the app`() = runTest {
      val notification = ParsedNotification("key", "com.app", "Title", "sTitle", "Body", Instant.ofEpochSecond(1_767_554_305))

      processor.onNotificationPosted(notification)

      processor.getNotification(1)?.actions.orEmpty()
         .filterIsInstance<Action.HideApp>()
         .shouldContainExactly(Action.HideApp("Hide Title", 6u))
   }

   @Test
   fun `Mute channel reads Unmute when the channel's rule mutes it, with the id as the name of an unknown channel`() =
      runTest {
         serviceController.putNotificationChannels("com.app", emptyList())
         val ruleId = rulesRepository.insert("Title: chat")
         rulesRepository.updateRulePreferences(
            ruleId,
            RuleOption.conditionAppPackage setTo "com.app",
            RuleOption.conditionNotificationChannels setTo setOf("chat"),
            RuleOption.masterSwitch setTo MasterSwitch.MUTE,
         )
         val notification = ParsedNotification(
            "key",
            "com.app",
            "Title",
            "sTitle",
            "Body",
            Instant.ofEpochSecond(1_767_554_305),
            channel = "chat",
         )

         processor.onNotificationPosted(notification)

         processor.getNotification(1)?.actions.orEmpty()
            .filterIsInstance<Action.MuteChannel>()
            .shouldContainExactly(Action.MuteChannel("Unmute channel (chat)", 5u, "chat", "chat", muted = true))
      }

   @Test
   fun `A notification without a channel gets no channel actions`() = runTest {
      val notification = ParsedNotification("key", "com.app", "Title", "sTitle", "Body", Instant.ofEpochSecond(1_767_554_305))

      processor.onNotificationPosted(notification)

      processor.getNotification(1)?.actions.orEmpty()
         .none { it is Action.MuteChannel || it is Action.HideChannel } shouldBe true
   }

   @Test
   fun `It should add App prefix to a native action that clashes with a mute title naming the app`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         Instant.ofEpochSecond(1_767_554_305),
         nativeActions = listOf(NativeAction("Always mute Title", "intent")),
      )

      processor.onNotificationPosted(notification)

      processor.getNotification(1)?.actions.orEmpty()
         .shouldContain(Action.Native("Always mute Title (Title)", "intent", 5u))
   }

   @Test
   fun `A native action that clashes with a mute title only after the pause status changes gets the App prefix`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         Instant.ofEpochSecond(1_767_554_305),
         nativeActions = listOf(NativeAction("Unmute Title", "intent")),
      )
      processor.onNotificationPosted(notification)
      processor.getNotification(1)?.actions.orEmpty().shouldContain(Action.Native("Unmute Title", "intent", 5u))

      pauseController.pauseStatuses[notification] = PauseStatus(app = true)
      processor.notifyPackagePauseStatusChanged("com.app")

      processor.getNotification(1)?.actions.orEmpty().shouldContainAll(
         Action.PauseApp("Unmute Title", 3u),
         Action.Native("Unmute Title (Title)", "intent", 6u),
      )
   }

   @Test
   fun `Returned actions should have all unique ids`() = runTest {
      val intent1 = createPendingIntent()
      val intent2 = createPendingIntent()

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         nativeActions = listOf(
            NativeAction("Action 1", intent1),
            NativeAction("Action 2", intent2),
         )
      )

      processor.onNotificationPosted(notification)

      processor.getNotification(1)?.actions.orEmpty().apply {
         val allIds = map { it.id }

         allIds.shouldContainExactly(allIds.distinct())
      }
   }

   @Test
   fun `It should not return snooze action on older Android versions`() = runTest {
      val processorWithOldVersion = NotificationProcessor(
         context,
         watchSyncer,
         openController,
         RuleResolver(rulesRepository),
         globalPreferences,
         pauseController,
         historyInserter,
         phoneStateDetector,
         DefaultCoroutineScope(this.backgroundScope.coroutineContext),
         serviceController,
         androidVersion = Build.VERSION_CODES.N,
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processorWithOldVersion.onNotificationPosted(notification)

      processorWithOldVersion.getNotification(1)?.actions shouldBe listOf(
         Action.Dismiss("Dismiss", 0u),
         Action.DismissFromWatch("Dismiss from watch", 1u),
         Action.PauseApp("Mute Title for now", 2u),
         Action.PauseConversation("Mute updates/thread", 3u),
         Action.SilenceApp("Always mute Title", 4u),
         Action.HideApp("Hide Title", 5u),
         Action.MuteMenu("Mute & hide", 6u),
      )
   }

   @Test
   fun `It should return show image action when notification has an icon`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         largeImage = Icon.createWithContentUri("content://icon")
      )

      processor.onNotificationPosted(notification)

      processor.getNotification(1)?.actions.orEmpty().zeroIds().shouldContain(
         Action.ShowImage("Show image", 0u),
      )
   }

   @Test
   fun `It should vibrate when the next vibration is manually set`() = runTest {
      processor.resetNextVibration(NextVibration(intArrayOf(1, 2, 3), emptyList()))

      processor.pollNextVibration()?.pattern shouldBe intArrayOf(1, 2, 3)
      processor.pollNextVibration() shouldBe null
   }

   @Test
   fun `resetNextVibration should not override existing vibration pattern`() = runTest {
      processor.resetNextVibration(NextVibration(intArrayOf(1, 2, 3), emptyList()))
      processor.resetNextVibration(NextVibration(intArrayOf(3, 2, 1), emptyList()))

      processor.pollNextVibration()?.pattern shouldBe intArrayOf(1, 2, 3)
   }

   @Test
   fun `Every notification that buzzed before the vibration was sent is reported, oldest first`() = runTest {
      for (key in listOf("a", "b", "c")) {
         processor.onNotificationPosted(
            ParsedNotification(key, "com.app", key, "", "Body", Instant.ofEpochSecond(1_767_554_305), isSilent = false)
         )
      }
      processor.onNotificationDismissed("b")

      processor.pollNextVibration().shouldNotBeNull().bucketIds.shouldContainExactly(1, 3)
      processor.pollNextVibration() shouldBe null
   }

   @Test
   fun `A vibration that failed to send keeps its buckets ahead of newer ones`() = runTest {
      for (key in listOf("a", "b", "c")) {
         processor.onNotificationPosted(
            ParsedNotification(key, "com.app", key, "", "Body", Instant.ofEpochSecond(1_767_554_305), isSilent = false)
         )
      }
      processor.pollNextVibration()
      processor.onNotificationPosted(
         ParsedNotification("d", "com.app", "d", "", "Body", Instant.ofEpochSecond(1_767_554_306), isSilent = false)
      )

      processor.resetNextVibration(NextVibration(intArrayOf(1, 2), listOf(1, 2)))

      processor.pollNextVibration().shouldNotBeNull().bucketIds.shouldContainExactly(1, 2, 4)
   }

   @Test
   fun `It should forward received notifications to the history inserter`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         isSilent = false
      )

      processor.onNotificationPosted(notification)

      historyInserter.insertedEntries.shouldContainExactly(
         FakeHistoryInserter.InsertedEntry(
            notification,
            emptyList(),
            null,
            null,
            null,
         )
      )
   }

   @Test
   fun `It should forward list of resolved rules to the history inserter`() = runTest {
      rulesRepository.insert("Rule A")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(2, RuleOption.conditionAppPackage setTo "com.invalidapp")

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)

      historyInserter.insertedEntries.shouldHaveSize(1).first().affectedRules.shouldContainExactly("Rule B")
   }

   @Test
   fun `It should add tasker actions`() = runTest {
      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.taskerTaskActions setTo setOf("Task A", "Task B")
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)

      processor.getNotification(1).shouldNotBeNull().actions.zeroIds().shouldContainAll(
         Action.TaskerTask("Task A", 0u),
         Action.TaskerTask("Task B", 0u),
      )
   }

   @Test
   fun `It should add replace regex in title, subtitle and body`() = runTest {
      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.regexReplacements setTo setOf("T" to "t", "B" to "b")
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305)
      )

      processor.onNotificationPosted(notification)

      assertSoftly(processor.getNotification(1).shouldNotBeNull().systemData) {
         title shouldBe "title"
         subtitle shouldBe "stitle"
         body shouldBe "body"
      }
   }

   @Test
   fun `Dismiss from watch clears it from the watch only and logs it to history`() = runTest {
      val notification = ParsedNotification("key", "com.app", "Title", "sTitle", "Body", Instant.ofEpochSecond(1_767_554_305))
      processor.onNotificationPosted(notification)
      historyInserter.insertedEntries.clear()

      processor.dismissFromWatch(1) shouldBe true

      watchSyncer.clearedNotifications.shouldContainExactly("key")
      processor.getNotification(1).shouldBeNull()
      historyInserter.insertedEntries.map { it.hideReason }.shouldContainExactly(HideReason.DISMISSED_FROM_WATCH)
   }

   @Test
   fun `Dismiss from watch of an unknown notification fails`() = runTest {
      processor.dismissFromWatch(1) shouldBe false
   }

   @Test
   fun `Unchanged re-posts of a notification dismissed from watch are dropped silently`() = runTest {
      rulesRepository.updateRulePreferences(RULE_ID_DEFAULT_SETTINGS, RuleOption.muteSilentNotifications setTo false)
      val notification = ParsedNotification("key", "com.app", "Title", "sTitle", "Body", Instant.ofEpochSecond(1_767_554_305))
      processor.onNotificationPosted(notification)
      processor.dismissFromWatch(1)
      processor.pollNextVibration()
      openController.watchappOpened = false
      watchSyncer.syncedNotifications.clear()

      processor.onActiveNotificationsResynced(listOf(notification))
      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.shouldBeEmpty()
      processor.pollNextVibration().shouldBeNull()
      openController.watchappOpened shouldBe false
   }

   @Test
   fun `A compact resync of a richer notification dismissed from watch does not bring it back`() = runTest {
      val richNotification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Conversation",
         "Alice: first message\nBob: second message",
         Instant.ofEpochSecond(1_767_554_305),
         nativeActions = listOf(NativeAction("Reply", createPendingIntent())),
      )
      val compactNotification = richNotification.copy(body = "Alice: first message", nativeActions = emptyList())
      processor.onNotificationPosted(richNotification)
      processor.dismissFromWatch(1)
      watchSyncer.syncedNotifications.clear()

      processor.onActiveNotificationsResynced(listOf(compactNotification))

      watchSyncer.syncedNotifications.shouldBeEmpty()
   }

   @Test
   fun `A changed notification dismissed from watch comes back and is no longer dismissed`() = runTest {
      val notification = ParsedNotification("key", "com.app", "Title", "sTitle", "Body", Instant.ofEpochSecond(1_767_554_305))
      processor.onNotificationPosted(notification)
      processor.dismissFromWatch(1)
      watchSyncer.syncedNotifications.clear()

      processor.onNotificationPosted(notification.copy(body = "New message"))
      processor.onNotificationPosted(notification, suppressVibration = true)

      watchSyncer.syncedNotifications.map { it.systemData.body }.shouldContainExactly("New message", "Body")
   }

   @Test
   fun `Removing a notification dismissed from watch from the phone forgets the dismissal`() = runTest {
      val notification = ParsedNotification("key", "com.app", "Title", "sTitle", "Body", Instant.ofEpochSecond(1_767_554_305))
      processor.onNotificationPosted(notification)
      processor.dismissFromWatch(1)
      processor.onNotificationDismissed("key")
      watchSyncer.syncedNotifications.clear()

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.map { it.systemData }.shouldContainExactly(notification)
   }

   @Test
   fun `A resync forgets dismissals of notifications no longer on the phone`() = runTest {
      val notification = ParsedNotification("key", "com.app", "Title", "sTitle", "Body", Instant.ofEpochSecond(1_767_554_305))
      processor.onNotificationPosted(notification)
      processor.dismissFromWatch(1)
      processor.onActiveNotificationsResynced(listOf(notification.copy(key = "other")))
      watchSyncer.syncedNotifications.clear()

      processor.onNotificationPosted(notification)

      watchSyncer.syncedNotifications.map { it.systemData }.shouldContainExactly(notification)
   }

   @Test
   fun `Dismiss from watch survives an app restart`() = runTest {
      val notification = ParsedNotification("key", "com.app", "Title", "sTitle", "Body", Instant.ofEpochSecond(1_767_554_305))
      processor.onNotificationPosted(notification)
      processor.dismissFromWatch(1)

      val restartedSyncer = FakeWatchSyncer()
      val restarted = NotificationProcessor(
         context,
         restartedSyncer,
         openController,
         RuleResolver(rulesRepository),
         globalPreferences,
         pauseController,
         historyInserter,
         phoneStateDetector,
         DefaultCoroutineScope(processorCoroutineScope.backgroundScope.coroutineContext),
         serviceController,
         androidVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM
      )
      restarted.onActiveNotificationsResynced(listOf(notification))

      restartedSyncer.syncedNotifications.shouldBeEmpty()
   }

   private class FakePhoneStateDetector : PhoneStateDetector {
      var phoneUnlocked = false

      override fun isPhoneUnlocked(): Boolean {
         return phoneUnlocked
      }
   }
}
