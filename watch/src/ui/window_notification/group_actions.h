#pragma once
#include <stddef.h>
#include <stdint.h>

// Actions on a whole app stack. The numbers are the wire values of packet 20.
enum
{
    GROUP_ACTION_DISMISS = 0,
    GROUP_ACTION_DISMISS_FROM_WATCH = 1,
    GROUP_ACTION_MUTE_APP = 2,
    GROUP_ACTION_ALWAYS_MUTE_APP = 3,
    GROUP_ACTION_COUNT
};

// Settings byte 0: set when the action is switched off on the phone. An older phone sends 0, so all are offered.
#define GROUP_ACTIONS_OFF_DISMISS_FROM_WATCH 0x20
#define GROUP_ACTIONS_OFF_MUTE_APP 0x40
#define GROUP_ACTIONS_OFF_ALWAYS_MUTE_APP 0x80

/** Fills `kinds` (room for GROUP_ACTION_COUNT) with the actions to offer, in menu order; returns how many. */
uint8_t group_actions_available(uint8_t settings_flags, uint8_t* kinds);
/** Menu title of an action, naming the app when it has a name. */
void group_actions_title(uint8_t kind, const char* app_name, char* out, size_t size);
