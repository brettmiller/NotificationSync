// Section order of the watch list with "Newest section first" off and on.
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
static BucketList fake_buckets;
AppTimer* app_timer_register(uint32_t delay, void (*cb)(void*), void* context)
{ (void)delay; (void)context; fake_timer.callback = cb; return &fake_timer; }
void app_timer_cancel(AppTimer* value) { (void)value; }
int persist_read_data(uint32_t key, void* dst, size_t size) { (void)key; memset(dst,0,size); return -1; }
int persist_write_data(uint32_t key, const void* src, size_t size) { (void)key; (void)src; return size; }
int persist_delete(uint32_t key) { (void)key; return 0; }
bool persist_exists(uint32_t key) { (void)key; return false; }
bool send_notification_opened(uint8_t bucket, bool prefetch) { (void)bucket; (void)prefetch; return true; }
bool send_mark_read(uint8_t bucket, void (*cb)(bool)) { (void)bucket; (void)cb; return true; }
void bluetooth_register_sending_finish(void (*cb)(bool)) { (void)cb; }
BucketList* bucket_sync_get_bucket_list(void) { return &fake_buckets; }
uint8_t bucket_sync_get_bucket_size(uint8_t id) { (void)id; return 0; }
bool bucket_sync_load_bucket_limited(uint8_t id,uint8_t*dst,uint8_t max) { (void)id;(void)dst;(void)max;return false; }
void bucket_sync_set_bucket_list_change_callback(void(*cb)(void)) { (void)cb; }
void bucket_sync_set_bucket_data_change_callback(void(*cb)(BucketMetadata,void*),void*context) { (void)cb;(void)context; }
void bucket_sync_register_bucket_deleted_callback(void(*cb)(uint8_t)) { (void)cb; }
bool bucket_sync_is_bucket_awaited(uint8_t id) { (void)id; return false; }
void bucket_sync_set_progress_callback(void(*cb)(void)) { (void)cb; }
void timing_mark(TimingMark mark) { (void)mark; }

// One item per section in the phone's order; the receive times pick which one is newest.
static void load(const uint32_t conversation, const uint32_t alerting, const uint32_t silent)
{
    item_count = 3;
    items[0] = (NotificationItem){.bucket_id = 2, .loaded = true, .group = GROUP_CONVERSATIONS, .receive_time = conversation};
    items[1] = (NotificationItem){.bucket_id = 3, .loaded = true, .group = GROUP_NOTIFICATIONS, .receive_time = alerting};
    items[2] = (NotificationItem){.bucket_id = 4, .loaded = true, .group = GROUP_SILENT, .receive_time = silent};
    collapsed_groups = 0;
    rebuild_layout();
}

static void assert_groups(const uint8_t first, const uint8_t second, const uint8_t third)
{
    const uint8_t expected[] = {first, second, third};
    assert(row_count == 6);
    for (uint8_t section = 0; section < 3; section++)
    {
        const ListRow* header = &rows[section * 2];
        const ListRow* card = &rows[section * 2 + 1];
        assert(header->kind == ROW_HEADER && header->group == expected[section]);
        // Card order follows the list: the n-th item row is card n, from that section.
        assert(card->kind == ROW_ITEM && card->item == section);
        assert(notification_store_item(card->item)->group == expected[section]);
    }
}

int main(void)
{
    notification_store_set_grouping(true, false, false, false);
    load(10, 20, 5);
    assert_groups(GROUP_CONVERSATIONS, GROUP_NOTIFICATIONS, GROUP_SILENT);

    notification_store_set_grouping(true, false, true, false);
    assert_groups(GROUP_NOTIFICATIONS, GROUP_CONVERSATIONS, GROUP_SILENT);

    load(20, 10, 5);
    assert_groups(GROUP_CONVERSATIONS, GROUP_NOTIFICATIONS, GROUP_SILENT);

    // The newest being silent never moves Silent up; the newest non-silent one still decides the top.
    load(10, 20, 30);
    assert_groups(GROUP_NOTIFICATIONS, GROUP_CONVERSATIONS, GROUP_SILENT);
    load(20, 10, 30);
    assert_groups(GROUP_CONVERSATIONS, GROUP_NOTIFICATIONS, GROUP_SILENT);

    // A closed header shows unread when anything under it is; Silent counts its categories too.
    assert(!notification_store_group_unread(GROUP_SILENT));
    items[2].group = GROUP_PROMOTIONS;
    items[2].unread = true;
    assert(notification_store_group_unread(GROUP_SILENT));
    assert(notification_store_group_unread(GROUP_PROMOTIONS));
    assert(!notification_store_group_unread(GROUP_NEWS));
    assert(!notification_store_group_unread(GROUP_CONVERSATIONS));

    puts("Watch section order passed: fixed order, newest section first, Silent stays last.");
}
