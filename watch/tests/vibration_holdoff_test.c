// Exercise the actual watch buzz holdoff on the host, with only Pebble OS calls stubbed.
#include <assert.h>
#include <stdio.h>
#include "../src/ui/window_notification/idle_handler.c"

AppLaunchReason launch_reason(void) { return APP_LAUNCH_USER; }
AppTimer* app_timer_register(uint32_t delay, void (*cb)(void*), void* context)
{ (void)delay; (void)cb; (void)context; return NULL; }
void app_timer_cancel(AppTimer* value) { (void)value; }
bool bucket_sync_load_bucket_limited(uint8_t id, uint8_t* dst, uint8_t max) { (void)id; (void)dst; (void)max; return false; }
void vibes_enqueue_custom_pattern(VibePattern pattern) { (void)pattern; }
bool notification_store_any_wants_periodic_vibration(void) { return false; }
const NotificationItem* notification_store_item_by_bucket(uint8_t bucket_id) { (void)bucket_id; return NULL; }
uint8_t window_notification_ui_unacknowledged_alert(void) { return 0; }
void send_close_me() {}
static bool fake_quiet_time;
bool quiet_time_is_active(void) { return fake_quiet_time; }
static bool fake_plugged;
BatteryChargeState battery_state_service_peek(void) { return (BatteryChargeState){.is_plugged = fake_plugged}; }
// Like the real time_ms, the return value is only the milliseconds part.
static time_t fake_seconds;
static uint16_t fake_ms;
uint16_t time_ms(time_t* seconds, uint16_t* ms) { if (seconds) *seconds = fake_seconds; *ms = fake_ms; return fake_ms; }

int main(void)
{
    fake_seconds = 1700000000;
    fake_ms = 500;
    assert(notification_vibration_allowed());
    fake_seconds += 1;
    assert(!notification_vibration_allowed()); // within the 3 s buzz holdoff
    fake_seconds += 3;
    assert(notification_vibration_allowed());

    fake_seconds += 10;
    fake_quiet_time = true;
    assert(!notification_vibration_allowed());
    fake_quiet_time = false;
    fake_plugged = true;
    assert(!notification_vibration_allowed());
    fake_plugged = false;
    assert(notification_vibration_allowed());

    puts("Vibration holdoff regressions passed: 3 s holdoff, Quiet Time and charging.");
    return 0;
}
