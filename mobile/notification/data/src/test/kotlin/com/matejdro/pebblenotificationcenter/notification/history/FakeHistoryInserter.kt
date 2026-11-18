package com.matejdro.pebblenotificationcenter.notification.history

import com.matejdro.pebblenotificationcenter.notification.MasterSwitchRule
import com.matejdro.pebblenotificationcenter.notification.model.ParsedNotification

class FakeHistoryInserter : HistoryInserter {
   val insertedEntries = ArrayList<InsertedEntry>()

   override suspend fun insertHistoryEntry(
      notification: ParsedNotification,
      affectedRules: List<String>,
      hideReason: HideReason?,
      muteReason: MuteReason?,
      masterSwitchRule: MasterSwitchRule?,
   ) {
      insertedEntries += InsertedEntry(notification, affectedRules, hideReason, muteReason, masterSwitchRule)
   }

   data class InsertedEntry(
      val notification: ParsedNotification,
      val affectedRules: List<String>,
      val hideReason: HideReason?,
      val muteReason: MuteReason?,
      val masterSwitchRule: MasterSwitchRule?,
   )
}
