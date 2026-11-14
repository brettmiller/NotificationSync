package com.matejdro.pebblenotificationcenter.notification

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import app.cash.turbine.test
import com.matejdro.pebblenotificationcenter.common.test.InMemoryDataStore
import com.matejdro.pebblenotificationcenter.notification.model.Action
import com.matejdro.pebblenotificationcenter.rules.GlobalPreferenceKeys
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.set
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import si.inova.kotlinova.core.test.fakes.FakeActivity

class ActionOrderRepositoryImplTest {
   private val context = FakeActivity()
   private val preferenceStore = InMemoryDataStore(emptyPreferences())
   private lateinit var repo: ActionOrderRepositoryImpl

   @BeforeEach
   fun setUp() {
      context.resources.putString(R.string.dismiss, "Dismiss")
      context.resources.putString(R.string.pause_app, "Mute for now")
      context.resources.putString(R.string.unpause_app, "Unmute app")
      context.resources.putString(R.string.pause_conversation, "Mute chat for now")
      context.resources.putString(R.string.unpause_conversation, "Unmute chat")
      context.resources.putString(R.string.other_actions, "Apps' own actions (Reply, Archive…) go here")
      context.resources.putString(R.string.snooze, "Snooze")
      context.resources.putString(R.string.show_image, "Show image")
      context.resources.putString(R.string.silence_app, "Mute app")

      repo = ActionOrderRepositoryImpl(context, preferenceStore)
   }

   @Test
   fun `Start with default actions, all enabled`() = runTest {
      repo.getList().test {
         runCurrent()

         expectMostRecentItem() shouldBe listOf(
            ActionOrderEntry("dismiss", "Dismiss", enabled = true, canDisable = false),
            ActionOrderEntry("show_image", "Show image", enabled = true, canDisable = true),
            ActionOrderEntry("other", "Apps' own actions (Reply, Archive…) go here", enabled = true, canDisable = false),
            ActionOrderEntry("snooze", "Snooze", enabled = true, canDisable = true),
            ActionOrderEntry("pause_app", "Mute for now", enabled = true, canDisable = true),
            ActionOrderEntry("silence_app", "Mute app", enabled = true, canDisable = true),
            ActionOrderEntry("pause_conversation", "Mute chat for now", enabled = true, canDisable = true),
         )
      }
   }

