package com.matejdro.pebblenotificationcenter.notification

import android.app.createPendingIntent
import android.graphics.drawable.Icon
import com.matejdro.pebblenotificationcenter.FakeNotificationServiceController
import com.matejdro.pebblenotificationcenter.bluetooth.FakeSubmenuController
import com.matejdro.pebblenotificationcenter.bluetooth.SubmenuItem
import com.matejdro.pebblenotificationcenter.bluetooth.SubmenuType
import com.matejdro.pebblenotificationcenter.bluetooth.images.FakeImageSender
import com.matejdro.pebblenotificationcenter.notification.model.Action
import com.matejdro.pebblenotificationcenter.notification.model.ParsedNotification
import com.matejdro.pebblenotificationcenter.notification.model.PauseStatus
import com.matejdro.pebblenotificationcenter.notification.model.ProcessedNotification
import com.matejdro.pebblenotificationcenter.rules.FakeRulesRepository
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RULE_ID_DEFAULT_SETTINGS
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.setTo
import com.matejdro.pebblenotificationcenter.submenus.ReplySubmenuPayload
import com.matejdro.pebblenotificationcenter.tasker.FakeTaskerTaskStarter
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.maps.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import si.inova.kotlinova.core.test.fakes.FakeResources
import java.time.Instant
import kotlin.time.Duration.Companion.minutes

class ActionHandlerImplTest {
   private val repo = FakeNotificationRepository()
   private val servicecontroller = FakeNotificationServiceController()
   private val submenuController = FakeSubmenuController()

   private val resources = FakeResources()

   private val rulesRepository = FakeRulesRepository()

   private val pauseController = FakePauseController()

   private val imageSender = FakeImageSender()

   private val taskerTaskStarter = FakeTaskerTaskStarter()

   private val actionOrderRepository = FakeActionOrderRepository()

   private val handler = ActionHandlerImpl(
      repo,
      servicecontroller,
      submenuController,
      RuleResolver(rulesRepository),
      rulesRepository,
      resources,
      pauseController,
      imageSender,
      taskerTaskStarter,
      actionOrderRepository,
   )

   @BeforeEach
   fun setUp() {
      resources.putString(R.string.voice, "- Voice -")
      resources.putString(R.string.minutes_suffix_short) { "${it.elementAt(0)} min" }
   }

   @Test
   fun `Return false when notification does not exist in the repo`() = runTest {
      insertDefaultRules()

      handler.handleAction(2, 2) shouldBe false
   }

