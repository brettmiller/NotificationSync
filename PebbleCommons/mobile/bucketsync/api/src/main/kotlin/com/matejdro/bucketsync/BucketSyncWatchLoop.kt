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
       * Called once the answer to the hello (the watch's whole list) has been delivered, with the watch's buckets in
       * the order it lists them.
       */
      onInitialSyncDone: suspend (activeBuckets: List<Int>) -> Unit = {},
   )
}
