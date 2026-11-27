// Exercise the actual watch fetcher/store on the host, with only Pebble OS calls stubbed.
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
static void (*read_callback)(bool);
static BucketList fake_buckets;
AppTimer* app_timer_register(uint32_t delay, void (*cb)(void*), void* context)
{ (void)delay; (void)context; fake_timer.callback = cb; return &fake_timer; }
void app_timer_cancel(AppTimer* value) { (void)value; }
int persist_read_data(uint32_t key, void* dst, size_t size) { (void)key; memset(dst,0,size); return -1; }
int persist_write_data(uint32_t key, const void* src, size_t size) { (void)key; (void)src; return size; }
int persist_delete(uint32_t key) { (void)key; return 0; }
bool persist_exists(uint32_t key) { (void)key; return false; }
bool send_notification_opened(uint8_t bucket, bool prefetch) { (void)bucket; (void)prefetch; return true; }
bool send_mark_read(uint8_t bucket, void (*cb)(bool)) { (void)bucket; read_callback=cb; return true; }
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

static void reset_fixture(void)
{
    notification_details_fetcher_reset();
    reset_staging();
    mark_read_count=0; mark_read_in_flight=false;
    for (int i=0;i<DETAILS_CACHE_SLOTS;i++) clear_details(&details_cache[i]);
    item_count=1;
    items[0]=(NotificationItem){.bucket_id=2,.loaded=true,.summary_complete=false};
    strcpy(items[0].summary,"preview");
}
int main(void)
{
    reset_fixture();
    notification_details_fetcher_fetch(2);
    on_timer(NULL); on_timer(NULL); on_timer(NULL);
    assert(notification_store_is_partial(2));
    assert(!items[0].summary_complete);
    notification_details_fetcher_fetch(2);
    assert(has_in_flight); // timeout did not make the preview permanent

    const uint8_t first[]={2,3,0,0,0,'a','b'};
    const uint8_t middle[]={2,1,3,'c','d'};
    const uint8_t last[]={2,2,3,'e','f'};
    notification_details_fetcher_on_text_received_v2(first,sizeof(first));
    notification_details_fetcher_on_text_continuation_received(middle,sizeof(middle));
    notification_details_fetcher_on_text_continuation_received(middle,sizeof(middle)); // duplicate ACK retry
    assert(notification_store_details(2)==NULL);
    notification_details_fetcher_on_text_continuation_received(last,sizeof(last));
    assert(strcmp(notification_store_body(2),"abcdef")==0);
    assert(!notification_store_is_partial(2));

    reset_fixture();
    notification_details_fetcher_fetch(2);
    notification_details_fetcher_on_text_received_v2(first,sizeof(first));
    notification_details_fetcher_on_text_continuation_received(last,sizeof(last)); // missing middle
    assert(notification_store_details(2)==NULL);
    assert(notification_store_is_partial(2));

    reset_fixture();
    notification_details_fetcher_fetch(2);
    uint8_t long_first[3005] = {2,3,0,0,0};
    uint8_t long_middle[3003] = {2,1,3};
    uint8_t long_last[1003] = {2,2,3};
    memset(long_first+5,'a',3000);
    memset(long_middle+3,'b',3000);
    memset(long_last+3,'c',1000);
    notification_details_fetcher_on_text_received_v2(long_first,sizeof(long_first));
    notification_details_fetcher_on_text_continuation_received(long_middle,sizeof(long_middle));
    assert(notification_store_details(2)==NULL);
    notification_details_fetcher_on_text_continuation_received(long_last,sizeof(long_last));
    assert(strlen(notification_store_body(2))==7000);
    assert(notification_store_body(2)[2999]=='a');
    assert(notification_store_body(2)[3000]=='b');
    assert(notification_store_body(2)[6000]=='c');
    assert(!notification_store_is_partial(2));

    reset_fixture();
    notification_details_fetcher_mark_read(2);
    assert(mark_read_count==1);
    read_callback(false);
    assert(mark_read_count==1); // failed delivery retains read update
    on_timer(NULL);
    read_callback(true);
    assert(mark_read_count==0);
    // Top bit of an action id marks a dismiss-type action, the next one an action that opens a submenu; both are
    // stored as flags, the id without them.
    const uint8_t flagged[]={4, 0x80,'D',0, 0x81,'W',0, 0x02,'R',0, 0x43,'S',0, 0,0};
    Action parsed[MAX_NOTIFICATION_ACTIONS];
    uint8_t parsed_count=0;
    assert(parse_actions_and_icon(flagged,sizeof(flagged),0,parsed,&parsed_count)==sizeof(flagged));
    assert(parsed_count==4);
    assert(parsed[0].id==0 && parsed[0].dismisses && !parsed[0].opens_menu);
    assert(parsed[1].id==1 && parsed[1].dismisses);
    assert(parsed[2].id==2 && !parsed[2].dismisses && !parsed[2].opens_menu);
    assert(parsed[3].id==3 && !parsed[3].dismisses && parsed[3].opens_menu);

    // Action titles: 40 bytes arrive whole; a longer one is cut at a character boundary and ends in "...".
    reset_fixture();
    uint8_t titled[64] = {2, 1, 7};
    memset(titled + 3, 'a', 40);
    titled[46] = 'x'; // body, after the title's terminator and the two icon length bytes
    notification_details_fetcher_on_text_received(titled, 47);
    assert(notification_store_details(2)->num_actions == 1);
    assert(notification_store_details(2)->actions[0].id == 7);
    assert(strlen(notification_store_details(2)->actions[0].text) == 40);

    Action cut;
    char too_long[MAX_NOTIFICATION_ACTION_TEXT + 8];
    memset(too_long, 'b', sizeof(too_long));
    // A two-byte character straddling the cut is dropped whole.
    too_long[MAX_NOTIFICATION_ACTION_TEXT - 5] = (char)0xC3;
    too_long[MAX_NOTIFICATION_ACTION_TEXT - 4] = (char)0xA9;
    action_set_text(&cut, (const uint8_t*)too_long, sizeof(too_long));
    assert(strlen(cut.text) == MAX_NOTIFICATION_ACTION_TEXT - 2);
    assert(strcmp(cut.text + MAX_NOTIFICATION_ACTION_TEXT - 5, "...") == 0);
    assert(cut.text[MAX_NOTIFICATION_ACTION_TEXT - 6] == 'b');
    puts("Watch regressions passed: failed preview, complete/duplicate/missing chunks, read delivery, dismiss and submenu flags, action titles.");
}
