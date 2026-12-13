// A finger held still opens the long press, without a tap on lift; moving or lifting early cancels it.
#include <assert.h>
#include <stdio.h>
#include "../src/ui/window_notification/touch_gesture.c"

static uint32_t clock_ms;
uint16_t time_ms(time_t* seconds, uint16_t* millis)
{
    *seconds = clock_ms / 1000;
    *millis = clock_ms % 1000;
    return *millis;
}

static AppTimer timer;
static void* timer_context;
static bool timer_armed;
AppTimer* app_timer_register(uint32_t delay, void (*cb)(void*), void* context)
{
    assert(delay == TOUCH_LONG_PRESS_MS);
    timer.callback = cb;
    timer_context = context;
    timer_armed = true;
    return &timer;
}
void app_timer_cancel(AppTimer* value)
{
    assert(value == &timer);
    timer_armed = false;
}

static int taps;
static int long_presses;
static void on_tap(GPoint point, void* context) { (void)point; (void)context; taps++; }
static void on_long_press(GPoint point, void* context)
{
    assert(point.x == 50 && point.y == 60);
    assert(context == &long_presses);
    long_presses++;
}
static const TouchGestureHandlers handlers = {.tap = on_tap, .long_press = on_long_press};
static TouchGesture gesture;

static void feed(const TouchEventType type, const int16_t x, const int16_t y)
{
    const TouchEvent event = {.type = type, .x = x, .y = y};
    touch_gesture_feed(&gesture, &event, &handlers, &long_presses);
}

static void fire(void)
{
    assert(timer_armed);
    timer_armed = false;
    timer.callback(timer_context);
}

int main(void)
{
    // Held: long press, and lifting afterwards is no tap.
    feed(TouchEvent_Touchdown, 50, 60);
    clock_ms += TOUCH_LONG_PRESS_MS;
    fire();
    feed(TouchEvent_PositionUpdate, 52, 61);
    feed(TouchEvent_Liftoff, 52, 61);
    assert(long_presses == 1 && taps == 0);

    // A quick tap: the timer is cancelled on lift.
    feed(TouchEvent_Touchdown, 50, 60);
    clock_ms += 100;
    feed(TouchEvent_Liftoff, 50, 60);
    assert(!timer_armed && taps == 1 && long_presses == 1);

    // A drag cancels it.
    feed(TouchEvent_Touchdown, 50, 60);
    feed(TouchEvent_PositionUpdate, 50, 80);
    assert(!timer_armed);
    feed(TouchEvent_Liftoff, 50, 80);
    assert(long_presses == 1);

    // A reset (e.g. the window closing) cancels a pending one.
    feed(TouchEvent_Touchdown, 50, 60);
    touch_gesture_reset(&gesture);
    assert(!timer_armed);

    puts("Touch gesture tests passed");
    return 0;
}
