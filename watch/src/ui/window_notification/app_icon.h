#pragma once
#include <pebble.h>

#include "notification_store.h"

/**
 * Real launcher icons of the apps in the list (packet 19), drawn instead of the stock icon once they are here.
 * A few slots keyed by the item's app_key, least recently used evicted, one request to the phone at a time. The phone
 * also sends the newest apps' icons unasked after the list sync. Lives only in RAM, so each launch gets fresh icons
 * (and a Real app icons change applies on the next launch).
 */
#define APP_ICON_SLOTS 8
/** One square size for the list row and the card banner (30x25 box), so each app needs one transfer. */
#define APP_ICON_SIZE 25

/** The app's icon if it is here, else NULL (draw the stock icon); a miss asks the phone for it. */
GBitmap* app_icon_get(const NotificationItem* item);

/** Phone -> watch icon chunk (packet 19, same framing as photos): an answer, or unasked for an app in the list. */
void app_icon_receive(const uint8_t* data, size_t length);

/** A photo needs the connection: drop the request in flight, it is asked again on the next draw. */
void app_icon_cancel_request(void);

/** Called when an icon arrives, so the list and card can redraw. */
void app_icon_set_listener(void (*on_changed)(void));

void app_icon_clear(void);
