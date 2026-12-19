package com.matejdro.pebblenotificationcenter.notification

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import app.cash.turbine.test
import com.matejdro.pebblenotificationcenter.common.test.InMemoryDataStore
import com.matejdro.pebblenotificationcenter.notification.model.Action
import com.matejdro.pebblenotificationcenter.rules.FakeRulesRepository
import com.matejdro.pebblenotificationcenter.rules.GlobalPreferenceKeys
import com.matejdro.pebblenotificationcenter.rules.RULE_ID_DEFAULT_SETTINGS
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.set
import com.matejdro.pebblenotificationcenter.rules.keys.setTo
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import com.matejdro.pebblenotificationcenter.rules.RuleMetadata
import com.matejdro.pebblenotificationcenter.rules.RulesRepository
import dispatch.core.DefaultCoroutineScope
import dispatch.core.DispatcherProvider
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import si.inova.kotlinova.core.outcome.Outcome
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import si.inova.kotlinova.core.test.fakes.FakeActivity

class ActionOrderRepositoryImplTest {
   private val context = FakeActivity()
   private val preferenceStore = InMemoryDataStore(emptyPreferences())
   private val rulesRepository = FakeRulesRepository()
   private val defaultScope = DefaultCoroutineScope(object : DispatcherProvider {})
   private lateinit var repo: ActionOrderRepositoryImpl

   @BeforeEach
   fun setUp() {
      context.resources.putString(R.string.dismiss, "Dismiss")
      context.resources.putString(R.string.dismiss_from_watch, "Dismiss from watch")
      context.resources.putString(R.string.pause_app, "Mute app for now")
      context.resources.putString(R.string.unpause_app, "Unmute app")
      context.resources.putString(R.string.pause_conversation, "Mute updates/thread")
      context.resources.putString(R.string.unpause_conversation, "Unmute updates/thread")
      context.resources.putString(R.string.other_actions, "Apps' own actions (Reply, Archive…) go here")
      context.resources.putString(R.string.snooze, "Snooze")
      context.resources.putString(R.string.show_image, "Show image")
      context.resources.putString(R.string.silence_app, "Always mute app")
      context.resources.putString(R.string.mute_channel, "Mute channel")
      context.resources.putString(R.string.hide_channel, "Hide channel")
      context.resources.putString(R.string.hide_app, "Hide app")
      context.resources.putString(R.string.mute_menu, "Mute & hide")

      repo = ActionOrderRepositoryImpl(context, preferenceStore, rulesRepository, defaultScope)
   }

