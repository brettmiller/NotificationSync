package com.matejdro.pebblenotificationcenter.history

import java.time.Instant

data class SeenApp(
   val packageName: String,
   val name: String,
   val firstSeen: Instant,
   val lastSeen: Instant,
)
