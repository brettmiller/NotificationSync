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
