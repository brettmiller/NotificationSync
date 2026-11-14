package com.matejdro.pebblenotificationcenter.history

import java.time.Instant

data class HistoryEntry(
   val notificationTitle: String,
   val notificationSubtitle: String,
   val time: Instant,
   val affectedRules: List<String> = emptyList(),
   val muteReason: String? = null,
   val hideReason: String? = null,
   /** Null for test notifications and for entries stored before the package was recorded. */
   val packageName: String? = null,
   val channelId: String? = null,
   val channelGroupId: String? = null,
)
