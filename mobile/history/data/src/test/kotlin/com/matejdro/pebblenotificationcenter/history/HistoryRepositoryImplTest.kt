package com.matejdro.pebblenotificationcenter.history

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.cash.turbine.test
import com.matejdro.pebblenotificationcenter.history.sqldelight.generated.Database
import com.matejdro.pebblenotificationcenter.history.sqldelight.generated.DbHistoryQueries
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import si.inova.kotlinova.core.outcome.mapData
import si.inova.kotlinova.core.test.TestScopeWithDispatcherProvider
import si.inova.kotlinova.core.test.outcomes.shouldBeSuccessWithData
import java.time.Instant

class HistoryRepositoryImplTest {
   private val scope = TestScopeWithDispatcherProvider()

   private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).apply { Database.Schema.create(this) }
   private val repo = HistoryRepositoryImpl(createTestRuleQueries(driver))

   @Test
   fun `Insert entries into the repository`() = scope.runTest {
      repo.addHistoryEntry(
         HistoryEntry(
            "Title A",
            "Subtitle A",
            Instant.ofEpochMilli(1000),
            listOf("R1", "R2"),
            "mute A",
            "hide A"
         ),
      )

      repo.addHistoryEntry(
         HistoryEntry(
            "Title B",
            "Subtitle B",
            Instant.ofEpochMilli(2000),
            emptyList(),
         ),
      )

      repo.getHistory().test {
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(
            HistoryEntry(
               "Title B",
               "Subtitle B",
               Instant.ofEpochMilli(2000),
               emptyList(),
            ),
            HistoryEntry(
               "Title A",
               "Subtitle A",
               Instant.ofEpochMilli(1000),
               listOf("R1", "R2"),
               "mute A",
               "hide A"
            )
         )
      }
   }

   @Test
   fun `Only keep last 100 entries`() = scope.runTest {
      repeat(200) { index ->
         repo.addHistoryEntry(
            HistoryEntry(
               "Title",
               "Subtitle",
               Instant.ofEpochMilli(index.toLong()),
               emptyList(),
            ),
         )
      }

      val expectedTimes = List(100) {
         (199 - it).toLong()
      }

      repo.getHistory().test {
         runCurrent()

         expectMostRecentItem().mapData { list -> list.map { it.time.toEpochMilli() } } shouldBeSuccessWithData expectedTimes
      }
   }

   @Test
   fun `Entries keep package, channel and channel group`() = scope.runTest {
      val entry = HistoryEntry(
         "App",
         "Alert",
         Instant.ofEpochMilli(1000),
         packageName = "com.app",
         channelId = "immediately",
         channelGroupId = "high",
      )
      repo.addHistoryEntry(entry)

      repo.getHistory().test {
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(entry)
      }
   }

   @Test
   fun `Rows written before package was stored still load`() = scope.runTest {
      driver.execute(
         null,
         "INSERT INTO dbHistory (title, subtitle, time) VALUES ('Old app', 'Old title', 500)",
         0,
      )

      repo.getHistory().test {
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(
            HistoryEntry("Old app", "Old title", Instant.ofEpochMilli(500))
         )
      }
   }

   @Test
   fun `A seen app stays after it drops out of the last 100 entries`() = scope.runTest {
      repo.addHistoryEntry(HistoryEntry("App A", "First", Instant.ofEpochMilli(1), packageName = "com.a"))
      repeat(150) { index ->
         repo.addHistoryEntry(
            HistoryEntry("App B", "Later", Instant.ofEpochMilli(index + 2L), packageName = "com.b")
         )
      }

      repo.getSeenApps().test {
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(
            SeenApp("com.a", "App A", Instant.ofEpochMilli(1), Instant.ofEpochMilli(1)),
            SeenApp("com.b", "App B", Instant.ofEpochMilli(2), Instant.ofEpochMilli(151)),
         )
      }
   }

   @Test
   fun `Entries without a package, such as test notifications, are not recorded as seen apps`() = scope.runTest {
      repo.addHistoryEntry(HistoryEntry("Fake test app", "Test", Instant.ofEpochMilli(1)))

      repo.getSeenApps().test {
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData emptyList()
      }
   }

   @Test
   fun `Seen app keeps first seen and updates last seen and name`() = scope.runTest {
      repo.addHistoryEntry(HistoryEntry("Old name", "A", Instant.ofEpochMilli(10), packageName = "com.a"))
      repo.addHistoryEntry(HistoryEntry("New name", "B", Instant.ofEpochMilli(20), packageName = "com.a"))

      repo.getSeenApps().test {
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(
            SeenApp("com.a", "New name", Instant.ofEpochMilli(10), Instant.ofEpochMilli(20)),
         )
      }
   }
}

internal fun createTestRuleQueries(
   driver: SqlDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).apply {
      Database.Schema.create(
         this
      )
   },
): DbHistoryQueries {
   return Database(driver).dbHistoryQueries
}
