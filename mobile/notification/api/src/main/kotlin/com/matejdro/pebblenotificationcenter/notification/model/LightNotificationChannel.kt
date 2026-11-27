package com.matejdro.pebblenotificationcenter.notification.model

import androidx.compose.runtime.Stable

@Stable
data class LightNotificationChannel(
   val id: String,
   val title: String,
   val groupId: String? = null,
   val description: String? = null,
)

@Stable
data class LightNotificationChannelGroup(val id: String, val title: String)
