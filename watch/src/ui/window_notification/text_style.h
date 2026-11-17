#pragma once
#include <stdbool.h>
#include <stdint.h>

// Text size from the phone's settings (bucket 1, byte 5). 0-3 match PebbleOS's PreferredContentSize.
#define TEXT_SIZE_SMALL 0
#define TEXT_SIZE_MEDIUM 1
#define TEXT_SIZE_LARGE 2
#define TEXT_SIZE_EXTRA_LARGE 3
#define TEXT_SIZE_MATCH_WATCH 4

/** PebbleOS's fonts (Gothic points) for one content size; bold only where PebbleOS uses bold. */
typedef struct
{
    // Card (notification_layout.c): sender/app line = Header (bold), message = Body, time = Footer on rect and
    // Caption on round. The top bar (clock, counter) uses Caption.
    uint8_t card_header_points;
    uint8_t card_body_points;
    bool card_body_bold;
    uint8_t card_footer_points;
    uint8_t top_bar_points;
    // List (notifications.c): title = MenuCellTitle (bold), subtitle = Caption on rect and MenuCellSubtitle on
    // round. Section headers use TimeHeaderWords (bold).
    uint8_t title_points;
    uint8_t subtitle_points;
    uint8_t header_points;
    int16_t cell_height;
    /** Rectangular screens; round ones add a little more room. */
    int16_t header_height;
} TextStyle;

/** The size to draw with: the phone's choice, or the watch's own for "Match watch". */
uint8_t text_size_resolve(uint8_t setting, uint8_t watch_size);

TextStyle text_style(uint8_t size, bool round);
