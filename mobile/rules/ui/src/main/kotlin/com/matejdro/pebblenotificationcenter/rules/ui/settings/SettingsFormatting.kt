package com.matejdro.pebblenotificationcenter.rules.ui.settings

internal fun summarizeList(values: List<String>): String {
   return when {
      values.isEmpty() -> "None"
      values.size <= 2 -> values.joinToString()
      else -> "${values.size} set"
   }
}

internal fun formatTimeout(seconds: Int): String {
   if (seconds <= 0) {
      return "Off"
   }

   if (seconds % SECONDS_PER_MINUTE == 0) {
      val minutes = seconds / SECONDS_PER_MINUTE
      return "$minutes minute${if (minutes == 1) "" else "s"}"
   }

   return "$seconds seconds"
}

private const val SECONDS_PER_MINUTE = 60
