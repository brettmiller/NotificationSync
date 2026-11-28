package com.matejdro.pebblenotificationcenter.notification

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ReplaceRegexesTest {
   @Test
   fun `Do not do anything when the regex does not match`() {
      replaceRegexes("abc", listOf("def" to "ghi")) shouldBe "abc"
   }

   @Test
   fun `Replace simple text`() {
      replaceRegexes("abc", listOf("a" to "e")) shouldBe "ebc"
   }

   @Test
   fun `Replace regex with literal`() {
      replaceRegexes("abc", listOf("a.." to "e")) shouldBe "e"
   }

   @Test
   fun `Replace regex with capturing group`() {
      replaceRegexes("abc", listOf("a.(.)" to "e$1")) shouldBe "ec"
   }

   @Test
   fun `Leave text unchanged on invalid capturing groups`() {
      replaceRegexes("abc", listOf("a.(.)" to "e$9")) shouldBe "abc"
   }

   @Test
   fun `Leave text unchanged on an invalid pattern and still apply the valid ones`() {
      replaceRegexes("abc", listOf("a(" to "x", "b" to "e")) shouldBe "aec"
   }

   @Test
   fun `Leave text unchanged on an invalid replacement`() {
      replaceRegexes("Price 5", listOf("5" to "\$5")) shouldBe "Price 5"
   }

   @Test
   fun `Allow special whitespace in the literals`() {
      replaceRegexes("abc", listOf("a.." to "\\\\t\\\\r\\\\n")) shouldBe "\t\r\n"
   }
}
