#pragma once
#include <pebble.h>

// Watches without touch get the touch API as do-nothing macros; code only touch can reach is left out there.
// Flint's SDK has the real touch API but the watch has no touchscreen, and it is the tightest on heap.
#if defined(touch_service_is_enabled) || defined(PBL_PLATFORM_FLINT)
#define HAS_TOUCH 0
#else
#define HAS_TOUCH 1
#endif

/**
 * Turns the raw touch stream into the few gestures the notification UI needs:
 * a tap, a long press, a vertical drag (with release velocity for momentum), a "back" swipe to the right and a swipe up
 * that starts on the bottom edge of the screen.
 *
 * Positive dy / velocity means the finger moved down the screen.
 */
typedef struct
{
    void (*touch_down)(void* context);
    void (*tap)(GPoint point, void* context);
    /** Finger held still for TOUCH_LONG_PRESS_MS; no tap follows on lift. */
    void (*long_press)(GPoint point, void* context);
    void (*drag_moved)(int16_t dy, void* context);
    void (*drag_ended)(int16_t dy, int32_t velocity, void* context);
    void (*swipe_back)(void* context);
    /** Right-to-left swipe: PebbleOS uses it as SELECT (open the actions). */
    void (*swipe_select)(void* context);
    void (*edge_swipe_up)(void* context);
} TouchGestureHandlers;

typedef struct
{
    uint8_t state;
    GPoint start;
    GPoint last;
    uint32_t start_ms;
    uint32_t sample_ms[4];
    int16_t sample_y[4];
    uint8_t sample_count;
#if HAS_TOUCH
    AppTimer* long_press_timer;
    const TouchGestureHandlers* handlers;
    void* context;
#endif
} TouchGesture;

/** Same as a button long click (PebbleOS's default 500 ms). */
#define TOUCH_LONG_PRESS_MS 500

/** Height of the strip at the bottom of the screen where an upward swipe means "next notification". */
#define TOUCH_EDGE_ZONE 26

void touch_gesture_feed(TouchGesture* gesture, const TouchEvent* event, const TouchGestureHandlers* handlers,
                        void* context);
void touch_gesture_reset(TouchGesture* gesture);
