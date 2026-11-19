// Ported from PebbleOS applib/ui/menu_text_scroll.c (SPDX-License-Identifier: Apache-2.0, Scott Anderson).
#pragma once

#include <stdint.h>

#define TEXT_SCROLL_FRAME_MS 33
#define TEXT_SCROLL_PIXELS_PER_SECOND 60
#define TEXT_SCROLL_PAUSE_MS 800
// Stop redrawing once the highlighted row has not drawn for this long; generous, so a slow render can't end it.
#define TEXT_SCROLL_STALL_MS 300

/** How far overflowing text is shifted left after elapsed_ms: wait, scroll to the end, wait, then start over. */
static inline int16_t text_scroll_offset(const uint32_t elapsed_ms, const int16_t overflow)
{
    const uint32_t scroll_ms = (uint32_t)overflow * 1000 / TEXT_SCROLL_PIXELS_PER_SECOND;
    const uint32_t t = elapsed_ms % (TEXT_SCROLL_PAUSE_MS + scroll_ms + TEXT_SCROLL_PAUSE_MS);
    if (t < TEXT_SCROLL_PAUSE_MS)
    {
        return 0;
    }
    const uint32_t offset = (t - TEXT_SCROLL_PAUSE_MS) * TEXT_SCROLL_PIXELS_PER_SECOND / 1000;
    return offset < (uint32_t)overflow ? (int16_t)offset : overflow;
}
