package com.matejdro.pebblenotificationcenter.rules

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.async.coroutines.awaitAsOneOrNull
import app.cash.sqldelight.coroutines.asFlow
import com.matejdro.pebblenotificationcenter.rules.keys.PreferenceKeyWithDefault
import com.matejdro.pebblenotificationcenter.rules.keys.PreferencePair
import com.matejdro.pebblenotificationcenter.rules.keys.remove
import com.matejdro.pebblenotificationcenter.rules.keys.set
import com.matejdro.pebblenotificationcenter.rules.sqldelight.generated.DbRuleQueries
import com.matejdro.pebblenotificationcenter.rules.util.DatastoreFactory
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import dispatch.core.IOCoroutineScope
import dispatch.core.flowOnDefault
import dispatch.core.withDefault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import si.inova.kotlinova.core.outcome.Outcome

@Inject
@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
class RulesRepositoryImpl(
   private val ioScope: IOCoroutineScope,
   private val queries: DbRuleQueries,
   private val dataStoreFactory: DatastoreFactory,
) : RulesRepository {
   private val stores = HashMap<Int, DataStore<Preferences>>()

   override fun getAll(): Flow<Outcome<List<RuleMetadata>>> {
      return queries.selectAll().asFlow().map { query ->
         val list = query.awaitAsList()

         if (list.isEmpty()) {
            insert(DEFAULT_RULE_NAME)
         } else if (list.any { it.id == RULE_ID_DEFAULT_SETTINGS.toLong() && it.name == OLD_DEFAULT_RULE_NAME }) {
            // Older installs stored this name; a name the user picked is left alone
            queries.update(DEFAULT_RULE_NAME, RULE_ID_DEFAULT_SETTINGS.toLong())
         }

         Outcome.Success(list.map { it.toRuleMetadata() })
      }.flowOnDefault()
   }

   override fun getSingle(id: Int): Flow<Outcome<RuleMetadata?>> {
      return queries.selectSingle(id.toLong()).asFlow().map {
         Outcome.Success(it.awaitAsOneOrNull()?.toRuleMetadata())
      }.flowOnDefault()
   }

   override suspend fun insert(name: String) = withDefault<Int> {
      queries.transactionWithResult {
         queries.insert(name)
         val id = queries.lastInsertRowId().executeAsOne().toInt()
         renumber(queries.selectAll().executeAsList().map { it.id })
         id
      }
   }

   override suspend fun edit(ruleMetadata: RuleMetadata) = withDefault<Unit> {
      queries.update(ruleMetadata.name, ruleMetadata.id.toLong())
   }

   override suspend fun delete(id: Int) = withDefault<Unit> {
      require(id > RULE_ID_DEFAULT_SETTINGS) { "Default rule cannot be deleted" }
      queries.transaction {
         queries.delete(id.toLong())
         renumber(queries.selectAll().executeAsList().map { it.id })
      }
      getDataStore(id).updateData { emptyPreferences() }
   }

   override suspend fun reorder(id: Int, toIndex: Int) = withDefault<Unit> {
      require(id > RULE_ID_DEFAULT_SETTINGS && toIndex > 0) { "Default rule cannot be reordered" }
      queries.transaction {
         val ids = queries.selectAll().executeAsList().map { it.id }.toMutableList()
         require(ids.remove(id.toLong())) { "Rule $id does not exist" }
         ids.add(toIndex.coerceAtMost(ids.size), id.toLong())
         renumber(ids)
      }
   }

   // Rewriting every position (rather than shifting a range) also repairs duplicates left by older versions.
   private fun renumber(orderedIds: List<Long>) {
      orderedIds.forEachIndexed { index, ruleId -> queries.setSortOrder(index.toLong(), ruleId) }
   }

   override fun getRulePreferences(id: Int): Flow<Preferences> {
      return flow {
         val dataStore = getDataStore(id)
         emitAll(dataStore.data)
      }
   }

   override suspend fun updateRulePreferences(
      id: Int,
      vararg preferencesToSet: PreferencePair<*>,
   ) {
      getDataStore(id).edit { mutablePrefs ->
         for ((key, value) in preferencesToSet) {
            @Suppress("UNCHECKED_CAST")
            mutablePrefs[key as PreferenceKeyWithDefault<Any?>] = value
         }
      }
   }

   override suspend fun removeRulePreferences(id: Int, vararg keys: PreferenceKeyWithDefault<*>) {
      getDataStore(id).edit { mutablePrefs ->
         for (key in keys) {
            mutablePrefs.remove(key)
         }
      }
   }

   private fun getDataStore(id: Int): DataStore<Preferences> {
      stores[id]?.let { return it }

      return synchronized(stores) {
         stores.getOrPut(id) {
            val dataStoreScope = CoroutineScope(ioScope.coroutineContext + SupervisorJob(ioScope.coroutineContext.job))
            val dataStore = dataStoreFactory.createDatastore(dataStoreScope, id.toString())
            dataStore
         }
      }
   }

   override suspend fun copyRule(fromId: Int, nameOfCopy: String): Int {
      val newRuleId = insert(nameOfCopy)

      getDataStore(newRuleId).updateData { getRulePreferences(fromId).first() }

      return newRuleId
   }
}

private const val DEFAULT_RULE_NAME = "Default rule"
private const val OLD_DEFAULT_RULE_NAME = "Default Settings"
