package com.matejdro.pebblenotificationcenter.bluetooth

interface SubmenuController {
   suspend fun showSubmenuOnTheWatch(notificationId: UByte, type: SubmenuType, items: List<SubmenuItem<*>>)
   fun <T> getPayloadForMenuItem(notificationId: UByte, menu: SubmenuType, index: Int): T?
}

enum class SubmenuType {
   REPLY_ANSWERS,

   SNOOZE,

   MUTE_MENU,

   HIDE_CHANNEL_CONFIRM,

   HIDE_APP_CONFIRM,
}

data class SubmenuItem<T>(val text: String, val payload: T, val voiceInput: Boolean = false)
