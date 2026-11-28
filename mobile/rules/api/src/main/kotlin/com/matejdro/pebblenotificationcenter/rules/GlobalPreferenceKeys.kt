package com.matejdro.pebblenotificationcenter.rules

import com.matejdro.pebblenotificationcenter.rules.keys.BooleanPreferenceKeyWithDefault
import com.matejdro.pebblenotificationcenter.rules.keys.IntPreferenceKeyWithDefault
import com.matejdro.pebblenotificationcenter.rules.keys.StringListPreferenceKeyWithDefault
import com.matejdro.pebblenotificationcenter.rules.keys.StringPreferenceKeyWithDefault
import com.matejdro.pebblenotificationcenter.rules.keys.StringSetPreferenceKeyWithDefault

object GlobalPreferenceKeys {
   val muteWatch = BooleanPreferenceKeyWithDefault("mute_watch", false)
   val mutePhone = BooleanPreferenceKeyWithDefault("mute_phone", false)
   val skipNotificationsWhenPhoneUnlocked = BooleanPreferenceKeyWithDefault(
      "skip_notifications_when_phone_unlocked",
      false
   )
   val waitForWatchfaceBeforeOpening = BooleanPreferenceKeyWithDefault(
      "wait_for_watchface_before_opening",
      false
   )
   val stockPebbleOsNotifications = BooleanPreferenceKeyWithDefault(
      "stock_pebble_os_notifications",
      false
   )
   val deferNewNotificationsWhileInteracting = BooleanPreferenceKeyWithDefault(
      "defer_new_notifications_while_interacting",
      true
   )
   val actionOrder = StringListPreferenceKeyWithDefault("action_order", emptyList())
   val disabledActions = StringSetPreferenceKeyWithDefault("disabled_actions", emptySet())

   /** Notifications dismissed from the watch only, as "<content hash>:<notification key>". */
   val dismissedFromWatch = StringSetPreferenceKeyWithDefault("dismissed_from_watch", emptySet())

   /** 0 = [actionOrder] holds display titles, 1 = it holds stable action ids. */
   val actionOrderVersion = IntPreferenceKeyWithDefault("action_order_version", 0)

   val autoCloseSeconds = IntPreferenceKeyWithDefault("auto_close", 600)
   val autoCloseManualSeconds = IntPreferenceKeyWithDefault("auto_close_manual", 0)
   val newNotificationInteractionTimeoutSeconds = IntPreferenceKeyWithDefault(
      "new_notification_interaction_timeout",
      10
   )
   val showMessagingStyleChronologically = BooleanPreferenceKeyWithDefault("show_messaging_style_chronologically", false)

   /** Notification text size on the watch, one of the WATCH_TEXT_SIZE_* values. */
   val watchTextSize = IntPreferenceKeyWithDefault("watch_content_size", WATCH_TEXT_SIZE_MATCH_WATCH)

   /** White text on black on the watch, like PebbleOS dark mode. */
   /** Watch colours: [WATCH_THEME_LIGHT], [WATCH_THEME_DARK] or [WATCH_THEME_MATCH_WATCH] (follow PebbleOS Dark Mode). */
   val watchTheme = IntPreferenceKeyWithDefault("watch_theme", WATCH_THEME_MATCH_WATCH)

   /** Each app's own launcher icon on the watch instead of the stock PebbleOS one. Read by the phone only. */
   val watchRealAppIcons = BooleanPreferenceKeyWithDefault("watch_real_app_icons", true)

   /**
    * Selected row colour in the watch list, as sent to the watch: 0 = Automatic (Oxford blue light, Cobalt blue
    * dark), 1 = Oxford blue, 2 = Cobalt blue, 3 = Dark grey, 4 = Imperial purple, 5 = Folly.
    */
   val watchListHighlight = IntPreferenceKeyWithDefault("watch_list_highlight", 0)

   /** Watch list in the phone's sections (Conversations, Notifications, Silent) with headers. */
   val watchGroupSections = BooleanPreferenceKeyWithDefault("watch_group_sections", true)

   /** With sections on, Notifications goes above Conversations when it holds the newest one. Silent stays last. */
   val watchNewestSectionFirst = BooleanPreferenceKeyWithDefault("watch_newest_section_first", false)

   /** Notifications the phone stacks together (same app group) fold into one row on the watch. */
   val watchStackApps = BooleanPreferenceKeyWithDefault("watch_stack_apps", true)

   /** Up on the first list row goes to the last and down on the last goes to the first. */
   val watchWrapNavigation = BooleanPreferenceKeyWithDefault("watch_wrap_navigation", false)

   /** App stacks start expanded when the watch list opens (only with [watchStackApps]). */
   val watchStacksStartOpen = BooleanPreferenceKeyWithDefault("watch_stacks_start_open", false)

   /** Android 16 categories on the watch: off leaves that category off the watch. */
   val watchShowSuggested = BooleanPreferenceKeyWithDefault("watch_show_suggested", true)
   val watchShowPromotions = BooleanPreferenceKeyWithDefault("watch_show_promotions", true)
   val watchShowNews = BooleanPreferenceKeyWithDefault("watch_show_news", true)
   val watchShowSocial = BooleanPreferenceKeyWithDefault("watch_show_social", true)

   /**
    * When off, the watchapp never buzzes or opens by itself: it is only a mirror of the shade, e.g. alongside
    * PebbleOS's own notifications from the Pebble app.
    */
   val popUpOnWatch = BooleanPreferenceKeyWithDefault("pop_up_on_watch", true)

   val notifyOnReconnect = BooleanPreferenceKeyWithDefault("notify_on_reconnect", true)

   /** Phone-only UI state: the Rules list's sort and filter chips, stored by their persisted names. */
   val ruleListSort = StringPreferenceKeyWithDefault("rule_list_sort", "recent")
   val ruleListFilter = StringPreferenceKeyWithDefault("rule_list_filter", "all")

   /** Phone-only UI state: whether a Settings section is open. Keyed by a stable id, not its title. */
   fun settingsSectionExpanded(sectionId: String) =
      BooleanPreferenceKeyWithDefault("settings_section_expanded_$sectionId", false)
}

const val WATCH_THEME_LIGHT = 0
const val WATCH_THEME_DARK = 1
const val WATCH_THEME_MATCH_WATCH = 2
