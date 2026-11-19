#pragma once
#include "pebble.h"

void window_notification_action_list_init(const Window* window);
void window_notification_action_list_deinit();

void window_notification_action_list_show();
void window_notification_action_list_hide();

void window_notification_action_list_move_up();
void window_notification_action_list_move_down();
void window_notification_action_select();
void window_notification_action_list_receive_submenu(const uint8_t* data, size_t data_size);
/** Touch while the menu is up: tap a row to choose it, drag to scroll, swipe right to close. False when it is closed. */
bool window_notification_action_list_handle_touch(const TouchEvent* event);
