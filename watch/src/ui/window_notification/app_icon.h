#pragma once
#include <pebble.h>

#include "notification_store.h"

/**
 * Real launcher icons of the apps in the list (packet 19), drawn instead of the stock icon once they are here.
 * A few slots keyed by a hash of the app name, least recently used evicted, one request to the phone at a time.
 * Lives only in RAM. A shown icon is asked for again after a minute, so switching Real app icons off (or an app
 * update) reaches the watch without a relaunch.
 */
#define APP_ICON_SLOTS 8
/** One square size for the list row and the card banner (30x25 box), so each app needs one transfer. */
#define APP_ICON_SIZE 25

/** The app's icon if it is here, else NULL (draw the stock icon); a miss asks the phone for it. */
GBitmap* app_icon_get(const NotificationItem* item);

/** Phone -> watch icon chunk (packet 19, same framing as photos). */
void app_icon_receive(const uint8_t* data, size_t length);

/** A photo needs the connection: drop the request in flight, it is asked again on the next draw. */
void app_icon_cancel_request(void);

/** Called when an icon arrives, so the list and card can redraw. */
void app_icon_set_listener(void (*on_changed)(void));

void app_icon_clear(void);
