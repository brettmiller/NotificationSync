// A watch-side dismiss hides its bucket; the phone may reuse that bucket for the next notification.
#include <assert.h>
#include <stdio.h>
#include "../src/connection/notification_details_fetcher.c"
#include "../src/ui/window_notification/notification_store.c"

bool is_currently_sending_data;
bool is_phone_connected = true;
bool bucket_sync_is_currently_syncing;
bool bucket_sync_last_sync_failed;
bool close_after_sync;
static AppTimer fake_timer;
static void* fake_context;
static BucketList fake_buckets;
static uint8_t fake_data[24];
AppTimer* app_timer_register(uint32_t delay, void (*cb)(void*), void* context)
{ (void)delay; fake_timer.callback = cb; fake_context = context; return &fake_timer; }
void app_timer_cancel(AppTimer* value) { (void)value; }
int persist_read_data(uint32_t key, void* dst, size_t size) { (void)key; memset(dst,0,size); return -1; }
int persist_write_data(uint32_t key, const void* src, size_t size) { (void)key; (void)src; return size; }
int persist_delete(uint32_t key) { (void)key; return 0; }
bool persist_exists(uint32_t key) { (void)key; return false; }
bool send_notification_opened(uint8_t bucket, bool prefetch) { (void)bucket; (void)prefetch; return true; }
bool send_mark_read(uint8_t bucket, void (*cb)(bool)) { (void)bucket; (void)cb; return true; }
void bluetooth_register_sending_finish(void (*cb)(bool)) { (void)cb; }
BucketList* bucket_sync_get_bucket_list(void) { return &fake_buckets; }
uint8_t bucket_sync_get_bucket_size(uint8_t id) { (void)id; return sizeof(fake_data); }
bool bucket_sync_load_bucket_limited(uint8_t id,uint8_t*dst,uint8_t max)
{ (void)id; memcpy(dst,fake_data,max<sizeof(fake_data)?max:sizeof(fake_data)); return true; }
void bucket_sync_set_bucket_list_change_callback(void(*cb)(void)) { (void)cb; }
void bucket_sync_set_bucket_data_change_callback(void(*cb)(BucketMetadata,void*),void*context) { (void)cb;(void)context; }
void bucket_sync_register_bucket_deleted_callback(void(*cb)(uint8_t)) { (void)cb; }
bool bucket_sync_is_bucket_awaited(uint8_t id) { (void)id; return false; }
void bucket_sync_set_progress_callback(void(*cb)(void)) { (void)cb; }
void timing_mark(TimingMark mark) { (void)mark; }

// The phone writes this bucket: receive time (big endian), header bytes, app name, title, summary.
static void phone_writes_app(const uint8_t bucket, const uint32_t receive_time, const char* app)
{
    memset(fake_data, 0, sizeof(fake_data));
    fake_data[0] = receive_time >> 24; fake_data[1] = receive_time >> 16;
    fake_data[2] = receive_time >> 8; fake_data[3] = receive_time;
    const size_t app_size = strlen(app) + 1;
    memcpy(&fake_data[10], app, app_size);
    memcpy(&fake_data[10 + app_size], "t", 2);
    fake_buckets.count = 1;
    fake_buckets.data[0] = (BucketMetadata){.id = bucket, .flags = 0x01};
    on_bucket_data_changed(fake_buckets.data[0], NULL);
    on_bucket_list_changed();
}

static void phone_writes(const uint8_t bucket, const uint32_t receive_time)
{
    phone_writes_app(bucket, receive_time, "app");
}

static void reset(void)
{
    memset(hidden_buckets, 0, sizeof(hidden_buckets));
    live = true;
    phone_writes(7, 1000);
    assert(notification_store_index_of(7) == 0);
}

int main(void)
{
    // Dismissed on the watch: hidden until the phone answers, also when the same data is sent again.
    reset();
    notification_store_hide(7);
    assert(notification_store_index_of(7) < 0);
    phone_writes(7, 1000);
    assert(notification_store_index_of(7) < 0);

    // The phone reused the bucket for a new notification: it shows right away.
    reset();
    notification_store_hide(7);
    phone_writes(7, 2000);
    assert(notification_store_index_of(7) == 0);

    // Same time but another app is a new notification too.
    reset();
    notification_store_hide(7);
    phone_writes_app(7, 1000, "chat");
    assert(notification_store_index_of(7) == 0);

    // The phone deleted the dismissed one: anything later in that bucket is new, even with the same time.
    reset();
    notification_store_hide(7);
    on_bucket_deleted(7);
    for (uint8_t i = 0; i < HIDDEN_SLOTS; i++)
    {
        assert(hidden_buckets[i] != 7);
    }
    phone_writes(7, 1000);
    assert(notification_store_index_of(7) == 0);

    // A hide that runs out rebuilds the list by itself.
    reset();
    notification_store_hide(7);
    fake_timer.callback(fake_context);
    assert(notification_store_index_of(7) < 0);
    for (uint8_t i = 0; i < HIDDEN_SLOTS; i++)
    {
        hidden_until[i] = time(NULL);
    }
    fake_timer.callback(fake_context);
    assert(notification_store_index_of(7) == 0);

    puts("Hidden slot tests passed");
    return 0;
}
