// Exercise the wrap-around rule and row scrolling shared by the notification list and the action menu.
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

static bool fake_repeating;
static int16_t fake_selected;
static int16_t jumped_to;
static int8_t stepped;
bool click_recognizer_is_repeating(ClickRecognizerRef recognizer) { (void)recognizer; return fake_repeating; }
MenuIndex menu_layer_get_selected_index(const MenuLayer* layer) { (void)layer; return MenuIndex(0, fake_selected); }
void menu_layer_set_selected_index(MenuLayer* layer, MenuIndex index, MenuRowAlign align, bool animated)
{ (void)layer; (void)align; (void)animated; jumped_to = index.row; }
void menu_layer_set_selected_next(MenuLayer* layer, bool up, MenuRowAlign align, bool animated)
{ (void)layer; (void)align; (void)animated; stepped = up ? -1 : 1; }

static void click(const bool repeating, const int16_t selected, const bool up)
{
    fake_repeating = repeating;
    fake_selected = selected;
    jumped_to = -1;
    stepped = 0;
    wrap_navigation_step(NULL, NULL, up, 5, NULL);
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

    // Action menu scrolling: rows have different heights (long titles wrap onto more lines).
    assert(wrap_navigation_scroll_to_show(0, 28, 28, 140) == 0);     // already fully visible: stay put
    assert(wrap_navigation_scroll_to_show(0, 120, 56, 140) == 36);   // cut off at the bottom: just enough down
    assert(wrap_navigation_scroll_to_show(100, 56, 84, 140) == 56);  // cut off at the top: its top to the top
    assert(wrap_navigation_scroll_to_show(100, 100, 40, 140) == 100); // exactly at the top edge
    assert(wrap_navigation_scroll_to_show(60, 160, 40, 140) == 60);  // exactly at the bottom edge
    assert(wrap_navigation_scroll_to_show(0, 50, 200, 140) == 50);   // taller than the screen: start at its top
    assert(wrap_navigation_scroll_to_show(300, 0, 28, 140) == 0);    // wrapping from the last row to the first

    click(false, 4, false);
    assert(jumped_to == 0 && stepped == 0); // a press past the end wraps
    click(true, 4, false);
    assert(jumped_to == -1 && stepped == 1); // holding the button stops at the end
    click(false, 2, true);
    assert(jumped_to == -1 && stepped == -1); // middle rows step normally

    puts("Wrap regressions passed: list and action menu ends, headers skipped, selected row kept in view, held buttons.");
    return 0;
}
