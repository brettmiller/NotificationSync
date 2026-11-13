// Exercise the wrap-around rule shared by the notification list and the Basalt action menu.
#include <assert.h>
#include <stdio.h>
#include "../src/ui/window_notification/wrap_navigation.c"

// A grouped list: section header, three notifications, then a closed "Silent" section header.
static bool is_notification(const int16_t row)
{
    return row >= 1 && row <= 3;
}

static bool never(const int16_t row)
{
    (void)row;
    return false;
}

int main(void)
{
    wrap_navigation_set_enabled(false);
    assert(wrap_navigation_target(4, 5, false, NULL) == -1); // off: down on the last row steps normally

    wrap_navigation_set_enabled(true);
    assert(wrap_navigation_target(4, 5, false, NULL) == 0); // down on the last row goes to the first
    assert(wrap_navigation_target(0, 5, true, NULL) == 4);  // up on the first row goes to the last
    assert(wrap_navigation_target(2, 5, false, NULL) == -1); // middle rows step normally
    assert(wrap_navigation_target(2, 5, true, NULL) == -1);
    assert(wrap_navigation_target(0, 5, false, NULL) == -1); // down from the first row is a normal step
    assert(wrap_navigation_target(4, 5, true, NULL) == -1);  // up from the last row is a normal step
    assert(wrap_navigation_target(0, 1, true, NULL) == -1);  // a single row has nowhere to wrap to
    assert(wrap_navigation_target(0, 1, false, NULL) == -1);
    assert(wrap_navigation_target(0, 0, false, NULL) == -1); // empty list

    // Wrapping lands on a notification, not on a section header.
    assert(wrap_navigation_target(4, 5, false, is_notification) == 1); // down from the last header: first notification
    assert(wrap_navigation_target(0, 5, true, is_notification) == 3);  // up from the top header: last notification
    // With no notification to land on, the plain end row is still used.
    assert(wrap_navigation_target(4, 5, false, never) == 0);

    puts("Wrap regressions passed: list and action menu ends, headers skipped.");
    return 0;
}
