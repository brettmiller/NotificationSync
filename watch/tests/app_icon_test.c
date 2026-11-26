// Exercise the real app icon cache on the host, with only Pebble OS calls stubbed.
#include <assert.h>
#include <stdio.h>
#include <pebble.h>

static time_t now = 1000;
#define time(x) ((void)(x), now)
#include "../src/ui/window_notification/app_icon.c"
#include "../src/ui/window_notification/image_chunk.c"
#undef time

struct GBitmap
{
    GSize size;
    GColor* palette;
    uint8_t data[64 * 64];
};
static int live_bitmaps;
GBitmap* gbitmap_create_blank_with_palette(GSize size, GBitmapFormat format, GColor* palette, bool free_on_destroy)
{
    (void)format;
    assert(free_on_destroy);
    GBitmap* bitmap = calloc(1, sizeof(GBitmap));
    bitmap->size = size;
    bitmap->palette = palette;
    live_bitmaps++;
    return bitmap;
}
void gbitmap_destroy(GBitmap* bitmap)
{
    free(bitmap->palette);
    free(bitmap);
    live_bitmaps--;
}
GRect gbitmap_get_bounds(const GBitmap* bitmap) { return (GRect){.size = bitmap->size}; }
uint16_t gbitmap_get_bytes_per_row(const GBitmap* bitmap) { return (bitmap->size.w + 1) / 2; }
uint8_t* gbitmap_get_data(const GBitmap* bitmap) { return (uint8_t*)bitmap->data; }
GColor* gbitmap_get_palette(const GBitmap* bitmap) { return bitmap->palette; }

static AppTimer timers[4];
AppTimer* app_timer_register(uint32_t delay, void (*cb)(void*), void* context)
{
    (void)delay; (void)context;
    for (int i = 0; i < 4; i++)
    {
        if (timers[i].callback == NULL) { timers[i].callback = cb; return &timers[i]; }
    }
    assert(false);
    return NULL;
}
void app_timer_cancel(AppTimer* timer) { timer->callback = NULL; }
static bool fire(void (*cb)(void*))
{
    for (int i = 0; i < 4; i++)
    {
        if (timers[i].callback == cb) { timers[i].callback = NULL; cb(NULL); return true; }
    }
    return false;
}

static int requests;
static uint8_t requested_bucket;
static bool outbox_free = true;
bool send_app_icon_request(uint8_t bucket_id, uint16_t width, uint16_t height)
{
    assert(width == APP_ICON_SIZE && height == APP_ICON_SIZE);
    if (!outbox_free) return false;
    requests++;
    requested_bucket = bucket_id;
    return true;
}

static int changes;
static void on_changed(void) { changes++; }

// The notifications in the list, as notification_store_item_by_bucket finds them.
static const NotificationItem* listed[16];
static int listed_count;
const NotificationItem* notification_store_item_by_bucket(uint8_t bucket_id)
{
    for (int i = 0; i < listed_count; i++)
    {
        if (listed[i]->bucket_id == bucket_id) return listed[i];
    }
    return NULL;
}
static void list(const NotificationItem* item) { listed[listed_count++] = item; }

static NotificationItem item(uint8_t bucket, uint32_t app_key)
{
    return (NotificationItem){.bucket_id = bucket, .app_key = app_key};
}

// One-chunk 1x1 icon for this bucket.
static void reply(uint8_t bucket)
{
    const uint8_t chunk[] = {bucket, 0x03, 0, 0, 0, 1, 0, 1, 1, 0xC0, 0x10};
    app_icon_receive(chunk, sizeof(chunk));
}

static void reply_no_image(uint8_t bucket)
{
    const uint8_t chunk[] = {bucket, 0x04, 0, 0};
    app_icon_receive(chunk, sizeof(chunk));
}

static void reset(void)
{
    app_icon_clear();
    memset(timers, 0, sizeof(timers));
    requests = 0;
    changes = 0;
    outbox_free = true;
    listed_count = 0;
}

