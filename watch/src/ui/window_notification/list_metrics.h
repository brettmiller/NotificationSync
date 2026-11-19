#pragma once
#include <stdint.h>
#include "text_size.h"

/** Font sizes (Gothic points) and row heights of the notification list for one text size. */
typedef struct
{
    uint8_t title_points;
    uint8_t subtitle_points;
    uint8_t header_points;
    int16_t cell_height;
    /** Rectangular screens; round ones add a little more room. */
    int16_t header_height;
} ListMetrics;

ListMetrics list_metrics(uint8_t text_size);
