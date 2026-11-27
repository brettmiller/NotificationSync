package com.matejdro.pebblenotificationcenter.navigation.keys

import com.matejdro.pebblenotificationcenter.navigation.keys.base.BaseScreenKey
import com.matejdro.pebblenotificationcenter.navigation.keys.base.ListKey
import kotlinx.serialization.Serializable

@Serializable
data class RuleListScreenKey(
   /** When set, the screen opens with this app's notification types showing. */
   val openAppPackage: String? = null,
) : BaseScreenKey(), ListKey
