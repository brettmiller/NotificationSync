#pragma once
#include "pebble.h"

/** Settings byte 0 from the phone; says which group actions are switched off there (see group_actions.h). */
void group_menu_set_settings_flags(uint8_t flags);

/** Menu of actions for every notification of an app stack; the ids are copied. */
void group_menu_show(const char* app_name, const uint8_t* bucket_ids, uint8_t count);
/** Feed a raw touch event. Returns false when the menu is not the window on screen. */
bool group_menu_handle_touch(const TouchEvent* event);
