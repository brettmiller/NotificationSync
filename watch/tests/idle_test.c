// Exercise the actual watch auto-close timer choice on the host, with only Pebble OS calls stubbed.
#include <assert.h>
#include <stdio.h>
#include "../src/ui/window_notification/idle_handler.c"

static AppLaunchReason fake_launch_reason;
static uint8_t fake_settings[16];
static uint8_t fake_settings_size;
static AppTimer fake_timer;
static bool timer_running;
static uint32_t timer_delay;

AppLaunchReason launch_reason(void) { return fake_launch_reason; }
AppTimer* app_timer_register(uint32_t delay, void (*cb)(void*), void* context)
{ (void)context; fake_timer.callback = cb; timer_running = true; timer_delay = delay; return &fake_timer; }
void app_timer_cancel(AppTimer* value) { (void)value; timer_running = false; }
bool bucket_sync_load_bucket_limited(uint8_t id, uint8_t* dst, uint8_t max)
{
    assert(id == 1);
    if (fake_settings_size == 0) return false;
    memcpy(dst, fake_settings, fake_settings_size < max ? fake_settings_size : max);
    return true;
}
void vibes_enqueue_custom_pattern(VibePattern pattern) { (void)pattern; }
bool notification_store_any_wants_periodic_vibration(void) { return false; }
const NotificationItem* notification_store_item_by_bucket(uint8_t bucket_id) { (void)bucket_id; return NULL; }
uint8_t window_notification_ui_unacknowledged_alert(void) { return 0; }
void send_close_me() {}
static bool fake_quiet_time;
bool quiet_time_is_active(void) { return fake_quiet_time; }
BatteryChargeState battery_state_service_peek(void) { return (BatteryChargeState){0}; }
static time_t fake_seconds;
static uint16_t fake_ms;
uint16_t time_ms(time_t* seconds, uint16_t* ms) { if (seconds) *seconds = fake_seconds; *ms = fake_ms; return fake_ms; }

// Settings bucket as the phone sends it (WatchSyncerImpl.syncPreferences).
static void phone_sends(uint16_t popup_seconds, uint16_t manual_seconds, bool includes_manual)
{
    memset(fake_settings, 0, sizeof(fake_settings));
    fake_settings[CONFIG_AUTO_CLOSE_SECONDS_INDEX] = popup_seconds >> 8;
    fake_settings[CONFIG_AUTO_CLOSE_SECONDS_INDEX + 1] = popup_seconds & 0xff;
    fake_settings[CONFIG_AUTO_CLOSE_MANUAL_SECONDS_INDEX] = manual_seconds >> 8;
    fake_settings[CONFIG_AUTO_CLOSE_MANUAL_SECONDS_INDEX + 1] = manual_seconds & 0xff;
    // Phone builds from before this setting send everything up to it, and nothing more.
    fake_settings_size = includes_manual ? CONFIG_AUTO_CLOSE_MANUAL_SECONDS_INDEX + 2 : CONFIG_AUTO_CLOSE_MANUAL_SECONDS_INDEX;
}

static void open_app(AppLaunchReason reason)
{
    fake_launch_reason = reason;
    timer_running = false;
    timer_delay = 0;
    idle_handler_register_timers();
}

int main(void)
{
    phone_sends(600, 300, true);
    open_app(APP_LAUNCH_PHONE);
    assert(timer_running && timer_delay == 600 * 1000); // pop-up keeps its own timeout

    open_app(APP_LAUNCH_USER);
    assert(timer_running && timer_delay == 300 * 1000); // opened manually uses the manual timeout

    phone_sends(600, 0, true);
    open_app(APP_LAUNCH_USER);
    assert(!timer_running); // 0 = never auto-close when opened manually

    phone_sends(600, 0, false);
    open_app(APP_LAUNCH_USER);
    assert(!timer_running); // older phone app without the setting: off

    phone_sends(0, 300, true);
    open_app(APP_LAUNCH_PHONE);
    assert(!timer_running); // pop-up auto-close off is unaffected by the manual setting

    phone_sends(600, 300, true);
    fake_quiet_time = true;
    open_app(APP_LAUNCH_PHONE);
    assert(!timer_running); // Quiet Time keeps pop-ups up, like PebbleOS
    open_app(APP_LAUNCH_USER);
    assert(timer_running && timer_delay == 300 * 1000); // a manual open still auto-closes
    fake_quiet_time = false;

    fake_seconds = 1700000000;
    fake_ms = 500;
    assert(notification_vibration_allowed());
    fake_seconds += 1;
    assert(!notification_vibration_allowed()); // within the 3 s buzz holdoff
    fake_seconds += 3;
    assert(notification_vibration_allowed());

    puts("Idle regressions passed: auto-close by launch reason and Quiet Time, buzz holdoff.");
    return 0;
}
