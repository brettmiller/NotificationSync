#include "row_text.h"

RowText row_text(const ListRowKind kind, const bool in_stack, const uint8_t icon_id, const char* app_name,
                 const char* title, const char* subtitle)
{
    // A closed stack reads like the phone's collapsed group: the app, with its newest notification underneath.
    if (kind == ROW_STACK && app_name[0] != '\0')
    {
        return (RowText){.title = app_name, .subtitle = title[0] != '\0' ? title : subtitle};
    }

    // PebbleOS: notifications with the generic icon are titled with the app name. Inside a stack the header
    // already names the app, so each row keeps its own title.
    if (!in_stack && icon_id == 0 && app_name[0] != '\0')
    {
        title = app_name;
    }
    if (title[0] == '\0')
    {
        return (RowText){.title = subtitle[0] != '\0' ? subtitle : "[Empty]", .subtitle = NULL};
    }
    return (RowText){.title = title, .subtitle = subtitle};
}
