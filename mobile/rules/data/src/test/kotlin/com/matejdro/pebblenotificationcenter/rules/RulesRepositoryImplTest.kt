package com.matejdro.pebblenotificationcenter.rules

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.cash.turbine.test
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.setTo
import com.matejdro.pebblenotificationcenter.rules.sqldelight.generated.Database
import com.matejdro.pebblenotificationcenter.rules.sqldelight.generated.DbRuleQueries
import com.matejdro.pebblenotificationcenter.rules.util.FakeDatastoreFactory
import dispatch.core.IOCoroutineScope
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import si.inova.kotlinova.core.test.TestScopeWithDispatcherProvider
import si.inova.kotlinova.core.test.outcomes.shouldBeSuccessWithData

class RulesRepositoryImplTest {
   private val scope = TestScopeWithDispatcherProvider()
   private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).apply { Database.Schema.create(this) }
   private val queries = createTestRuleQueries(driver)
   private val repo = RulesRepositoryImpl(
      IOCoroutineScope(scope.backgroundScope.coroutineContext),
      queries,
      FakeDatastoreFactory()
   )

   @Test
   fun `Return starting rule by default`() = scope.runTest {
      repo.getAll().test {
         runCurrent()
         expectMostRecentItem() shouldBeSuccessWithData listOf(RuleMetadata(1, "Default rule"))
      }
   }

   @Test
   fun `Return added rules`() = scope.runTest {
      repo.getAll().test {
         runCurrent()

         repo.insert("Rule A")
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(
            RuleMetadata(1, "Default rule"),
            RuleMetadata(2, "Rule A")
         )
      }
   }

   @Test
   fun `Insert should return the ID of the just added rule`() = scope.runTest {
      repo.getAll().test {
         runCurrent()

         repo.insert("Rule A") shouldBe 2
         cancelAndIgnoreRemainingEvents()
      }
   }

   @Test
   fun `Allow editing rules`() = scope.runTest {
      repo.getAll().test {
         runCurrent()

         repo.insert("Rule A")
         runCurrent()

         repo.edit(RuleMetadata(2, "Rule B"))
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(
            RuleMetadata(1, "Default rule"),
            RuleMetadata(2, "Rule B")
         )
      }
   }

   @Test
   fun `Allow deleting rules`() = scope.runTest {
      repo.getAll().test {
         runCurrent()

         repo.insert("Rule A")
         runCurrent()

         repo.delete(2)
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(
            RuleMetadata(1, "Default rule"),
         )
      }
   }

   @Test
   fun `Rename a default rule still stored as Default Settings`() = scope.runTest {
      repo.insert("Default Settings")

      repo.getAll().test {
         runCurrent()
         expectMostRecentItem() shouldBeSuccessWithData listOf(RuleMetadata(1, "Default rule"))
      }
   }

   @Test
   fun `Keep a name the user gave the default rule`() = scope.runTest {
      repo.insert("My defaults")

      repo.getAll().test {
         runCurrent()
         expectMostRecentItem() shouldBeSuccessWithData listOf(RuleMetadata(1, "My defaults"))
      }
   }

   @Test
   fun `Disallow deleting default rule`() = scope.runTest {
      repo.getAll().test {
         runCurrent()
         cancelAndIgnoreRemainingEvents()
      }

      assertThrows<IllegalArgumentException>() {
         repo.delete(1)
         runCurrent()
      }
   }

   @Test
   fun `Move rule downwards`() = scope.runTest {
      repo.getAll().test {
         runCurrent()

         repo.insert("Rule A")
         repo.insert("Rule B")
         repo.insert("Rule C")
         repo.insert("Rule D")
         runCurrent()

         repo.reorder(3, 4)
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(
            RuleMetadata(1, "Default rule"),
            RuleMetadata(2, "Rule A"),
            RuleMetadata(4, "Rule C"),
            RuleMetadata(5, "Rule D"),
            RuleMetadata(3, "Rule B"),
         )
         sortOrders() shouldBe listOf(0L, 1L, 2L, 3L, 4L)
      }
   }

   @Test
   fun `Move rule into the middle keeps every position unique`() = scope.runTest {
      repo.getAll().test {
         runCurrent()

         repo.insert("Rule A")
         repo.insert("Rule B")
         repo.insert("Rule C")
         runCurrent()

         repo.reorder(4, 2)
         runCurrent()
         repo.reorder(2, 3)
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(
            RuleMetadata(1, "Default rule"),
            RuleMetadata(4, "Rule C"),
            RuleMetadata(3, "Rule B"),
            RuleMetadata(2, "Rule A"),
         )
         sortOrders() shouldBe listOf(0L, 1L, 2L, 3L)
      }
   }

   @Test
   fun `Reordering repairs positions that were already duplicated`() = scope.runTest {
      // The rows a real device ended up with after the old reorder queries.
      driver.execute(
         null,
         "INSERT INTO dbRule (id, name, sortOrder) VALUES " +
            "(1, 'Default rule', 0), (2, 'Calendar', 1), (3, 'YNAB', 1), (4, 'YNAB: filter', 2), (5, 'YNAB: filter', 3)",
         0
      )

      repo.getAll().test {
         runCurrent()
         expectMostRecentItem() shouldBeSuccessWithData listOf(
            RuleMetadata(1, "Default rule"),
            RuleMetadata(2, "Calendar"),
            RuleMetadata(3, "YNAB"),
            RuleMetadata(4, "YNAB: filter"),
            RuleMetadata(5, "YNAB: filter"),
         )

         repo.reorder(3, 1)
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(
            RuleMetadata(1, "Default rule"),
            RuleMetadata(3, "YNAB"),
            RuleMetadata(2, "Calendar"),
            RuleMetadata(4, "YNAB: filter"),
            RuleMetadata(5, "YNAB: filter"),
         )
         sortOrders() shouldBe listOf(0L, 1L, 2L, 3L, 4L)
      }
   }

   @Test
   fun `Inserting repairs positions that were already duplicated`() = scope.runTest {
      driver.execute(
         null,
         "INSERT INTO dbRule (id, name, sortOrder) VALUES (1, 'Default Settings', 0), (2, 'A', 1), (3, 'B', 1)",
         0
      )

      repo.insert("C") shouldBe 4

      sortOrders() shouldBe listOf(0L, 1L, 2L, 3L)
      queries.selectAll().executeAsList().map { it.id } shouldBe listOf(1L, 2L, 3L, 4L)
   }

   @Test
   fun `Deleting repairs positions that were already duplicated`() = scope.runTest {
      driver.execute(
         null,
         "INSERT INTO dbRule (id, name, sortOrder) VALUES (1, 'Default rule', 0), (2, 'A', 1), (3, 'B', 1), (4, 'C', 2)",
         0
      )

      repo.delete(4)

      sortOrders() shouldBe listOf(0L, 1L, 2L)
      queries.selectAll().executeAsList().map { it.id } shouldBe listOf(1L, 2L, 3L)
   }

   @Test
   fun `Move rule upwards`() = scope.runTest {
      repo.getAll().test {
         runCurrent()

         repo.insert("Rule A")
         repo.insert("Rule B")
         repo.insert("Rule C")
         repo.insert("Rule D")
         runCurrent()

         repo.reorder(5, 1)
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(
            RuleMetadata(1, "Default rule"),
            RuleMetadata(5, "Rule D"),
            RuleMetadata(2, "Rule A"),
            RuleMetadata(3, "Rule B"),
            RuleMetadata(4, "Rule C"),
         )
         sortOrders() shouldBe listOf(0L, 1L, 2L, 3L, 4L)
      }
   }

   @Test
   fun `Disallow moving to the first place`() = scope.runTest {
      repo.getAll().test {
         runCurrent()

         repo.insert("Rule A")
         repo.insert("Rule B")
         repo.insert("Rule C")
         repo.insert("Rule D")
         runCurrent()

         shouldThrow<IllegalArgumentException> {
            repo.reorder(5, 0)
            runCurrent()
         }

         cancelAndIgnoreRemainingEvents()
      }
   }

   @Test
   fun `Handle reordering after delete`() = scope.runTest {
      repo.getAll().test {
         runCurrent()

         repo.insert("Rule A")
         repo.insert("Rule B")
         repo.insert("Rule C")
         repo.insert("Rule D")
         runCurrent()

         repo.delete(3)
         runCurrent()

         repo.reorder(2, 3)
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(
            RuleMetadata(1, "Default rule"),
            RuleMetadata(4, "Rule C"),
            RuleMetadata(5, "Rule D"),
            RuleMetadata(2, "Rule A"),
         )
         sortOrders() shouldBe listOf(0L, 1L, 2L, 3L)
      }
   }

   @Test
   fun `Get a single rule`() = scope.runTest {
      repo.getAll().test {
         runCurrent()
         cancelAndIgnoreRemainingEvents()
      }

      repo.insert("Rule A")
      repo.insert("Rule B")
      runCurrent()

      repo.getSingle(2).test {
         runCurrent()
         expectMostRecentItem() shouldBeSuccessWithData RuleMetadata(2, "Rule A")
      }
   }

   @Test
   fun `Return empty preferences for added rules`() = scope.runTest {
      repo.getAll().test {
         runCurrent()

         repo.insert("Rule A")
         runCurrent()

         repo.getRulePreferences(2).first().asMap().shouldBeEmpty()
         cancelAndIgnoreRemainingEvents()
      }
   }

   @Test
   fun `Store preferences`() = scope.runTest {
      repo.getAll().test {
         runCurrent()

         repo.insert("Rule A")
         runCurrent()

         repo.updateRulePreferences(
            1,
            RuleOption.conditionAppPackage setTo "package.default",
         )
         repo.updateRulePreferences(
            2,
            RuleOption.conditionAppPackage setTo "package.A",
         )
         runCurrent()

         repo.getRulePreferences(1).first()[RuleOption.conditionAppPackage] shouldBe "package.default"
         repo.getRulePreferences(2).first()[RuleOption.conditionAppPackage] shouldBe "package.A"
         cancelAndIgnoreRemainingEvents()
      }
   }

   @Test
   fun `Clear preferences after deleting`() = scope.runTest {
      repo.getAll().test {
         runCurrent()

         repo.insert("Rule A")
         runCurrent()

         repo.updateRulePreferences(
            2,
            RuleOption.conditionAppPackage setTo "package.default",
         )

         repo.delete(2)
         runCurrent()
         repo.insert("Rule A")
         runCurrent()

         repo.getRulePreferences(2).first().asMap().shouldBeEmpty()
         cancelAndIgnoreRemainingEvents()
      }
   }

   @Test
   fun `Do not clear preference if it is identical to the default settings`() = scope.runTest {
      repo.getAll().test {
         runCurrent()

         repo.insert("Rule A")
         runCurrent()
         repo.updateRulePreferences(
            1,
            RuleOption.conditionAppPackage setTo "package.default",
         )
         repo.updateRulePreferences(
            2,
            RuleOption.conditionAppPackage setTo "package.A",
         )
         runCurrent()

         repo.getRulePreferences(2).first().contains(RuleOption.conditionAppPackage.key) shouldBe true

         repo.updateRulePreferences(
            2,
            RuleOption.conditionAppPackage setTo "package.default",
         )
         runCurrent()

         repo.getRulePreferences(2).first().contains(RuleOption.conditionAppPackage.key) shouldBe true
         cancelAndIgnoreRemainingEvents()
      }
   }

   @Test
   fun `Do not check for default settings identity when setting default settings`() = scope.runTest {
      repo.getAll().test {
         runCurrent()

         runCurrent()
         repo.updateRulePreferences(
            1,
            RuleOption.conditionAppPackage setTo "package.default",
         )
         runCurrent()

         repo.updateRulePreferences(
            1,
            RuleOption.conditionAppPackage setTo "package.default",
         )
         runCurrent()

         repo.getRulePreferences(1).first().contains(RuleOption.conditionAppPackage.key) shouldBe true
         cancelAndIgnoreRemainingEvents()
      }
   }

   @Test
   fun `Copy rule and its preferences`() = scope.runTest {
      repo.getAll().test {
         runCurrent()

         repo.insert("Rule A")
         runCurrent()

         repo.updateRulePreferences(
            1,
            RuleOption.conditionAppPackage setTo "package.default",
         )
         repo.updateRulePreferences(
            2,
            RuleOption.conditionAppPackage setTo "package.A",
         )
         runCurrent()

         repo.copyRule(2, "Copy of A") shouldBe 3
         runCurrent()

         expectMostRecentItem() shouldBeSuccessWithData listOf(
            RuleMetadata(1, "Default rule"),
            RuleMetadata(2, "Rule A"),
            RuleMetadata(3, "Copy of A"),
         )

         repo.getRulePreferences(3).first()[RuleOption.conditionAppPackage] shouldBe "package.A"
         cancelAndIgnoreRemainingEvents()
      }
   }

   private fun sortOrders() = queries.selectAll().executeAsList().map { it.sortOrder }
}

internal fun createTestRuleQueries(
   driver: SqlDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).apply {
      Database.Schema.create(
         this
      )
   },
): DbRuleQueries {
   return Database(driver).dbRuleQueries
}