   @Test
   fun `Migrate stored title list to ids, keeping order`() = runTest {
      preferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.actionOrder] = listOf(
            "Other actions",
            "Reply",
            "Unpause app",
            "Show image",
            "Pause app",
            "Pause convo",
            "Unpause convo",
            "Dismiss",
            "Mute app",
         )
      }

      val expected = listOf(
         "other",
         "pause_app",
         "show_image",
         "pause_conversation",
         "dismiss",
         "silence_app",
         "snooze",
      )

      repo.getList().first().map { it.id } shouldBe expected
      ActionOrderRepositoryImpl(context, preferenceStore).getList().first().map { it.id } shouldBe expected
   }

   @Test
   fun `Do not migrate again when ids are already stored`() = runTest {
      repo.sort(listOf(Action.TaskerTask("Dismiss", 0u)))

      val stored = preferenceStore.data.first()[GlobalPreferenceKeys.actionOrder]
      ActionOrderRepositoryImpl(context, preferenceStore).getList().first().map { it.id } shouldBe stored
      stored.contains("tasker:Dismiss") shouldBe true
   }

   @Test
   fun `Reorder list items by id`() = runTest {
      repo.getList().test {
         runCurrent()
         repo.moveOrder("pause_app", 0)
         runCurrent()

         expectMostRecentItem().map { it.id } shouldBe listOf(
            "pause_app",
            "dismiss",
            "show_image",
            "other",
            "snooze",
            "silence_app",
            "pause_conversation",
         )
      }
   }

   @Test
   fun `Switch an action off and on again`() = runTest {
      repo.setEnabled("silence_app", false)
      repo.getList().first().first { it.id == "silence_app" }.enabled shouldBe false
      ActionOrderRepositoryImpl(context, preferenceStore).getList().first()
         .first { it.id == "silence_app" }.enabled shouldBe false

      repo.setEnabled("silence_app", true)
      repo.getList().first().first { it.id == "silence_app" }.enabled shouldBe true
   }

   @Test
   fun `Sort provided list according to the default order`() = runTest {
      val inputList = listOf(
         Action.PauseApp("Mute for now", 0u),
         Action.Dismiss("Dismiss", 1u),
         Action.Snooze("Snooze", 2u),
      )

      repo.sort(inputList) shouldBe listOf(
         Action.Dismiss("Dismiss", 1u),
         Action.Snooze("Snooze", 2u),
         Action.PauseApp("Mute for now", 0u),
      )
   }

   @Test
   fun `Sort provided list according to the stored action order`() = runTest {
      repo.getList().first()
      repo.moveOrder("dismiss", 5)

      val inputList = listOf(
         Action.PauseApp("Mute for now", 0u),
         Action.Dismiss("Dismiss", 1u),
         Action.Snooze("Snooze", 2u),
      )

      repo.sort(inputList) shouldBe listOf(
         Action.Snooze("Snooze", 2u),
         Action.PauseApp("Mute for now", 0u),
         Action.Dismiss("Dismiss", 1u),
      )
   }

   @Test
   fun `Sort drops disabled actions, matching pause and unpause to one id`() = runTest {
      repo.setEnabled("pause_app", false)
      repo.setEnabled("snooze", false)

      repo.sort(
         listOf(
            Action.Dismiss("Dismiss", 0u),
            Action.Snooze("Snooze", 1u),
            Action.PauseApp("Unmute app", 2u),
            Action.SilenceApp("Mute app", 3u),
         )
      ) shouldBe listOf(
         Action.Dismiss("Dismiss", 0u),
         Action.SilenceApp("Mute app", 3u),
      )

      repo.sort(listOf(Action.PauseApp("Mute for now", 2u))) shouldBe emptyList()
   }

   @Test
   fun `Sort never drops Dismiss`() = runTest {
      preferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.disabledActions] = setOf("dismiss")
      }

      repo.sort(listOf(Action.Dismiss("Dismiss", 0u))) shouldBe listOf(Action.Dismiss("Dismiss", 0u))
   }

   @Test
   fun `Tasker tasks are learned after the other entry, app actions are not listed`() = runTest {
      repo.sort(
         listOf(
            Action.Native("Archive", Any(), 2u),
            Action.Reply("Reply", Any(), "key", emptyList(), true, 3u),
            Action.TaskerTask("Lights", 4u),
         )
      )

      repo.getList().first().map { it.id } shouldBe listOf(
         "dismiss",
         "show_image",
         "other",
         "tasker:Lights",
         "snooze",
         "pause_app",
         "silence_app",
         "pause_conversation",
      )
      repo.getList().first().first { it.id == "tasker:Lights" }.title shouldBe "Lights"
   }

   @Test
   fun `App actions stay one block at the other entry in the app's order`() = runTest {
      val intent = Any()
      repo.moveOrder("other", 0)

      repo.sort(
         listOf(
            Action.Dismiss("Dismiss", 0u),
            Action.Native("Zebra", intent, 1u),
            Action.TaskerTask("Lights", 2u),
            Action.Native("Archive", intent, 3u),
            Action.Snooze("Snooze", 4u),
         )
      ) shouldBe listOf(
         Action.Native("Zebra", intent, 1u),
         Action.Native("Archive", intent, 3u),
         Action.TaskerTask("Lights", 2u),
         Action.Dismiss("Dismiss", 0u),
         Action.Snooze("Snooze", 4u),
      )
   }

   @Test
   fun `App actions are never dropped, even if switched off before`() = runTest {
      val intent = Any()
      preferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.actionOrderVersion] = 1
         prefs[GlobalPreferenceKeys.actionOrder] = listOf("dismiss", "other", "app:Archive")
         prefs[GlobalPreferenceKeys.disabledActions] = setOf("app:Archive", "snooze")
      }

      repo.sort(listOf(Action.Native("Archive", intent, 1u), Action.Snooze("Snooze", 2u))) shouldBe
         listOf(Action.Native("Archive", intent, 1u))
   }

   @Test
   fun `Stored app entries are cleaned up and never listed`() = runTest {
      preferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.actionOrderVersion] = 1
         prefs[GlobalPreferenceKeys.actionOrder] = listOf("dismiss", "other", "app:Archive", "snooze")
         prefs[GlobalPreferenceKeys.disabledActions] = setOf("app:Archive", "snooze")
      }

      repo.getList().first().none { it.id.startsWith("app:") } shouldBe true
      preferenceStore.data.first()[GlobalPreferenceKeys.disabledActions] shouldBe setOf("snooze")

      ActionOrderRepositoryImpl(context, preferenceStore).getList().first().none { it.id.startsWith("app:") } shouldBe true
      preferenceStore.data.first()[GlobalPreferenceKeys.disabledActions] shouldBe setOf("snooze")
   }

   @Test
   fun `Moving uses the listed positions, not the stored ones`() = runTest {
      preferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.actionOrder] = listOf("Dismiss", "Archive", "Other actions", "Snooze")
      }

      repo.moveOrder("snooze", 1)

      repo.getList().first().map { it.id }.take(3) shouldBe listOf("dismiss", "snooze", "other")
   }

   @Test
   fun `Tasker task migrated as an app entry keeps its position once seen`() = runTest {
      preferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.actionOrder] = listOf("Lights", "Dismiss")
      }

      // Not seen yet: an unrelated move must not lose the task's old place
      repo.moveOrder("snooze", 1)

      repo.sort(listOf(Action.Dismiss("Dismiss", 0u), Action.TaskerTask("Lights", 1u))) shouldBe listOf(
         Action.TaskerTask("Lights", 1u),
         Action.Dismiss("Dismiss", 0u),
      )

      repo.getList().first().map { it.id }.take(3) shouldBe listOf("tasker:Lights", "dismiss", "snooze")
   }
}
