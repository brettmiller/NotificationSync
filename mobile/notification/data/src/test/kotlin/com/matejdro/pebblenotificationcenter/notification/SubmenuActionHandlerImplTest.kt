package com.matejdro.pebblenotificationcenter.notification

import android.app.createPendingIntent
import com.matejdro.pebblenotificationcenter.FakeNotificationServiceController
import com.matejdro.pebblenotificationcenter.bluetooth.FakeSubmenuController
import com.matejdro.pebblenotificationcenter.bluetooth.SubmenuItem
import com.matejdro.pebblenotificationcenter.bluetooth.SubmenuType
import com.matejdro.pebblenotificationcenter.notification.model.Action
import com.matejdro.pebblenotificationcenter.notification.model.NativeAction
import com.matejdro.pebblenotificationcenter.notification.model.ParsedNotification
import com.matejdro.pebblenotificationcenter.notification.model.ProcessedNotification
import com.matejdro.pebblenotificationcenter.rules.FakeRulesRepository
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.submenus.ReplySubmenuPayload
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.time.Duration.Companion.minutes

class SubmenuActionHandlerImplTest {
   private val submenuController = FakeSubmenuController()
   private val serviceController = FakeNotificationServiceController()
   private val notifications = FakeNotificationRepository()

   private val mainActionHandler = FakeActionHandler()
   private val rulesRepository = FakeRulesRepository()

   private val actionHandler = SubmenuActionHandlerImpl(
      submenuController,
      serviceController,
      notifications,
      mainActionHandler,
      rulesRepository,
   )

   @Test
   fun `Send reply response to the service controller`() = runTest {
      val intent1 = createPendingIntent()
      val intent2 = createPendingIntent()

      submenuController.showSubmenuOnTheWatch(
         2u,
         SubmenuType.REPLY_ANSWERS,
         listOf(
            SubmenuItem(
               "Short text 1",
               ReplySubmenuPayload("Longer text 1", intent1, "inputKey")
            ),
            SubmenuItem(
               "Short text 2",
               ReplySubmenuPayload("Longer text 2", intent2, "inputKey")
            ),
         )
      )

      actionHandler.handleSubmenuAction(2u, SubmenuType.REPLY_ANSWERS, 1)

      serviceController.lastTriggeredReplyAction shouldBe
         NativeAction("Longer text 2", intent2, "inputKey")
   }

   @Test
   fun `Send voice reply response to the service controller`() = runTest {
      val intent1 = createPendingIntent()
      val intent2 = createPendingIntent()

      submenuController.showSubmenuOnTheWatch(
         2u,
         SubmenuType.REPLY_ANSWERS,
         listOf(
            SubmenuItem(
               "Short text 1",
               ReplySubmenuPayload("Longer text 1", intent1, "inputKey")
            ),
            SubmenuItem(
               "Short text 2",
               ReplySubmenuPayload("Longer text 2", intent2, "inputKey")
            ),
         )
      )

      actionHandler.handleSubmenuAction(
         2u,
         SubmenuType.REPLY_ANSWERS,
         0,
         "Hello from the watch"
      )

      serviceController.lastTriggeredReplyAction shouldBe
         NativeAction("Hello from the watch", intent1, "inputKey")
   }

   @Test
   fun `Send snooze response to the service controller`() = runTest {
      notifications.putNotification(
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
            bucketId = 2
         ),
      )

      submenuController.showSubmenuOnTheWatch(
         2u,
         SubmenuType.SNOOZE,
         listOf(
            SubmenuItem(
               "10 min",
               10.minutes
            ),
            SubmenuItem(
               "10 min",
               20.minutes
            ),
         )
      )

      actionHandler.handleSubmenuAction(2u, SubmenuType.SNOOZE, 0)

      serviceController.lastSnooze shouldBe
         ("keyNotification" to 10.minutes)
   }

   @Test
   fun `A mute menu item runs that action`() = runTest {
      submenuController.showSubmenuOnTheWatch(2u, SubmenuType.MUTE_MENU, listOf(SubmenuItem("Mute channel", 5.toUByte())))

      actionHandler.handleSubmenuAction(2u, SubmenuType.MUTE_MENU, 0) shouldBe true

      mainActionHandler.lastHandledAction shouldBe FakeActionHandler.HandledAction(2, 5)
   }

   @Test
   fun `Hide channel is set only after the confirmation, not on Cancel`() = runTest {
      rulesRepository.insert("Default Rule")
      notifications.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification("key", "com.example.app", "Example App", "", "Hello", Instant.MIN, channel = "chat"),
            bucketId = 2,
         ),
      )
      val hide = Action.HideChannel("Hide channel (Chats)", 0u, "chat", "Chats")
      val confirmMenu = listOf(SubmenuItem("Cancel", Unit), SubmenuItem("Yes, hide ‘Chats’", hide))

      submenuController.showSubmenuOnTheWatch(2u, SubmenuType.HIDE_CHANNEL_CONFIRM, confirmMenu)
      actionHandler.handleSubmenuAction(2u, SubmenuType.HIDE_CHANNEL_CONFIRM, 0) shouldBe true
      rulesRepository.getAll().first().data.orEmpty().map { it.id } shouldBe listOf(1)
      serviceController.resyncActiveNotificationsCalled shouldBe false

      submenuController.showSubmenuOnTheWatch(2u, SubmenuType.HIDE_CHANNEL_CONFIRM, confirmMenu)
      actionHandler.handleSubmenuAction(2u, SubmenuType.HIDE_CHANNEL_CONFIRM, 1) shouldBe true
      val preferences = rulesRepository.getRulePreferences(2).first()
      preferences[RuleOption.conditionNotificationChannels] shouldBe setOf("chat")
      preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
      serviceController.resyncActiveNotificationsCalled shouldBe true
   }

   @Test
   fun `Hide app is set only after the confirmation, not on Cancel`() = runTest {
      rulesRepository.insert("Default Rule")
      notifications.putNotification(
         2,
         ProcessedNotification(
            ParsedNotification("key", "com.example.app", "Example App", "", "Hello", Instant.MIN, channel = "chat"),
            bucketId = 2,
         ),
      )
      val hide = Action.HideApp("Hide Example App", 0u)
      val confirmMenu = listOf(SubmenuItem("Cancel", Unit), SubmenuItem("Yes, hide ‘Example App’", hide))

      submenuController.showSubmenuOnTheWatch(2u, SubmenuType.HIDE_APP_CONFIRM, confirmMenu)
      actionHandler.handleSubmenuAction(2u, SubmenuType.HIDE_APP_CONFIRM, 0) shouldBe true
      rulesRepository.getAll().first().data.orEmpty().map { it.id } shouldBe listOf(1)
      serviceController.resyncActiveNotificationsCalled shouldBe false

      submenuController.showSubmenuOnTheWatch(2u, SubmenuType.HIDE_APP_CONFIRM, confirmMenu)
      actionHandler.handleSubmenuAction(2u, SubmenuType.HIDE_APP_CONFIRM, 1) shouldBe true
      val preferences = rulesRepository.getRulePreferences(2).first()
      preferences[RuleOption.conditionAppPackage] shouldBe "com.example.app"
      preferences[RuleOption.conditionNotificationChannels] shouldBe emptySet()
      preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
      serviceController.resyncActiveNotificationsCalled shouldBe true
   }
}
