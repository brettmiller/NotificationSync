package com.matejdro.pebblenotificationcenter.rules

import io.kotest.matchers.collections.shouldHaveSize
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Test
import si.inova.kotlinova.core.outcome.Outcome

class AppRulesTest {
   private val fake = FakeRulesRepository()

   // The real repository suspends on its database; the fake does not, so yield to let the two writes interleave.
   private val repo = object : RulesRepository by fake {
      override suspend fun insert(name: String): Int {
         yield()
         return fake.insert(name)
      }
   }

   @Test
   fun `two quick app switch taps make one app-wide rule`() = runTest {
      fake.insert("Default")

      launch { repo.setAppRule("com.app", "App", MasterSwitch.MUTE) }
      launch { repo.setAppRule("com.app", "App", MasterSwitch.SHOW) }
      testScheduler.advanceUntilIdle()

      val rules = (fake.getAll().first() as Outcome.Success).data
      rules.filter { fake.getRulePreferences(it.id).first().isAppWideRule() } shouldHaveSize 1
   }
}