   @Test
   fun `Start with default actions, all enabled`() = runTest {
      repo.getList().test {
         runCurrent()

         expectMostRecentItem() shouldBe listOf(
            ActionOrderEntry("dismiss", "Dismiss", enabled = true, canDisable = false),
            ActionOrderEntry("dismiss_from_watch", "Dismiss from watch", enabled = true, canDisable = true),
            ActionOrderEntry("show_image", "Show image", enabled = true, canDisable = true),
            ActionOrderEntry("other", "Apps' own actions (Reply, Archive…) go here", enabled = true, canDisable = false),
            ActionOrderEntry("snooze", "Snooze", enabled = true, canDisable = true),
            ActionOrderEntry(
               "mute_menu",
               "Mute & hide",
               enabled = true,
               canDisable = false,
               members = listOf(
                  ActionOrderEntry("pause_app", "Mute app for now", enabled = true, canDisable = true),
                  ActionOrderEntry("pause_conversation", "Mute updates/thread", enabled = true, canDisable = true),
                  ActionOrderEntry("mute_channel", "Mute channel", enabled = true, canDisable = true),
                  ActionOrderEntry("hide_channel", "Hide channel", enabled = true, canDisable = true),
                  ActionOrderEntry("hide_app", "Hide app", enabled = true, canDisable = true),
                  ActionOrderEntry("silence_app", "Always mute app", enabled = true, canDisable = true),
               ),
            ),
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
         "mute_menu",
         "show_image",
         "dismiss",
         "dismiss_from_watch",
         "snooze",
      )

      repo.getList().first().map { it.id } shouldBe expected
      ActionOrderRepositoryImpl(context, preferenceStore, rulesRepository, defaultScope).getList().first().map { it.id } shouldBe expected
   }

   @Test
   fun `Every title an action ever had migrates to its id`() = runTest {
      // All of them are in the mute menu now; a title that didn't resolve would be dropped and the menu put last
      val oldTitles = listOf(
         "Pause app",
         "Unpause app",
         "Mute for now",
         "Mute app for now",
         "Unmute app",
         "Pause convo",
         "Unpause convo",
         "Mute chat for now",
         "Unmute chat",
         "Mute updates/thread",
         "Unmute thread",
         "Silence app",
         "Mute app",
      )

      // Translated current strings, so every English title can only resolve through the table of old titles
      context.resources.putString(R.string.pause_app, "App vorerst stumm")
      context.resources.putString(R.string.unpause_app, "App laut")
      context.resources.putString(R.string.pause_conversation, "Updates stumm")
      context.resources.putString(R.string.unpause_conversation, "Updates laut")
      context.resources.putString(R.string.silence_app, "App immer stumm")

      for (title in oldTitles) {
         val store = InMemoryDataStore(emptyPreferences())
         store.edit { it[GlobalPreferenceKeys.actionOrder] = listOf(title, "Dismiss") }

         val ids = ActionOrderRepositoryImpl(context, store, rulesRepository, defaultScope).getList().first().map { it.id }

         withClue(title) { ids.take(2) shouldBe listOf("mute_menu", "dismiss") }
      }
   }

   @Test
   fun `Do not migrate again when ids are already stored`() = runTest {
      repo.sort(listOf(Action.TaskerTask("Dismiss", 0u)))

      val stored = preferenceStore.data.first()[GlobalPreferenceKeys.actionOrder]
      ActionOrderRepositoryImpl(context, preferenceStore, rulesRepository, defaultScope).getList().first().map { it.id } shouldBe stored
      stored.contains("tasker:Dismiss") shouldBe true
   }

   @Test
   fun `Reorder list items by id`() = runTest {
      repo.getList().test {
         runCurrent()
         repo.moveOrder("mute_menu", 0)
         runCurrent()

         expectMostRecentItem().map { it.id } shouldBe listOf(
            "mute_menu",
            "dismiss",
            "dismiss_from_watch",
            "show_image",
            "other",
            "snooze",
         )
      }
   }

   @Test
   fun `Switch an action off and on again`() = runTest {
      repo.setEnabled("silence_app", false)
      repo.getList().first().silenceApp().enabled shouldBe false
      ActionOrderRepositoryImpl(context, preferenceStore, rulesRepository, defaultScope).getList()
         .first()
         .silenceApp()
         .enabled shouldBe false

      repo.setEnabled("silence_app", true)
      repo.getList().first().silenceApp().enabled shouldBe true
   }

   private fun List<ActionOrderEntry>.silenceApp() = first { it.id == "mute_menu" }.members.first { it.id == "silence_app" }

   @Test
   fun `Mute actions stored apart become one mute menu entry where the first of them was`() = runTest {
      preferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.actionOrderVersion] = 2
         prefs[GlobalPreferenceKeys.actionOrder] = listOf(
            "dismiss",
            "silence_app",
            "other",
            "pause_app",
            "snooze",
            "pause_conversation",
            "show_image",
            "dismiss_from_watch",
         )
         prefs[GlobalPreferenceKeys.disabledActions] = setOf("pause_app")
      }

