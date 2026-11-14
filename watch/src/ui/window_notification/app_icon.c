#include "app_icon.h"

#include "connection/packets.h"
#include "image_chunk.h"

// Same request handling as photos (notification_image.c): a busy outbox is retried, a stalled transfer times out.
#define REQUEST_RETRY_MS 250
#define REQUEST_MAX_TRIES 20
#define TRANSFER_TIMEOUT_MS 20000
// Also covers "no image" (setting off, app gone), so turning the setting on shows icons without a relaunch.
#define APP_ICON_RETRY_AFTER_S 30
// A shown icon is asked again after this, so turning the setting off (or an app update) reaches the watch.
#define APP_ICON_REFRESH_AFTER_S 60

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
    /** When it last became ready or failed. */
    time_t resolved_at;
} IconSlot;

static IconSlot slots[APP_ICON_SLOTS];
static uint32_t use_clock;
static IconSlot* pending;
static uint8_t pending_bucket;
// Decoded apart from the slot, so a refreshed icon keeps showing the old one until the new one is complete.
static GBitmap* incoming;
static uint8_t request_tries;
static AppTimer* retry_timer;
static AppTimer* timeout_timer;
static void (*listener)(void);

static uint32_t hash_app_name(const char* name)
{
    // djb2; 0 is kept for "no key" so an empty slot never matches.
    uint32_t hash = 5381;
    for (const char* c = name; *c != '\0'; c++)
    {
        hash = hash * 33 + (uint8_t)*c;
    }
    return hash != 0 ? hash : 1;
}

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

static void end_request(void)
{
    cancel_timer(&retry_timer);
    cancel_timer(&timeout_timer);
    if (incoming != NULL)
    {
        gbitmap_destroy(incoming);
        incoming = NULL;
    }
    pending = NULL;
}

static void resolve(const IconState state)
{
    IconSlot* slot = pending;
    if (slot->bitmap != NULL)
    {
        gbitmap_destroy(slot->bitmap);
    }
    slot->bitmap = NULL;
    if (state == IconReady)
    {
        slot->bitmap = incoming;
        incoming = NULL;
    }
    end_request();
    slot->state = state;
    slot->resolved_at = time(NULL);
    if (listener != NULL)
    {
        listener();
    }
}

/** The phone never answered: a refreshed icon is kept and asked again later, a new one counts as failed. */
static void give_up(void)
{
    if (pending->state != IconReady)
    {
        resolve(IconFailed);
        return;
    }
    pending->resolved_at = time(NULL);
    end_request();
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

/** An empty slot, else the least recently used one. */
static IconSlot* victim(void)
{
    IconSlot* oldest = &slots[0];
    for (int i = 0; i < APP_ICON_SLOTS; i++)
    {
        if (slots[i].state == IconEmpty)
        {
            return &slots[i];
        }
        if (slots[i].last_used < oldest->last_used)
        {
            oldest = &slots[i];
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
    if (item == NULL || item->app_name[0] == '\0')
    {
        return NULL;
    }
    const uint32_t key = hash_app_name(item->app_name);
    IconSlot* slot = find(key);
    if (slot != NULL)
    {
        slot->last_used = ++use_clock;
        const time_t age = time(NULL) - slot->resolved_at;
        const bool ready = slot->state == IconReady;
        if (slot->state == IconPending || pending != NULL ||
            age < (ready ? APP_ICON_REFRESH_AFTER_S : APP_ICON_RETRY_AFTER_S))
        {
            return slot->bitmap;
        }
        if (ready)
        {
            start_request(slot, item->bucket_id);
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

void app_icon_receive(const uint8_t* data, const size_t length)
{
    if (length < 4 || pending == NULL || data[0] != pending_bucket)
    {
        return;
    }
    switch (image_chunk_receive(&incoming, data, length, GSize(APP_ICON_SIZE, APP_ICON_SIZE)))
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
    if (slot->state == IconPending)
    {
        empty_slot(slot);
    }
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
}
