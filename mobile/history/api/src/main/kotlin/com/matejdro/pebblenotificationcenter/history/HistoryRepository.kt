package com.matejdro.pebblenotificationcenter.history

import kotlinx.coroutines.flow.Flow
import si.inova.kotlinova.core.outcome.Outcome

interface HistoryRepository {
   fun getHistory(): Flow<Outcome<List<HistoryEntry>>>

   /** Every app that ever posted a notification, by package. Never pruned, unlike [getHistory]. */
   fun getSeenApps(): Flow<Outcome<List<SeenApp>>>

   /** Also records the entry's app as seen, when it has a package. */
   suspend fun addHistoryEntry(entry: HistoryEntry)
}
