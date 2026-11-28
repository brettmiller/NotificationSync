package com.matejdro.pebblenotificationcenter.notification

import com.matejdro.pebblenotificationcenter.notification.model.ParsedNotification
import com.matejdro.pebblenotificationcenter.rules.FakeRulesRepository
import com.matejdro.pebblenotificationcenter.rules.MasterSwitch
import com.matejdro.pebblenotificationcenter.rules.RULE_ID_DEFAULT_SETTINGS
import com.matejdro.pebblenotificationcenter.rules.RuleOption
import com.matejdro.pebblenotificationcenter.rules.keys.get
import com.matejdro.pebblenotificationcenter.rules.keys.setTo
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.Instant

class RuleResolverTest {
   private val rulesRepository = FakeRulesRepository()

   private val resolver = RuleResolver(rulesRepository)

   @Test
   fun `When no other rules are available, use default settings`() = runTest {
      rulesRepository.insert("Default Rule")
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
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldBeEmpty()
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.MUTE
   }

   @Test
   fun `Apply override when a rule's app and channel preference is empty`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo null,
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldContainExactly("Rule B")
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
   }

   @Test
   fun `Apply override when a rule's app matches and channel preference is empty`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo "com.app",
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
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldContainExactly("Rule B")
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.MUTE
   }

   @Test
   fun `Do not apply override when a rule's app does not match`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo "com.app2",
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
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldBeEmpty()
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
   }

   @Test
   fun `Apply override when a rule's app and channel matches`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo "com.app",
         RuleOption.conditionNotificationChannels setTo setOf("channel_2", "test_channel"),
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
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldContainExactly("Rule B")
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.MUTE
   }

   @Test
   fun `Apply override when a rule's app matches but channel does not`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo "com.app",
         RuleOption.conditionNotificationChannels setTo setOf("channel_2", "channel_3"),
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
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldBeEmpty()
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
   }

   @Test
   fun `When multiple rules match, select last rule based on the user's order`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")
      rulesRepository.insert("Rule C")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )
      rulesRepository.updateRulePreferences(
         3,
         RuleOption.masterSwitch setTo MasterSwitch.MUTE
      )

      rulesRepository.reorder(3, 1)

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldContainExactly("Rule C", "Rule B")
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
   }

   @Test
   fun `Apply override when whitelist regex matches rule's title`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionWhitelistRegexes setTo setOf("T.tle"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldContainExactly("Rule B")
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
   }

   @Test
   fun `Apply override when whitelist regex matches rule's subtitle`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionWhitelistRegexes setTo setOf("Subheading"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldContainExactly("Rule B")
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
   }

   @Test
   fun `Apply override when whitelist regex matches rule's body`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionWhitelistRegexes setTo setOf("Bod"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldContainExactly("Rule B")
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
   }

   @Test
   fun `Do not apply override when whitelist regex does not match the rule`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionWhitelistRegexes setTo setOf("Abcd"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldBeEmpty()
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.SHOW
   }

   @Test
   fun `Do not apply override when only some of the whitelist regexes match the rule`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionWhitelistRegexes setTo setOf("Bod", "abc"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldBeEmpty()
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.SHOW
   }

   @Test
   fun `Only apply override when all whitelist regex match the rule`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionWhitelistRegexes setTo setOf("Bod", "ody"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldContainExactly("Rule B")
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
   }

   @Test
   fun `Apply override when different whitelist regexes match different parts of the notification`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionWhitelistRegexes setTo setOf("itle", "heading", "ody"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldContainExactly("Rule B")
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
   }

   @Test
   fun `Do not apply the override when a blacklist regex matches the title`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionBlacklistRegexes setTo setOf("T.tle"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldBeEmpty()
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.SHOW
   }

   @Test
   fun `Do not apply override when blacklist regex matches rule's subtitle`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionBlacklistRegexes setTo setOf("Subheading"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldBeEmpty()
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.SHOW
   }

   @Test
   fun `Do not apply override when blacklist regex matches rule's body`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionBlacklistRegexes setTo setOf("Bod"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldBeEmpty()
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.SHOW
   }

   @Test
   fun `Apply override when blacklist regex does not match the rule`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionBlacklistRegexes setTo setOf("Abcd"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldContainExactly("Rule B")
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
   }

   @Test
   fun `Do not apply override when only some of the several of the blacklist regexes match the rule`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionBlacklistRegexes setTo setOf("Bod", "abc"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldBeEmpty()
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.SHOW
   }

   @Test
   fun `Do not apply the override when only whitelist regex matches`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionWhitelistRegexes setTo setOf("Title"),
         RuleOption.conditionBlacklistRegexes setTo setOf("Bod"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldBeEmpty()
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.SHOW
   }

   @Test
   fun `Do not apply the override when only blacklist regex matches`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionWhitelistRegexes setTo setOf("abcd"),
         RuleOption.conditionBlacklistRegexes setTo setOf("efgh"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldBeEmpty()
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.SHOW
   }

   @Test
   fun `Apply the override when both whitelist and blacklist regexes match`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionWhitelistRegexes setTo setOf("Body"),
         RuleOption.conditionBlacklistRegexes setTo setOf("efgh"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldContainExactly("Rule B")
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.HIDE
   }

   @Test
   fun `Handle no rules available`() = runTest {
      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "sTitle",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldBeEmpty()
   }

   @Test
   fun `A rule with an invalid whitelist regex does not match`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionWhitelistRegexes setTo setOf("Order (shipped", "Bod"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldBeEmpty()
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.SHOW
   }

   @Test
   fun `A rule with only an invalid whitelist regex does not match`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionWhitelistRegexes setTo setOf("Order (shipped"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldBeEmpty()
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.SHOW
   }

   @Test
   fun `A rule with an invalid blacklist regex does not match`() = runTest {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("Rule B")

      rulesRepository.updateRulePreferences(
         RULE_ID_DEFAULT_SETTINGS,
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionBlacklistRegexes setTo setOf("Order (shipped"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      val notification = ParsedNotification(
         "key",
         "com.app",
         "Title",
         "Subheading",
         "Body",
         // 19:18:25 GMT | Sunday, January 4, 2026
         Instant.ofEpochSecond(1_767_554_305),
         channel = "test_channel"
      )

      val resolvedRules = resolver.resolveRules(notification)
      resolvedRules.involvedRules.shouldBeEmpty()
      resolvedRules.preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.SHOW
   }

   @Test
   fun `Group rule applies to a notification in that group`() = runTest {
      insertAppAndGroupRules()

      resolver.resolveRules(groupedNotification(group = "high")).preferences[RuleOption.masterSwitch] shouldBe
         MasterSwitch.MUTE
   }

   @Test
   fun `Group rule does not apply to a notification outside that group`() = runTest {
      insertAppAndGroupRules()

      resolver.resolveRules(groupedNotification(group = "low")).preferences[RuleOption.masterSwitch] shouldBe
         MasterSwitch.SHOW
      resolver.resolveRules(groupedNotification(group = null)).preferences[RuleOption.masterSwitch] shouldBe
         MasterSwitch.SHOW
   }

   @Test
   fun `Channel rule placed after a group rule overrides it`() = runTest {
      insertAppAndGroupRules()
      rulesRepository.insert("Channel")
      rulesRepository.updateRulePreferences(
         4,
         RuleOption.conditionAppPackage setTo "com.app",
         RuleOption.conditionNotificationChannels setTo setOf("immediately"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )

      resolver.resolveRules(groupedNotification(group = "high")).preferences[RuleOption.masterSwitch] shouldBe
         MasterSwitch.HIDE
   }

   @Test
   fun `Rule with both groups and channels requires both to match`() = runTest {
      insertAppAndGroupRules()
      rulesRepository.updateRulePreferences(
         3,
         RuleOption.conditionNotificationChannels setTo setOf("immediately"),
      )

      resolver.resolveRules(groupedNotification(group = "high")).preferences[RuleOption.masterSwitch] shouldBe
         MasterSwitch.MUTE
      resolver.resolveRules(groupedNotification(group = "high", channel = "later"))
         .preferences[RuleOption.masterSwitch] shouldBe MasterSwitch.SHOW
      resolver.resolveRules(groupedNotification(group = "low")).preferences[RuleOption.masterSwitch] shouldBe
         MasterSwitch.SHOW
   }

   @Test
   fun `The deciding master switch rule is the last matching rule that sets one`() = runTest {
      insertAppAndGroupRules()

      resolver.resolveRules(groupedNotification(group = "high")).masterSwitchRule shouldBe MasterSwitchRule.ChannelGroup
      resolver.resolveRules(groupedNotification(group = "low")).masterSwitchRule shouldBe MasterSwitchRule.App
      resolver.resolveRules(groupedNotification(group = "low").copy(pkg = "com.other")).masterSwitchRule shouldBe
         MasterSwitchRule.Default

      rulesRepository.insert("Channel")
      rulesRepository.updateRulePreferences(
         4,
         RuleOption.conditionAppPackage setTo "com.app",
         RuleOption.conditionNotificationChannels setTo setOf("immediately"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )
      resolver.resolveRules(groupedNotification(group = "high")).masterSwitchRule shouldBe MasterSwitchRule.Channel
   }

   @Test
   fun `A later rule that doesn't set the master switch doesn't decide it`() = runTest {
      insertAppAndGroupRules()
      rulesRepository.insert("Vibration only")
      rulesRepository.updateRulePreferences(
         4,
         RuleOption.conditionAppPackage setTo "com.app",
         RuleOption.conditionNotificationChannels setTo setOf("immediately"),
         RuleOption.vibrationPattern setTo "100",
      )

      resolver.resolveRules(groupedNotification(group = "high")).masterSwitchRule shouldBe MasterSwitchRule.ChannelGroup
   }

   @Test
   fun `Rules with other conditions decide the master switch by name`() = runTest {
      insertAppAndGroupRules()
      rulesRepository.insert("Two channels")
      rulesRepository.insert("Spam filter")
      rulesRepository.updateRulePreferences(
         4,
         RuleOption.conditionAppPackage setTo "com.app",
         RuleOption.conditionNotificationChannels setTo setOf("immediately", "later"),
         RuleOption.masterSwitch setTo MasterSwitch.MUTE
      )

      resolver.resolveRules(groupedNotification(group = null)).masterSwitchRule shouldBe
         MasterSwitchRule.Named("Two channels")

      rulesRepository.updateRulePreferences(
         5,
         RuleOption.conditionAppPackage setTo "com.app",
         RuleOption.conditionWhitelistRegexes setTo setOf("Title"),
         RuleOption.masterSwitch setTo MasterSwitch.HIDE
      )
      resolver.resolveRules(groupedNotification(group = null)).masterSwitchRule shouldBe
         MasterSwitchRule.Named("Spam filter")
   }

   private suspend fun insertAppAndGroupRules() {
      rulesRepository.insert("Default Rule")
      rulesRepository.insert("App")
      rulesRepository.insert("Group")
      rulesRepository.updateRulePreferences(RULE_ID_DEFAULT_SETTINGS, RuleOption.masterSwitch setTo MasterSwitch.HIDE)
      rulesRepository.updateRulePreferences(
         2,
         RuleOption.conditionAppPackage setTo "com.app",
         RuleOption.masterSwitch setTo MasterSwitch.SHOW
      )
      rulesRepository.updateRulePreferences(
         3,
         RuleOption.conditionAppPackage setTo "com.app",
         RuleOption.conditionNotificationChannelGroups setTo setOf("high"),
         RuleOption.masterSwitch setTo MasterSwitch.MUTE
      )
   }

   private fun groupedNotification(group: String?, channel: String = "immediately") = ParsedNotification(
      "key",
      "com.app",
      "Title",
      "sTitle",
      "Body",
      Instant.ofEpochSecond(1_767_554_305),
      channel = channel,
      channelGroup = group,
   )
}
