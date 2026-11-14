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

static NotificationItem item(uint8_t bucket, const char* app)
{
    NotificationItem result = {.bucket_id = bucket};
    strcpy(result.app_name, app);
    return result;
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
}

int main(void)
{
    app_icon_set_listener(on_changed);

    // A miss asks once; nothing else is asked while that request is in flight.
    reset();
    NotificationItem ynab = item(2, "YNAB");
    NotificationItem ynab_again = item(3, "YNAB");
    NotificationItem mail = item(4, "Mail");
    assert(app_icon_get(&ynab) == NULL);
    assert(requests == 1 && requested_bucket == 2);
    assert(app_icon_get(&ynab_again) == NULL);
    assert(app_icon_get(&mail) == NULL);
    assert(requests == 1);
    NotificationItem nameless = item(5, "");
    assert(app_icon_get(&nameless) == NULL);
    assert(requests == 1);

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
    char name[8];
    for (int i = 0; i <= APP_ICON_SLOTS; i++)
    {
        snprintf(name, sizeof(name), "app%d", i);
        apps[i] = item(10 + i, name);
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
    now += 1;
    assert(app_icon_get(&ynab) == NULL);
    assert(requests == 2);

    // A transfer that stops arriving times out into a failure, freeing the request for other apps.
    reset();
    app_icon_get(&ynab);
    app_icon_receive(first, sizeof(first));
    assert(fire(on_transfer_timeout));
    assert(live_bitmaps == 0);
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

    // A ready icon is asked again after a while (setting switched off, app updated); the old one stays on screen
    // until the answer is complete, and "no image" drops it for the stock icon.
    reset();
    app_icon_get(&ynab);
    reply(2);
    GBitmap* old = app_icon_get(&ynab);
    assert(old != NULL && requests == 1);
    now += APP_ICON_REFRESH_AFTER_S;
    assert(app_icon_get(&ynab) == old);
    assert(requests == 2);
    app_icon_receive(first, sizeof(first));
    assert(app_icon_get(&ynab) == old);
    assert(live_bitmaps == 2);
    app_icon_receive(last, sizeof(last));
    assert(app_icon_get(&ynab) != NULL && app_icon_get(&ynab)->size.w == 3);
    assert(live_bitmaps == 1);
    now += APP_ICON_REFRESH_AFTER_S;
    app_icon_get(&ynab);
    app_icon_cancel_request(); // a photo taking over keeps the old icon
    assert(app_icon_get(&ynab) != NULL);
    reply_no_image(2);
    assert(app_icon_get(&ynab) == NULL);
    reply_no_image(2);
    assert(app_icon_get(&ynab) == NULL);
    assert(live_bitmaps == 0);

    // Clear frees everything.
    reset();
    app_icon_get(&ynab);
    reply(2);
    assert(live_bitmaps == 1);
    app_icon_get(&mail);
    app_icon_receive(first, sizeof(first)); // stray partial for a bucket not in flight
    app_icon_clear();
    assert(live_bitmaps == 0);
    for (int i = 0; i < 4; i++) assert(timers[i].callback == NULL);

    puts("Watch app icon cache passed: miss/request, fill, eviction, failure window, timeout, cancel, refresh, clear.");
}