   @Test
   fun `Return false when notification exists but the action does not exist`() = runTest {
      insertDefaultRules()

      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification(
               "",
               "",
               "",
               "",
               "Hello",
               Instant.MIN,
            ),
            actions = emptyList()
         ),
      )

      handler.handleAction(2, 2) shouldBe false
   }

   @Test
   fun `Return false when notification and actions exist but the controller fails with dismissal`() = runTest {
      insertDefaultRules()

      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification(
               "",
               "",
               "",
               "",
               "Hello",
               Instant.MIN,
            ),
            actions = listOf(
               Action.Dismiss("Dismiss", 0u)
            )
         ),
      )

      servicecontroller.returnValue = false

      handler.handleAction(2, 0) shouldBe false
   }

   @Test
   fun `Forward dismiss action to controller`() = runTest {
      insertDefaultRules()

      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification(
               "keyNotification",
               "",
               "",
               "",
               "Hello",
               Instant.MIN,
            ),
            actions = listOf(
               Action.Dismiss("Dismiss", 0u)
            )
         ),
      )

      servicecontroller.returnValue = true

      handler.handleAction(2, 0) shouldBe true

      servicecontroller.lastCancelledNotification shouldBe "keyNotification"
   }

   @Test
   fun `Dismiss from watch goes through the service lock and never cancels on the phone`() = runTest {
      insertDefaultRules()

      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification("keyNotification", "", "", "", "Hello", Instant.MIN),
            bucketId = 2,
            actions = listOf(
               Action.Dismiss("Dismiss", 0u),
               Action.DismissFromWatch("Dismiss from watch", 1u),
            )
         ),
      )

      handler.handleAction(2, 1) shouldBe true

      servicecontroller.lastDismissedFromWatch shouldBe 2
      servicecontroller.lastCancelledNotification shouldBe null
   }

   @Test
   fun `Action ids with the dismiss bit set resolve to the same action`() = runTest {
      insertDefaultRules()

      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification("keyNotification", "", "", "", "Hello", Instant.MIN),
            bucketId = 2,
            actions = listOf(
               Action.Dismiss("Dismiss", 0u),
               Action.DismissFromWatch("Dismiss from watch", 1u),
            )
         ),
      )

      handler.handleAction(2, 0x81) shouldBe true

      servicecontroller.lastDismissedFromWatch shouldBe 2
   }

   @Test
   fun `Forward native action to controller`() = runTest {
      insertDefaultRules()

      val intent = createPendingIntent()

      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification(
               "keyNotification",
               "",
               "",
               "",
               "Hello",
               Instant.MIN,
            ),
            actions = listOf(
               Action.Native("Mark as read", intent, 0u)
            )
         ),
      )

      servicecontroller.returnValue = true

      handler.handleAction(2, 0) shouldBe true

      servicecontroller.lastTriggeredIntent shouldBeSameInstanceAs intent
   }

   @Test
   fun `Open submenu on the watch with reply and voice options`() = runTest {
      insertDefaultRules()

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.replyCannedTexts setTo emptyList()
      )

      val intent = createPendingIntent()

      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification(
               "keyNotification",
               "",
               "",
               "",
               "Hello",
               Instant.MIN,
            ),
            actions = listOf(
               Action.Reply(
                  title = "Mark as read",
                  intent = intent,
                  "ResultKey",
                  listOf("Message A", "Message B", "Message C"),
                  allowFreeFormInput = true,
                  id = 0u,
               )
            ),
            bucketId = 2
         ),
      )

      handler.handleAction(2, 0) shouldBe true

      submenuController.sentMenus.toMap().shouldBe(
         mapOf(
            FakeSubmenuController.MenuItemKey(2u, SubmenuType.REPLY_ANSWERS) to listOf(
               SubmenuItem(
                  "- Voice -",
                  ReplySubmenuPayload("", intent, "ResultKey"),
                  voiceInput = true
               ),
               SubmenuItem(
                  "Message A",
                  ReplySubmenuPayload("Message A", intent, "ResultKey")
               ),
               SubmenuItem(
                  "Message B",
                  ReplySubmenuPayload("Message B", intent, "ResultKey")
               ),
               SubmenuItem(
                  "Message C",
                  ReplySubmenuPayload("Message C", intent, "ResultKey")
               )
            )
         )
      )

      servicecontroller.lastTriggeredIntent shouldBe null
   }

   @Test
   @Suppress("LongMethod") // Lots of test examples
   fun `Add user provided canned texts`() = runTest {
      insertDefaultRules()

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.replyCannedTexts setTo listOf("Custom A", "Custom B")
      )

      val intent = createPendingIntent()

      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification(
               "keyNotification",
               "",
               "",
               "",
               "Hello",
               Instant.MIN,
            ),
            actions = listOf(
               Action.Reply(
                  title = "Mark as read",
                  intent = intent,
                  "ResultKey",
                  listOf("Message A", "Message B", "Message C"),
                  allowFreeFormInput = true,
                  id = 0u,
               )
            ),
            bucketId = 2
         ),
      )

      handler.handleAction(2, 0) shouldBe true

      submenuController.sentMenus.toMap().shouldContainExactly(
         mapOf(
            FakeSubmenuController.MenuItemKey(2u, SubmenuType.REPLY_ANSWERS) to listOf(
               SubmenuItem(
                  "- Voice -",
                  ReplySubmenuPayload("", intent, "ResultKey"),
                  voiceInput = true
               ),
               SubmenuItem(
                  "Custom A",
                  ReplySubmenuPayload("Custom A", intent, "ResultKey")
               ),
               SubmenuItem(
                  "Custom B",
                  ReplySubmenuPayload("Custom B", intent, "ResultKey")
               ),
               SubmenuItem(
                  "Message A",
                  ReplySubmenuPayload("Message A", intent, "ResultKey")
               ),
               SubmenuItem(
                  "Message B",
                  ReplySubmenuPayload("Message B", intent, "ResultKey")
               ),
               SubmenuItem(
                  "Message C",
                  ReplySubmenuPayload("Message C", intent, "ResultKey")
               )
            )
         )
      )

      servicecontroller.lastTriggeredIntent shouldBe null
   }

   @Test
   fun `Disable user provided and voice entries when app does not allow freeform`() = runTest {
      insertDefaultRules()

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.replyCannedTexts setTo listOf("Custom A", "Custom B")
      )

      val intent = createPendingIntent()

      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification(
               "keyNotification",
               "",
               "",
               "",
               "Hello",
               Instant.MIN,
            ),
            actions = listOf(
               Action.Reply(
                  title = "Mark as read",
                  intent = intent,
                  "ResultKey",
                  listOf("Message A", "Message B", "Message C"),
                  allowFreeFormInput = false,
                  id = 0u,
               )
            ),
            bucketId = 2
         ),
      )

      handler.handleAction(2, 0) shouldBe true

      submenuController.sentMenus.toMap().shouldContainExactly(
         mapOf(
            FakeSubmenuController.MenuItemKey(2u, SubmenuType.REPLY_ANSWERS) to listOf(
               SubmenuItem(
                  "Message A",
                  ReplySubmenuPayload("Message A", intent, "ResultKey")
               ),
               SubmenuItem(
                  "Message B",
                  ReplySubmenuPayload("Message B", intent, "ResultKey")
               ),
               SubmenuItem(
                  "Message C",
                  ReplySubmenuPayload("Message C", intent, "ResultKey")
               )
            )
         )
      )

      servicecontroller.lastTriggeredIntent shouldBe null
   }

   @Test
   fun `Toggle app pause action`() = runTest {
      insertDefaultRules()

      val notification = ParsedNotification(
         "keyNotification",
         "",
         "",
         "",
         "Hello",
         Instant.MIN,
      )
      repo.putNotification(
         2,
         ProcessedNotification(
            notification,
            actions = listOf(
               Action.PauseApp("Toggle app pause", 0u)
            )
         ),
      )

      servicecontroller.returnValue = true

      handler.handleAction(2, 0) shouldBe true

      pauseController.toggledAppNotifications.shouldContainExactly(notification)
   }

   @Test
   fun `Toggle conversation pause action`() = runTest {
      insertDefaultRules()

      val notification = ParsedNotification(
         "keyNotification",
         "",
         "",
         "",
         "Hello",
         Instant.MIN,
      )
      repo.putNotification(
         2,
         ProcessedNotification(
            notification,
            actions = listOf(
               Action.PauseConversation("Toggle conversation pause", 0u)
            )
         ),
      )

      servicecontroller.returnValue = true

      handler.handleAction(2, 0) shouldBe true

      pauseController.toggledConversationNotifications.shouldContainExactly(notification)
   }

   @Test
   fun `Silence app action creates muted app rule`() = runTest {
      insertDefaultRules()

      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification(
               "keyNotification",
               "com.example.app",
               "Example App",
               "",
               "Hello",
               Instant.MIN,
            ),
            actions = listOf(
               Action.SilenceApp("Silence app", 0u)
            )
         ),
      )

      handler.handleAction(2, 0) shouldBe true

      val preferences = rulesRepository.getRulePreferences(2).first()
      preferences[RuleOption.conditionAppPackage] shouldBe "com.example.app"
      preferences[RuleOption.conditionNotificationChannels] shouldBe emptySet()
      preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.MUTE
   }

   private fun putGroup() {
      fun put(id: Int, key: String, ongoing: Boolean = false) = repo.putNotification(
         id,
         ProcessedNotification(
            ParsedNotification(key, "com.example.app", "Example App", "", "Hello", Instant.MIN, isOngoing = ongoing),
            bucketId = id,
         ),
      )
      put(2, "keyA")
      put(3, "keyB", ongoing = true)
      put(4, "keyC")
   }

   @Test
   fun `Group dismiss cancels every listed notification on the phone except ongoing ones`() = runTest {
      insertDefaultRules()
      putGroup()

      handler.handleGroupAction(0, listOf(2, 3, 4)) shouldBe true

      servicecontroller.cancelledNotifications.shouldContainExactly("keyA", "keyC")
      servicecontroller.dismissedFromWatch.shouldBeEmpty()
   }

   @Test
   fun `Group dismiss from watch removes every listed notification from the watch only`() = runTest {
      insertDefaultRules()
      putGroup()

      handler.handleGroupAction(1, listOf(2, 3, 4, 99)) shouldBe true

      servicecontroller.dismissedFromWatch.shouldContainExactly(2, 3, 4)
      servicecontroller.cancelledNotifications.shouldBeEmpty()
   }

   @Test
   fun `Group mute pauses the app once and leaves an already muted app muted`() = runTest {
      insertDefaultRules()
      putGroup()

      handler.handleGroupAction(2, listOf(2, 3, 4)) shouldBe true
      pauseController.toggledAppNotifications.map { it.key }.shouldContainExactly("keyA")

      pauseController.pauseStatuses[repo.getNotification(2)!!.systemData] = PauseStatus(app = true)
      handler.handleGroupAction(2, listOf(2, 3, 4)) shouldBe true
      pauseController.toggledAppNotifications.map { it.key }.shouldContainExactly("keyA")
   }

   @Test
   fun `Group always mute creates the muted app rule`() = runTest {
      insertDefaultRules()
      putGroup()

      handler.handleGroupAction(3, listOf(2, 3, 4)) shouldBe true

      val preferences = rulesRepository.getRulePreferences(2).first()
      preferences[RuleOption.conditionAppPackage] shouldBe "com.example.app"
      preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.MUTE
   }

   @Test
   fun `Group action with no known notification or an unknown kind fails`() = runTest {
      insertDefaultRules()
      putGroup()

      handler.handleGroupAction(0, listOf(98, 99)) shouldBe false
      handler.handleGroupAction(9, listOf(2)) shouldBe false
   }

   @Test
   fun `Silence app puts the app rule before the app's channel rules, as the Rules tab does`() = runTest {
      insertDefaultRules()
      rulesRepository.insert("Example App: Chats")
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo "com.example.app",
         RuleOption.conditionNotificationChannels setTo setOf("chats"),
         RuleOption.masterSwitch setTo MasterSwitch.SHOW,
      )

      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification("keyNotification", "com.example.app", "Example App", "", "Hello", Instant.MIN),
            actions = listOf(Action.SilenceApp("Silence app", 0u))
         ),
      )

      handler.handleAction(2, 0) shouldBe true

      rulesRepository.getAll().first().data.orEmpty().map { it.name }
         .shouldContainExactly("Default Rule", "Example App", "Example App: Chats")
   }

   @Test
   fun `Lookup actions by ID, not by index`() = runTest {
      insertDefaultRules()

      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification(
               "keyNotification",
               "",
               "",
               "",
               "Hello",
               Instant.MIN,
            ),
            actions = listOf(
               Action.Native("Mark as read", createPendingIntent(), 1u),
               Action.Dismiss("Dismiss", 0u),
            )
         ),
      )

      servicecontroller.returnValue = true

      handler.handleAction(2, 0) shouldBe true

      servicecontroller.lastCancelledNotification shouldBe "keyNotification"
   }

   @Test
   fun `Open submenu on the watch with the snooze options`() = runTest {
      insertDefaultRules()

      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification(
               "keyNotification",
               "",
               "",
               "",
               "Hello",
               Instant.MIN,
            ),
            actions = listOf(
               Action.Snooze(
                  title = "Snooze",
                  id = 0u,
               )
            ),
            bucketId = 2
         ),
      )

      handler.handleAction(2, 0) shouldBe true

      submenuController.sentMenus.toMap().shouldBe(
         mapOf(
            FakeSubmenuController.MenuItemKey(2u, SubmenuType.SNOOZE) to listOf(
               SubmenuItem(
                  "10 min",
                  10.minutes,
               ),
               SubmenuItem(
                  "30 min",
                  30.minutes,
               ),
               SubmenuItem(
                  "60 min",
                  60.minutes,
               ),
               SubmenuItem(
                  "90 min",
                  90.minutes,
               ),
            )
         )
      )

      servicecontroller.lastTriggeredIntent shouldBe null
   }

   @Test
   fun `Send bitmap to the watch when triggering show image action`() = runTest {
      insertDefaultRules()

      val icon = Icon.createWithContentUri("content://image")

      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification(
               "keyNotification",
               "",
               "",
               "",
               "Hello",
               Instant.MIN,
               largeImage = icon
            ),
            actions = listOf(
               Action.ShowImage(
                  title = "Show image",
                  id = 0u,
               )
            ),
            bucketId = 2
         ),
      )

      handler.handleAction(2, 0) shouldBe true
      imageSender.lastSentIcon shouldBe icon
      servicecontroller.lastTriggeredIntent shouldBe null
   }

   @Test
   fun `Trigger tasker task`() = runTest {
      insertDefaultRules()

      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification(
               "keyNotification",
               "",
               "",
               "",
               "Hello",
               Instant.MIN,
            ),
            actions = listOf(
               Action.TaskerTask(
                  title = "TheTask",
                  id = 0u,
               )
            ),
            bucketId = 2
         ),
      )

      handler.handleAction(2, 0) shouldBe true
      taskerTaskStarter.startedTasks.shouldContainExactly("TheTask")
   }

   @Test
   fun `Mute channel creates a muted channel rule and re-checks the notifications`() = runTest {
      insertDefaultRules()
      putChannelNotification(Action.MuteChannel("Mute channel (Chats)", 0u, "chat", "Chats", muted = false))

      handler.handleAction(2, 0) shouldBe true

      val preferences = rulesRepository.getRulePreferences(2).first()
      preferences[RuleOption.conditionAppPackage] shouldBe "com.example.app"
      preferences[RuleOption.conditionNotificationChannels] shouldBe setOf("chat")
      preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.MUTE
      rulesRepository.getAll().first().data.orEmpty().first { it.id == 2 }.name shouldBe "Example App: Chats"
      servicecontroller.resyncActiveNotificationsCalled shouldBe true
   }

   @Test
   fun `Unmute channel deletes a channel rule that only muted`() = runTest {
      insertDefaultRules()
      putChannelNotification(Action.MuteChannel("Mute channel (Chats)", 0u, "chat", "Chats", muted = false))
      handler.handleAction(2, 0)
      putChannelNotification(Action.MuteChannel("Unmute channel (Chats)", 0u, "chat", "Chats", muted = true))

      handler.handleAction(2, 0) shouldBe true

      rulesRepository.getAll().first().data.orEmpty().map { it.id } shouldBe listOf(1)
   }

   @Test
   fun `Hide channel only asks for confirmation, Cancel first`() = runTest {
      insertDefaultRules()
      resources.putString(R.string.cancel, "Cancel")
      resources.putString(R.string.hide_channel_confirm) { "Yes, hide ‘${it.elementAt(0)}’" }
      val hide = Action.HideChannel("Hide channel (Chats)", 0u, "chat", "Chats")
      putChannelNotification(hide)

      handler.handleAction(2, 0) shouldBe true

      submenuController.sentMenus.toMap() shouldBe mapOf(
         FakeSubmenuController.MenuItemKey(2u, SubmenuType.HIDE_CHANNEL_CONFIRM) to listOf(
            SubmenuItem("Cancel", Unit),
            SubmenuItem("Yes, hide ‘Chats’", hide),
         )
      )
      rulesRepository.getAll().first().data.orEmpty().map { it.id } shouldBe listOf(1)
   }

   @Test
   fun `Hide app only asks for confirmation naming the app, Cancel first`() = runTest {
      insertDefaultRules()
      resources.putString(R.string.cancel, "Cancel")
      resources.putString(R.string.hide_channel_confirm) { "Yes, hide ‘${it.elementAt(0)}’" }
      val hide = Action.HideApp("Hide Example App", 0u)
      putChannelNotification(hide)

      handler.handleAction(2, 0) shouldBe true

      submenuController.sentMenus.toMap() shouldBe mapOf(
         FakeSubmenuController.MenuItemKey(2u, SubmenuType.HIDE_APP_CONFIRM) to listOf(
            SubmenuItem("Cancel", Unit),
            SubmenuItem("Yes, hide ‘Example App’", hide),
         )
      )
      rulesRepository.getAll().first().data.orEmpty().map { it.id } shouldBe listOf(1)
   }

   @Test
   fun `Mute menu lists the enabled mute actions with their ids`() = runTest {
      insertDefaultRules()
      actionOrderRepository.setEnabled("Always mute app", false)
      putChannelNotification(
         Action.Dismiss("Dismiss", 0u),
         Action.PauseApp("Mute app for now", 1u),
         Action.MuteChannel("Mute channel (Chats)", 2u, "chat", "Chats", muted = false),
         Action.SilenceApp("Always mute app", 3u),
         Action.MuteMenu("Mute & hide", 4u),
      )

      handler.handleAction(2, 4) shouldBe true

      submenuController.sentMenus.toMap() shouldBe mapOf(
         FakeSubmenuController.MenuItemKey(2u, SubmenuType.MUTE_MENU) to listOf(
            SubmenuItem("Mute app for now", 1.toUByte()),
            SubmenuItem("Mute channel (Chats)", 2.toUByte()),
         )
      )
   }

   private fun putChannelNotification(vararg actions: Action) {
      repo.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification("key", "com.example.app", "Example App", "", "Hello", Instant.MIN, channel = "chat"),
            actions = actions.toList(),
            bucketId = 2,
         ),
      )
   }

   private suspend fun insertDefaultRules() {
      rulesRepository.insert("Default Rule")
   }
}