int main(void)
{
    app_icon_set_listener(on_changed);

    // A miss asks once; nothing else is asked while that request is in flight.
    reset();
    NotificationItem ynab = item(2, 0x10001);
    NotificationItem ynab_again = item(3, 0x10001);
    NotificationItem mail = item(4, 0x10002);
    assert(app_icon_get(&ynab) == NULL);
    assert(requests == 1 && requested_bucket == 2);
    assert(app_icon_get(&ynab_again) == NULL);
    assert(app_icon_get(&mail) == NULL);
    assert(requests == 1);
    NotificationItem nameless = item(5, 0);
    assert(app_icon_get(&nameless) == NULL);
    assert(requests == 1);
    // Both are on their way (mail once ynab's request is done): no stock icon meanwhile. No app key: stock icon.
    assert(app_icon_awaited(&ynab) && app_icon_awaited(&mail));
    assert(!app_icon_awaited(&nameless));

    // A chunk sequence fills the slot; another notification of the same app uses it without asking.
    const uint8_t first[] = {2, 0x01, 0, 0, 0, 3, 0, 2, 2, 0xC0, 0xFF, 0x01};
    const uint8_t last[] = {2, 0x02, 0, 3, 0x10};
    app_icon_receive(first, sizeof(first));
    assert(app_icon_get(&ynab) == NULL);
    app_icon_receive(last, sizeof(last));
    GBitmap* icon = app_icon_get(&ynab_again);
    assert(icon != NULL && icon->size.w == 3 && icon->size.h == 2);
    assert(icon->data[0] == 0x01 && icon->data[3] == 0x10);
    assert(changes == 1);
    assert(requests == 1);
    assert(app_icon_get(&mail) == NULL);
    assert(requests == 2 && requested_bucket == 4);

    // A chunk for another bucket, or one bigger than the slot, is not taken.
    const uint8_t stray[] = {9, 0x03, 0, 0, 0, 1, 0, 1, 1, 0xC0, 0x10};
    app_icon_receive(stray, sizeof(stray));
    const uint8_t huge[] = {4, 0x03, 0, 0, 0, 26, 0, 1, 1, 0xC0, 0x10};
    app_icon_receive(huge, sizeof(huge));
    assert(app_icon_get(&mail) == NULL);
    assert(requests == 2);

    // Eviction drops the least recently used app when every slot is full.
    reset();
    NotificationItem apps[APP_ICON_SLOTS + 1];
    for (int i = 0; i <= APP_ICON_SLOTS; i++)
    {
        apps[i] = item(10 + i, 0x10010 + i);
    }
    for (int i = 0; i < APP_ICON_SLOTS; i++)
    {
        app_icon_get(&apps[i]);
        reply(10 + i);
    }
    assert(live_bitmaps == APP_ICON_SLOTS);
    assert(app_icon_get(&apps[0]) != NULL); // app0 used again: app1 is now the oldest
    app_icon_get(&apps[APP_ICON_SLOTS]);
    reply(10 + APP_ICON_SLOTS);
    assert(live_bitmaps == APP_ICON_SLOTS);
    assert(app_icon_get(&apps[APP_ICON_SLOTS]) != NULL);
    assert(app_icon_get(&apps[0]) != NULL);
    const int before = requests;
    assert(app_icon_get(&apps[1]) == NULL);
    assert(requests == before + 1);

    // A failed app is not asked again until the retry window passes.
    reset();
    app_icon_get(&ynab);
    reply_no_image(2);
    assert(requests == 1);
    assert(app_icon_get(&ynab) == NULL);
    now += APP_ICON_RETRY_AFTER_S - 1;
    assert(app_icon_get(&ynab) == NULL);
    assert(requests == 1);
    assert(!app_icon_awaited(&ynab));
    now += 1;
    assert(app_icon_get(&ynab) == NULL);
    assert(requests == 2);
    // The retry keeps the stock icon, also when a photo cancels it; the next draw retries at once.
    assert(!app_icon_awaited(&ynab));
    app_icon_cancel_request();
    assert(!app_icon_awaited(&ynab));
    assert(app_icon_get(&ynab) == NULL);
    assert(requests == 3);

    // A transfer that stops arriving times out into a failure, freeing the request for other apps.
    reset();
    app_icon_get(&ynab);
    app_icon_receive(first, sizeof(first));
    assert(fire(on_transfer_timeout));
    assert(live_bitmaps == 0);
    assert(!app_icon_awaited(&ynab));
    app_icon_get(&mail);
    assert(requests == 2 && requested_bucket == 4);

    // A busy outbox is retried by timer.
    reset();
    outbox_free = false;
    app_icon_get(&ynab);
    assert(requests == 0);
    outbox_free = true;
    assert(fire(try_send_request));
    assert(requests == 1);

    // A photo taking over cancels the request; the next draw asks again.
    reset();
    app_icon_get(&ynab);
    app_icon_cancel_request();
    reply(2);
    assert(app_icon_get(&ynab) == NULL);
    assert(requests == 2);

    // An icon the watch didn't ask for (sent after the list sync) is kept for an app in the list it doesn't have.
    reset();
    list(&ynab);
    list(&mail);
    reply(2);
    assert(live_bitmaps == 1 && changes == 1);
    assert(app_icon_get(&ynab) != NULL && app_icon_get(&ynab_again) != NULL);
    assert(requests == 0);
    // Not again for an app it has (the same app's other notification included), nor for a bucket not in the list.
    list(&ynab_again);
    reply(3);
    reply(9);
    assert(live_bitmaps == 1 && changes == 1);
    // A multi-chunk one too; a "no image" for it changes nothing.
    reset();
    list(&mail);
    const uint8_t mail_first[] = {4, 0x01, 0, 0, 0, 3, 0, 2, 2, 0xC0, 0xFF, 0x01};
    const uint8_t mail_last[] = {4, 0x02, 0, 3, 0x10};
    app_icon_receive(mail_first, sizeof(mail_first));
    app_icon_receive(mail_last, sizeof(mail_last));
    assert(live_bitmaps == 1 && app_icon_get(&mail)->size.w == 3);
    reply_no_image(4);
    assert(live_bitmaps == 1 && app_icon_get(&mail) != NULL);

    // A full cache drops the least recently used app for it, never the slot of the request in flight.
    reset();
    for (int i = 0; i < APP_ICON_SLOTS; i++)
    {
        app_icon_get(&apps[i]);
        reply(10 + i);
    }
    NotificationItem asked = item(30, 0x10030);
    assert(app_icon_get(&asked) == NULL); // takes app0's slot
    for (int i = 1; i < APP_ICON_SLOTS; i++)
    {
        app_icon_get(&apps[i]); // the request's slot is now the oldest, app1 the oldest icon
    }
    list(&apps[APP_ICON_SLOTS]);
    reply(10 + APP_ICON_SLOTS);
    assert(live_bitmaps == APP_ICON_SLOTS - 1);
    assert(find(asked.app_key) == pending && pending->state == IconPending);
    assert(find(apps[1].app_key) == NULL);
    assert(app_icon_get(&apps[APP_ICON_SLOTS]) != NULL);
    reply(30);
    assert(app_icon_get(&asked) != NULL && live_bitmaps == APP_ICON_SLOTS);
    assert(requests == APP_ICON_SLOTS + 1);

    // Racing the watch's own request for the same app, the icon is stored once and nothing leaks.
    reset();
    list(&ynab);
    list(&ynab_again);
    app_icon_get(&ynab); // asks for bucket 2
    reply(3);            // sent unasked for the same app's other notification: the request will fill it
    assert(live_bitmaps == 0);
    reply(2);            // the unasked icon for bucket 2 itself answers the request
    assert(live_bitmaps == 1 && app_icon_get(&ynab) != NULL);
    reply(2);            // and the phone's answer to the request is then not stored again
    assert(live_bitmaps == 1 && changes == 1);
    // Half an unasked icon cut off by another transfer is dropped, not leaked, and its rest is not taken.
    reset();
    list(&mail);
    app_icon_receive(mail_first, sizeof(mail_first));
    assert(live_bitmaps == 1);
    app_icon_get(&ynab);
    reply(2);
    app_icon_receive(mail_last, sizeof(mail_last));
    assert(live_bitmaps == 1 && app_icon_get(&ynab) != NULL && app_icon_get(&mail) == NULL);

    // A 4x4 icon cut to a circle (corners clear, palette entry 1) gets a ring; an uncut square or a rounder cut does not.
    reset();
    app_icon_get(&ynab);
    const uint8_t disc[] = {2, 0x03, 0, 0, 0, 4, 0, 4, 2, 0xC0, 0x00, 0x10, 0x01, 0, 0, 0, 0, 0x10, 0x01};
    app_icon_receive(disc, sizeof(disc));
    assert(app_icon_is_disc(app_icon_get(&ynab)));
    reset();
    app_icon_get(&ynab);
    const uint8_t square[] = {2, 0x03, 0, 0, 0, 4, 0, 4, 2, 0xC0, 0x00, 0, 0, 0, 0, 0, 0, 0, 0};
    app_icon_receive(square, sizeof(square));
    assert(!app_icon_is_disc(app_icon_get(&ynab)));
    reset();
    list(&mail);
    const uint8_t blob[] = {4, 0x03, 0, 0, 0, 4, 0, 4, 2, 0xC0, 0x00, 0x11, 0x11, 0x10, 0x01, 0x10, 0x01, 0x11, 0x11};
    app_icon_receive(blob, sizeof(blob));
    assert(app_icon_get(&mail) != NULL && !app_icon_is_disc(app_icon_get(&mail)));

    // Clear frees everything.
    reset();
    app_icon_get(&ynab);
    reply(2);
    assert(live_bitmaps == 1);
    app_icon_get(&mail);
    app_icon_receive(first, sizeof(first)); // stray partial for a bucket not in flight
    NotificationItem other = item(6, 0x10006);
    list(&other);
    const uint8_t other_first[] = {6, 0x01, 0, 0, 0, 3, 0, 2, 2, 0xC0, 0xFF, 0x01};
    app_icon_receive(other_first, sizeof(other_first)); // half an unasked icon
    assert(live_bitmaps == 2);
    app_icon_clear();
    assert(live_bitmaps == 0);
    for (int i = 0; i < 4; i++) assert(timers[i].callback == NULL);

    puts("Watch app icon cache passed: miss/request, fill, eviction, failure window, timeout, cancel, unasked icons, clear.");
}
