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
      context.resources.putString(R.string.other_actions, "App actions go here")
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
            ActionOrderEntry("other", "App actions go here", enabled = true, canDisable = false),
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
         "app:Reply",
         "pause_app",
         "show_image",
         "pause_conversation",
         "dismiss",
         "silence_app",
         "snooze",
      )

      repo.getList().first().map { it.id } shouldBe expected
      preferenceStore.data.first()[GlobalPreferenceKeys.actionOrder] shouldBe expected

      ActionOrderRepositoryImpl(context, preferenceStore).getList().first().map { it.id } shouldBe expected
      preferenceStore.data.first()[GlobalPreferenceKeys.actionOrder] shouldBe expected
   }

   @Test
   fun `Do not migrate again when ids are already stored`() = runTest {
      repo.sort(listOf(Action.Native("Dismiss", Any(), 0u)))

      val stored = preferenceStore.data.first()[GlobalPreferenceKeys.actionOrder]
      ActionOrderRepositoryImpl(context, preferenceStore).getList().first().map { it.id } shouldBe stored
      stored.contains("app:Dismiss") shouldBe true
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
   fun `Learned app actions and Tasker tasks land after the other entry`() = runTest {
      val intent = Any()
      val inputList = listOf(
         Action.PauseApp("Mute for now", 0u),
         Action.Dismiss("Dismiss", 1u),
         Action.Native("Archive", intent, 2u),
         Action.TaskerTask("Lights", 3u),
      )

      repo.sort(inputList) shouldBe listOf(
         Action.Dismiss("Dismiss", 1u),
         Action.Native("Archive", intent, 2u),
         Action.TaskerTask("Lights", 3u),
         Action.PauseApp("Mute for now", 0u),
      )

      repo.getList().first().map { it.id } shouldBe listOf(
         "dismiss",
         "show_image",
         "other",
         "app:Archive",
         "tasker:Lights",
         "snooze",
         "pause_app",
         "silence_app",
         "pause_conversation",
      )
      repo.getList().first().first { it.id == "tasker:Lights" }.title shouldBe "Lights"
   }

   @Test
   fun `Tasker task migrated as an app entry keeps its position once seen`() = runTest {
      preferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.actionOrder] = listOf("Lights", "Dismiss")
      }

      repo.sort(listOf(Action.Dismiss("Dismiss", 0u), Action.TaskerTask("Lights", 1u))) shouldBe listOf(
         Action.TaskerTask("Lights", 1u),
         Action.Dismiss("Dismiss", 0u),
      )

      repo.getList().first().map { it.id }.take(2) shouldBe listOf("tasker:Lights", "dismiss")
      repo.getList().first().none { it.id == "app:Lights" } shouldBe true
   }

   @Test
   fun `Disabled app actions are dropped by their title`() = runTest {
      val intent = Any()
      repo.sort(listOf(Action.Native("Archive", intent, 2u)))
      repo.setEnabled("app:Archive", false)

      repo.sort(
         listOf(
            Action.Dismiss("Dismiss", 1u),
            Action.Native("Archive", intent, 2u),
         )
      ) shouldBe listOf(Action.Dismiss("Dismiss", 1u))
   }
}
