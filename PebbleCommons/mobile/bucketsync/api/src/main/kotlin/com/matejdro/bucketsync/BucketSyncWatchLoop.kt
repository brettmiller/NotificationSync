package com.matejdro.bucketsync

import io.rebble.pebblekit2.common.model.PebbleDictionary

interface BucketSyncWatchLoop {
   fun sendFirstPacketAndStartLoop(
      helloPacketBase: PebbleDictionary,
      initialWatchVersion: UShort,
      watchBufferSize: Int,
      currentlyActiveBuckets: List<UByte>,
      maxActiveBuckets: Int = 15,
      onBucketsChanged: suspend () -> Unit = {},
      /**
       * Called once the watch has its whole list, with its buckets in the order it lists them: once the answer to the
       * hello has been delivered, or right away when the watch is already up to date (it then holds back that answer,
       * so it must return quickly).
       */
      onInitialSyncDone: suspend (activeBuckets: List<Int>) -> Unit = {},
   )
}
