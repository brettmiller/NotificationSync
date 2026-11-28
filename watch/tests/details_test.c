// Exercise the actual watch fetcher/store on the host, with only Pebble OS calls stubbed.
#include <assert.h>
#include <stdio.h>
#include "../src/connection/notification_details_fetcher.c"
#include "../src/ui/window_notification/notification_store.c"
#include "../src/ui/window_notification/text_scroll.h"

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
static uint8_t fake_bucket[256];
static uint8_t fake_bucket_size;
uint8_t bucket_sync_get_bucket_size(uint8_t id) { (void)id; return fake_bucket_size; }
bool bucket_sync_load_bucket_limited(uint8_t id,uint8_t*dst,uint8_t max)
{ (void)id; if (fake_bucket_size==0 || fake_bucket_size>max) return false; memcpy(dst,fake_bucket,fake_bucket_size); return true; }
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
// Bucket of a notification: 10 fixed bytes, the package hash when byte 8 has 0x80, then app name, title, summary.
static NotificationItem parse(const uint8_t* bucket, uint8_t size)
{
    memcpy(fake_bucket, bucket, size);
    fake_bucket_size = size;
    NotificationItem item;
    parse_item((BucketMetadata){.id = 2, .flags = SUMMARY_COMPLETE_FLAG}, &item);
    fake_bucket_size = 0;
    return item;
}

static void test_package_hash(void)
{
    const uint8_t with_hash[] = {0,0,0,1, 0,0,0,0, 0x80 | 0x01, 0, 0xf6,0xa5, 'Y','N','A','B',0, 'T',0, 'B','o','d','y'};
    NotificationItem item = parse(with_hash, sizeof(with_hash));
    assert(item.loaded);
    assert(item.group == GROUP_CONVERSATIONS);
    assert(item.app_key == (0x10000u | 0xf6a5));
    assert(strcmp(item.app_name, "YNAB") == 0 && strcmp(item.title, "T") == 0 && strcmp(item.summary, "Body") == 0);

    // An older phone's bucket: no hash, so the app name keys the icon. Same app name, same key.
    const uint8_t without_hash[] = {0,0,0,1, 0,0,0,0, 0x01, 0, 'Y','N','A','B',0, 'T',0, 'B','o','d','y'};
    item = parse(without_hash, sizeof(without_hash));
    assert(item.loaded);
    assert(item.group == GROUP_CONVERSATIONS);
    assert(strcmp(item.app_name, "YNAB") == 0 && strcmp(item.title, "T") == 0 && strcmp(item.summary, "Body") == 0);
    const uint32_t name_key = item.app_key;
    assert(name_key != 0 && name_key != (0x10000u | 0xf6a5));
    assert(parse(without_hash, sizeof(without_hash)).app_key == name_key);

    const uint8_t nameless[] = {0,0,0,1, 0,0,0,0, 0, 0, 0, 'T',0, 'B'};
    item = parse(nameless, sizeof(nameless));
    assert(item.loaded && item.app_key == 0);

    // The flag with the hash cut off is not read past the end.
    const uint8_t cut[] = {0,0,0,1, 0,0,0,0, 0x80, 0, 0xf6};
    assert(!parse(cut, sizeof(cut)).loaded);
}

int main(void)
{
    test_package_hash();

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

    // Two stacks of two notifications each.
    item_count=4;
    for (uint8_t i=0;i<4;i++) items[i]=(NotificationItem){.bucket_id=2+i,.loaded=true,.stack_id=5+i/2};
    notification_store_set_grouping(false,true,false,false);
    assert(notification_store_row_count()==2); // stacks start closed
    notification_store_set_grouping(false,true,false,true);
    assert(notification_store_row_count()==6); // start with stacks open
    assert(notification_store_row(0)->kind==ROW_STACK && notification_store_row(0)->expanded);
    notification_store_toggle_row(0);
    assert(notification_store_row_count()==4 && !notification_store_row(0)->expanded);
    rebuild_layout();
    assert(notification_store_row_count()==4); // a closed stack stays closed
    notification_store_toggle_row(0);
    assert(notification_store_row_count()==6);
    // Slots held by stacks that are gone make room for new ones instead of reopening a closed one.
    for (uint8_t i=0;i<MAX_TOGGLED_STACKS;i++) toggled_stacks[i]=100+i;
    notification_store_toggle_row(0);
    notification_store_toggle_row(1);
    assert(notification_store_row_count()==2);
    notification_store_set_grouping(false,true,false,false);
    assert(notification_store_row_count()==2);

    // 60 px overflow: 800 ms pause, 1000 ms scroll at 60 px/s, 800 ms pause, then start over.
    assert(text_scroll_offset(799, 60)==0);
    assert(text_scroll_offset(1300, 60)==30);
    assert(text_scroll_offset(2000, 60)==60);
    assert(text_scroll_offset(2599, 60)==60);
    assert(text_scroll_offset(2600, 60)==0);

    // A cut-short summary with no word break keeps its text instead of trimming to nothing
    static const uint8_t no_spaces[]={0,0,0,0,0,0,0,0,0,0,'A',0,'T',0,'h','t','t','p','s',':','/','/','x','.','.','.'};
    memcpy(fake_bucket,no_spaces,sizeof(no_spaces));
    fake_bucket_size=sizeof(no_spaces);
    NotificationItem trimmed;
    parse_item((BucketMetadata){.id=3,.flags=0},&trimmed);
    assert(strcmp(trimmed.summary,"https://x")==0);
    static const uint8_t with_space[]={0,0,0,0,0,0,0,0,0,0,'A',0,'T',0,'a','b',' ','c','d','.','.','.'};
    memcpy(fake_bucket,with_space,sizeof(with_space));
    fake_bucket_size=sizeof(with_space);
    parse_item((BucketMetadata){.id=3,.flags=0},&trimmed);
    assert(strcmp(trimmed.summary,"ab")==0);
    fake_bucket_size=0;
    puts("Watch regressions passed: failed preview, complete/duplicate/missing chunks, read delivery, dismiss and submenu flags, action titles, open stacks, text scroll, summary trim.");
}
