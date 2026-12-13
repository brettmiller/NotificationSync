#pragma once
#include <stdbool.h>
#include <stdint.h>
#include "commons/connection/bucket_sync.h"

// Notifications that alerted during a pop-up session and that the user has not seen yet, oldest first.

void popup_queue_add(uint8_t bucket_id);
void popup_queue_mark_seen(uint8_t bucket_id);
void popup_queue_retain(bool (*exists)(uint8_t bucket_id));
/** Oldest unseen bucket other than `current`, or 0. */
uint8_t popup_queue_next(uint8_t current);
void popup_queue_clear(void);
