package com.matejdro.pebblenotificationcenter.history

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import si.inova.kotlinova.core.outcome.Outcome

class FakeHistoryRepository : HistoryRepository {
   private val historyStore = MutableStateFlow<List<HistoryEntry>>(emptyList())
   private val seenApps = MutableStateFlow<Map<String, SeenApp>>(emptyMap())

   override fun getHistory(): Flow<Outcome<List<HistoryEntry>>> {
      return historyStore.map { Outcome.Success(it) }
   }

   override fun getSeenApps(): Flow<Outcome<List<SeenApp>>> {
      return seenApps.map { Outcome.Success(it.values.toList()) }
   }

   override suspend fun addHistoryEntry(entry: HistoryEntry) {
      historyStore.update { it + entry }
      val packageName = entry.packageName ?: return
      seenApps.update { apps ->
         val firstSeen = apps[packageName]?.firstSeen ?: entry.time
         apps + (packageName to SeenApp(packageName, entry.notificationTitle, firstSeen, entry.time))
      }
   }
}
