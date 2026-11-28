#include "wrap_navigation.h"
#include <stddef.h>

static bool wrap_enabled;

void wrap_navigation_set_enabled(const bool enabled)
{
    wrap_enabled = enabled;
}

int16_t wrap_navigation_target(const int16_t selected, const int16_t count, const bool up,
                               const WrapLandable landable)
{
    if (!wrap_enabled || count < 2)
    {
        return -1;
    }

    int16_t end;
    if (up && selected == 0)
    {
        end = count - 1;
    }
    else if (!up && selected == count - 1)
    {
        end = 0;
    }
    else
    {
        return -1;
    }

    if (landable == NULL)
    {
        return end;
    }
    // Walk in from the far end to the nearest row the selection may land on.
    const int16_t step = up ? -1 : 1;
    for (int16_t row = end; row >= 0 && row < count; row += step)
    {
        if (landable(row))
        {
            return row;
        }
    }
    return end;
}

void wrap_navigation_step(MenuLayer* const menu_layer, const ClickRecognizerRef recognizer, const bool up,
                          const int16_t count, const WrapLandable landable)
{
    // Holding a button stops at the end instead of cycling, like PebbleOS's own wrap-around.
    const int16_t target = click_recognizer_is_repeating(recognizer)
                               ? -1
                               : wrap_navigation_target((int16_t)menu_layer_get_selected_index(menu_layer).row,
                                                        count, up, landable);
    if (target >= 0)
    {
        menu_layer_set_selected_index(menu_layer, MenuIndex(0, target), MenuRowAlignCenter, true);
        return;
    }
    menu_layer_set_selected_next(menu_layer, up, MenuRowAlignCenter, true);
}

int16_t wrap_navigation_scroll_to_show(const int16_t offset, const int16_t row_top, const int16_t row_height,
                                       const int16_t viewport)
{
    if (row_top < offset || row_height >= viewport)
    {
        return row_top;
    }
    if (row_top + row_height > offset + viewport)
    {
        return row_top + row_height - viewport;
    }
    return offset;
}
