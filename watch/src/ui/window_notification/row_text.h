#pragma once
#include <pebble.h>
#include "notification_store.h"

typedef struct
{
    const char* title;
    /** NULL when the row has only a title. */
    const char* subtitle;
} RowText;

/** The two lines a full list row shows for a notification (closed stack: its newest one). */
RowText row_text(ListRowKind kind, bool in_stack, uint8_t icon_id, const char* app_name, const char* title,
                 const char* subtitle);
