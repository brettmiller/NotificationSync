#include "group_actions.h"
#include <stdio.h>

uint8_t group_actions_available(const uint8_t settings_flags, uint8_t* kinds)
{
    uint8_t count = 0;
    kinds[count++] = GROUP_ACTION_DISMISS;
    if (!(settings_flags & GROUP_ACTIONS_OFF_DISMISS_FROM_WATCH))
    {
        kinds[count++] = GROUP_ACTION_DISMISS_FROM_WATCH;
    }
    if (!(settings_flags & GROUP_ACTIONS_OFF_MUTE_APP))
    {
        kinds[count++] = GROUP_ACTION_MUTE_APP;
    }
    if (!(settings_flags & GROUP_ACTIONS_OFF_ALWAYS_MUTE_APP))
    {
        kinds[count++] = GROUP_ACTION_ALWAYS_MUTE_APP;
    }
    return count;
}

void group_actions_title(const uint8_t kind, const char* app_name, char* out, const size_t size)
{
    const char* app = app_name != NULL && app_name[0] != '\0' ? app_name : "app";
    switch (kind)
    {
    case GROUP_ACTION_DISMISS:
        snprintf(out, size, "Dismiss all");
        break;
    case GROUP_ACTION_DISMISS_FROM_WATCH:
        snprintf(out, size, "Dismiss all from watch");
        break;
    case GROUP_ACTION_MUTE_APP:
        snprintf(out, size, "Mute %s for now", app);
        break;
    case GROUP_ACTION_ALWAYS_MUTE_APP:
        snprintf(out, size, "Always mute %s", app);
        break;
    default:
        out[0] = '\0';
        break;
    }
}
