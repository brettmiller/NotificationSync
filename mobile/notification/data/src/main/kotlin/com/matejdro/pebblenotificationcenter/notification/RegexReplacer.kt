package com.matejdro.pebblenotificationcenter.notification

internal fun replaceRegexes(input: String, replacements: Collection<Pair<String, String>>): String {
   if (replacements.isEmpty()) {
      return input
   }

   return replacements.fold(input) { text, (from, to) ->
      // A user-entered pattern or replacement can be invalid; skip it rather than stop mirroring
      runCatching { Regex(from).replace(text, to) }.getOrDefault(text)
   }
      .replace("\\n", "\n")
      .replace("\\t", "\t")
      .replace("\\r", "\r")
}
