#pragma once
#include <stdbool.h>
#include <stdint.h>
#include "commons/connection/bucket_sync.h"

// Notifications that alerted and that the user has not seen yet, in the order they alerted.

/** Already queued keeps its place, so a repeat alert doesn't jump the line. */
void popup_queue_add(uint8_t bucket_id);
void popup_queue_mark_seen(uint8_t bucket_id);
void popup_queue_retain(bool (*exists)(uint8_t bucket_id));
/** Oldest unseen bucket other than `current`, or 0. */
uint8_t popup_queue_next(uint8_t current);
/** Oldest unseen bucket that `usable` accepts, or 0. */
uint8_t popup_queue_oldest(bool (*usable)(uint8_t bucket_id));
bool popup_queue_contains(uint8_t bucket_id);
void popup_queue_clear(void);