      repo.getList().first().map { it.id } shouldBe
         listOf("dismiss", "mute_menu", "other", "snooze", "show_image", "dismiss_from_watch")
      repo.getList().first().first { it.id == "mute_menu" }.members.first { it.id == "pause_app" }.enabled shouldBe false
   }

   @Test
   fun `Mute menu replaces its enabled actions at the mute entry's place, in the menu's fixed order`() = runTest {
      repo.moveOrder("mute_menu", 0)
      repo.setEnabled("pause_conversation", false)

      repo.sort(
         listOf(
            Action.Dismiss("Dismiss", 0u),
            Action.SilenceApp("Always mute app", 1u),
            Action.PauseConversation("Mute updates/thread", 2u),
            Action.PauseApp("Mute app for now", 3u),
            Action.MuteMenu("Mute & hide", 4u),
         )
      ) shouldBe listOf(
         Action.MuteMenu("Mute & hide", 4u),
         Action.Dismiss("Dismiss", 0u),
      )

      repo.sort(
         listOf(
            Action.SilenceApp("Always mute app", 1u),
            Action.HideApp("Hide App", 4u),
            Action.HideChannel("Hide channel (Chat)", 2u, "chat", "Chat"),
            Action.PauseApp("Mute app for now", 3u),
         )
      ) shouldBe listOf(
         Action.PauseApp("Mute app for now", 3u),
         Action.HideChannel("Hide channel (Chat)", 2u, "chat", "Chat"),
         Action.HideApp("Hide App", 4u),
         Action.SilenceApp("Always mute app", 1u),
      )
   }

   @Test
   fun `With only one mute action enabled it is shown directly, without the menu`() = runTest {
      repo.setEnabled("pause_app", false)

      repo.sort(
         listOf(
            Action.Dismiss("Dismiss", 0u),
            Action.PauseApp("Mute app for now", 1u),
            Action.SilenceApp("Always mute app", 2u),
            Action.MuteMenu("Mute & hide", 3u),
         )
      ) shouldBe listOf(
         Action.Dismiss("Dismiss", 0u),
         Action.SilenceApp("Always mute app", 2u),
      )
   }

   @Test
   fun `Sort provided list according to the default order`() = runTest {
      val inputList = listOf(
         Action.PauseApp("Mute app for now", 0u),
         Action.Dismiss("Dismiss", 1u),
         Action.Snooze("Snooze", 2u),
      )

      repo.sort(inputList) shouldBe listOf(
         Action.Dismiss("Dismiss", 1u),
         Action.Snooze("Snooze", 2u),
         Action.PauseApp("Mute app for now", 0u),
      )
   }

   @Test
   fun `Sort provided list according to the stored action order`() = runTest {
      repo.getList().first()
      repo.moveOrder("dismiss", 5)

      val inputList = listOf(
         Action.PauseApp("Mute app for now", 0u),
         Action.Dismiss("Dismiss", 1u),
         Action.Snooze("Snooze", 2u),
      )

      repo.sort(inputList) shouldBe listOf(
         Action.Snooze("Snooze", 2u),
         Action.PauseApp("Mute app for now", 0u),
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
            Action.SilenceApp("Always mute app", 3u),
         )
      ) shouldBe listOf(
         Action.Dismiss("Dismiss", 0u),
         Action.SilenceApp("Always mute app", 3u),
      )

      repo.sort(listOf(Action.PauseApp("Mute app for now", 2u))) shouldBe emptyList()
   }

   @Test
   fun `Dismiss from watch joins a stored order right after Dismiss`() = runTest {
      preferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.actionOrderVersion] = 1
         prefs[GlobalPreferenceKeys.actionOrder] = listOf(
            "other",
            "snooze",
            "dismiss",
            "show_image",
            "pause_app",
            "silence_app",
            "pause_conversation",
         )
      }

      repo.getList().first().map { it.id } shouldBe listOf(
         "other",
         "snooze",
         "dismiss",
         "dismiss_from_watch",
         "show_image",
         "mute_menu",
      )
   }

   @Test
   fun `Sort drops Dismiss from watch when switched off`() = runTest {
      val actions = listOf(Action.Dismiss("Dismiss", 0u), Action.DismissFromWatch("Dismiss from watch", 1u))
      repo.sort(actions) shouldBe actions

      repo.setEnabled("dismiss_from_watch", false)

      repo.sort(actions) shouldBe listOf(Action.Dismiss("Dismiss", 0u))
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
         "dismiss_from_watch",
         "show_image",
         "other",
         "tasker:Lights",
         "snooze",
         "mute_menu",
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

      ActionOrderRepositoryImpl(context, preferenceStore, rulesRepository, defaultScope).getList().first()
         .none { it.id.startsWith("app:") } shouldBe true
      preferenceStore.data.first()[GlobalPreferenceKeys.disabledActions] shouldBe setOf("snooze")
   }

   @Test
   fun `Moving after the migration uses the listed positions`() = runTest {
      preferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.actionOrder] = listOf("Dismiss", "Archive", "Other actions", "Snooze")
      }

      repo.moveOrder("snooze", 1)

      repo.getList().first().map { it.id }.take(4) shouldBe listOf("dismiss", "snooze", "dismiss_from_watch", "other")
   }

   @Test
   fun `Moving past the end puts the action last`() = runTest {
      repo.moveOrder("dismiss", 99)

      repo.getList().first().last().id shouldBe "dismiss"
   }

   @Test
   fun `Without Tasker tasks, every stored app entry is deleted and built-ins keep their order`() = runTest {
      preferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.actionOrderVersion] = 1
         prefs[GlobalPreferenceKeys.actionOrder] = listOf("snooze", "app:Archive", "dismiss", "app:Lights", "other")
         prefs[GlobalPreferenceKeys.disabledActions] = setOf("app:Archive", "app:Lights", "snooze")
      }

      val expected = listOf(
         "snooze",
         "dismiss",
         "dismiss_from_watch",
         "other",
         "show_image",
         "mute_menu",
      )
      repo.getList().first().map { it.id } shouldBe expected
      preferenceStore.data.first()[GlobalPreferenceKeys.actionOrder] shouldBe expected
      preferenceStore.data.first()[GlobalPreferenceKeys.disabledActions] shouldBe setOf("snooze")

      ActionOrderRepositoryImpl(context, preferenceStore, rulesRepository, defaultScope).getList().first()
      preferenceStore.data.first()[GlobalPreferenceKeys.actionOrder] shouldBe expected
   }

   @Test
   fun `Tasker task migrated as an app entry becomes a tasker entry in place`() = runTest {
      val appRule = rulesRepository.insert("Some app")
      rulesRepository.updateRulePreferences(appRule, RuleOption.taskerTaskActions setTo setOf("Lights"))
      preferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.actionOrder] = listOf("Lights", "Dismiss", "Archive")
      }

      repo.getList().first().map { it.id }.take(2) shouldBe listOf("tasker:Lights", "dismiss")
      preferenceStore.data.first()[GlobalPreferenceKeys.actionOrder].none { it.startsWith("app:") } shouldBe true

      repo.sort(listOf(Action.Dismiss("Dismiss", 0u), Action.TaskerTask("Lights", 1u))) shouldBe listOf(
         Action.TaskerTask("Lights", 1u),
         Action.Dismiss("Dismiss", 0u),
      )
   }

   @Test
   fun `Migrated Tasker task from the default rule keeps being switched off and is not duplicated`() = runTest {
      rulesRepository.updateRulePreferences(RULE_ID_DEFAULT_SETTINGS, RuleOption.taskerTaskActions setTo setOf("Lights"))
      preferenceStore.edit { prefs ->
         prefs[GlobalPreferenceKeys.actionOrderVersion] = 1
         prefs[GlobalPreferenceKeys.actionOrder] = listOf("app:Lights", "dismiss", "tasker:Lights", "other")
         prefs[GlobalPreferenceKeys.disabledActions] = setOf("app:Lights")
      }

      repo.getList().first().map { it.id }.take(4) shouldBe listOf("tasker:Lights", "dismiss", "dismiss_from_watch", "other")
      preferenceStore.data.first()[GlobalPreferenceKeys.disabledActions] shouldBe setOf("tasker:Lights")
   }

   @Test
   fun `Reading the list from a caller without dispatchers does not crash`() = runTest {
      // The real rules store throws in debug builds when the caller's context has no dispatchers
      val strictRules = object : RulesRepository by rulesRepository {
         override fun getAll(): Flow<Outcome<List<RuleMetadata>>> = flow {
            checkNotNull(currentCoroutineContext()[DispatcherProvider]) { "Dispatchers not provided via coroutine scope." }
            emitAll(rulesRepository.getAll())
         }
      }

      ActionOrderRepositoryImpl(context, preferenceStore, strictRules, defaultScope).getList().first()
   }
}
