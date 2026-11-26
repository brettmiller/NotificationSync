#include "app_icon.h"

#include "connection/packets.h"
#include "image_chunk.h"

// Same request handling as photos (notification_image.c): a busy outbox is retried, a stalled transfer times out.
#define REQUEST_RETRY_MS 250
#define REQUEST_MAX_TRIES 20
#define TRANSFER_TIMEOUT_MS 20000
// Also covers "no image" (setting off, app gone).
#define APP_ICON_RETRY_AFTER_S 30

typedef enum
{
    IconEmpty,
    IconPending,
    IconReady,
    IconFailed,
} IconState;

typedef struct
{
    uint32_t key;
    IconState state;
    GBitmap* bitmap;
    uint32_t last_used;
    /** When it failed. */
    time_t resolved_at;
} IconSlot;

static IconSlot slots[APP_ICON_SLOTS];
static uint32_t use_clock;
static IconSlot* pending;
static uint8_t pending_bucket;
// The transfer being decoded (asked for or not): the phone sends one icon at a time.
static GBitmap* incoming;
static uint8_t incoming_bucket;
static uint8_t request_tries;
static AppTimer* retry_timer;
static AppTimer* timeout_timer;
static void (*listener)(void);

static void cancel_timer(AppTimer** timer)
{
    if (*timer != NULL)
    {
        app_timer_cancel(*timer);
        *timer = NULL;
    }
}

static void empty_slot(IconSlot* slot)
{
    if (slot->bitmap != NULL)
    {
        gbitmap_destroy(slot->bitmap);
    }
    *slot = (IconSlot){0};
}

static void drop_incoming(void)
{
    if (incoming != NULL)
    {
        gbitmap_destroy(incoming);
        incoming = NULL;
    }
}

static void end_request(void)
{
    cancel_timer(&retry_timer);
    cancel_timer(&timeout_timer);
    drop_incoming();
    pending = NULL;
}

static void notify(void)
{
    if (listener != NULL)
    {
        listener();
    }
}

static void resolve(const IconState state)
{
    IconSlot* slot = pending;
    if (state == IconReady)
    {
        slot->bitmap = incoming;
        incoming = NULL;
    }
    end_request();
    slot->state = state;
    slot->resolved_at = time(NULL);
    notify();
}

static void give_up(void)
{
    resolve(IconFailed);
}

static void on_transfer_timeout(void* context)
{
    (void)context;
    timeout_timer = NULL;
    give_up();
}

static void restart_timeout(void)
{
    cancel_timer(&timeout_timer);
    timeout_timer = app_timer_register(TRANSFER_TIMEOUT_MS, on_transfer_timeout, NULL);
}

static void try_send_request(void* context)
{
    (void)context;
    retry_timer = NULL;
    if (pending == NULL)
    {
        return;
    }
    if (send_app_icon_request(pending_bucket, APP_ICON_SIZE, APP_ICON_SIZE))
    {
        restart_timeout();
        return;
    }
    if (++request_tries < REQUEST_MAX_TRIES)
    {
        retry_timer = app_timer_register(REQUEST_RETRY_MS, try_send_request, NULL);
    }
    else
    {
        give_up();
    }
}

static IconSlot* find(const uint32_t key)
{
    for (int i = 0; i < APP_ICON_SLOTS; i++)
    {
        if (slots[i].state != IconEmpty && slots[i].key == key)
        {
            return &slots[i];
        }
    }
    return NULL;
}

/** An empty slot, else the least recently used one; never the one the request in flight will fill. */
static IconSlot* victim(void)
{
    IconSlot* oldest = NULL;
    for (int i = 0; i < APP_ICON_SLOTS; i++)
    {
        IconSlot* slot = &slots[i];
        if (slot == pending)
        {
            continue;
        }
        if (slot->state == IconEmpty)
        {
            return slot;
        }
        if (oldest == NULL || slot->last_used < oldest->last_used)
        {
            oldest = slot;
        }
    }
    return oldest;
}

static void start_request(IconSlot* slot, const uint8_t bucket_id)
{
    pending = slot;
    pending_bucket = bucket_id;
    request_tries = 0;
    try_send_request(NULL);
}

GBitmap* app_icon_get(const NotificationItem* item)
{
    if (item == NULL || item->app_key == 0)
    {
        return NULL;
    }
    const uint32_t key = item->app_key;
    IconSlot* slot = find(key);
    if (slot != NULL)
    {
        slot->last_used = ++use_clock;
        if (slot->state != IconFailed || pending != NULL || time(NULL) - slot->resolved_at < APP_ICON_RETRY_AFTER_S)
        {
            return slot->bitmap;
        }
    }
    if (pending != NULL)
    {
        return NULL;
    }

    if (slot == NULL)
    {
        slot = victim();
        empty_slot(slot);
        slot->key = key;
        slot->last_used = ++use_clock;
    }
    slot->state = IconPending;
    start_request(slot, item->bucket_id);
    return NULL;
}

bool app_icon_awaited(const NotificationItem* item)
{
    if (item == NULL || item->app_key == 0)
    {
        return false;
    }
    const IconSlot* slot = find(item->app_key);
    // No slot: asked once the request in flight is done. A retry of a failed icon keeps showing the stock one.
    return slot == NULL || (slot->state == IconPending && slot->resolved_at == 0);
}

/** Key of the app of an icon nobody asked for, if it is in the list and has no slot yet (else 0: not wanted). */
static uint32_t unasked_key(const uint8_t bucket_id)
{
    const NotificationItem* item = notification_store_item_by_bucket(bucket_id);
    if (item == NULL || item->app_key == 0 || find(item->app_key) != NULL)
    {
        return 0;
    }
    return item->app_key;
}

static void store_unasked(const uint32_t key)
{
    IconSlot* slot = victim();
    empty_slot(slot);
    *slot = (IconSlot){.key = key, .state = IconReady, .bitmap = incoming, .last_used = ++use_clock};
    incoming = NULL;
    notify();
}

void app_icon_receive(const uint8_t* data, const size_t length)
{
    if (length < 4)
    {
        return;
    }
    const uint8_t bucket = data[0];
    const bool asked = pending != NULL && bucket == pending_bucket;
    // Checked on every chunk, so an app that got a slot meanwhile (asked, or already stored) is not stored twice.
    const uint32_t key = asked ? 0 : unasked_key(bucket);
    if (!asked && key == 0)
    {
        return;
    }
    if (bucket != incoming_bucket)
    {
        // Another transfer took over: the half-decoded one is never completed.
        drop_incoming();
        incoming_bucket = bucket;
    }
    const ImageChunkResult result = image_chunk_receive(&incoming, data, length, GSize(APP_ICON_SIZE, APP_ICON_SIZE));
    if (!asked)
    {
        if (result == IMAGE_CHUNK_DONE)
        {
            store_unasked(key);
        }
        return;
    }
    switch (result)
    {
    case IMAGE_CHUNK_NO_IMAGE:
        resolve(IconFailed);
        break;
    case IMAGE_CHUNK_DONE:
        resolve(IconReady);
        break;
    case IMAGE_CHUNK_MORE:
        restart_timeout();
        break;
    case IMAGE_CHUNK_IGNORED:
        break;
    }
}

void app_icon_cancel_request(void)
{
    if (pending == NULL)
    {
        return;
    }
    IconSlot* slot = pending;
    end_request();
    if (slot->resolved_at != 0)
    {
        // A retry of a failed icon (its retry time has passed): keep the stock icon showing; the next draw asks again.
        slot->state = IconFailed;
        return;
    }
    empty_slot(slot);
}

void app_icon_set_listener(void (*on_changed)(void))
{
    listener = on_changed;
}

void app_icon_clear(void)
{
    end_request();
    for (int i = 0; i < APP_ICON_SLOTS; i++)
    {
        empty_slot(&slots[i]);
    }
    use_clock = 0;
    incoming_bucket = 0;
}
