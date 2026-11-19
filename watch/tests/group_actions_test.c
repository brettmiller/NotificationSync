// Which actions a long-pressed app stack offers, and what they are called.
#include <assert.h>
#include <stdio.h>
#include <string.h>
#include "../src/ui/window_notification/group_actions.c"

int main(void)
{
    uint8_t kinds[GROUP_ACTION_COUNT];
    char title[48];

    // An older phone sends no flags: everything is offered, in menu order.
    assert(group_actions_available(0x0F, kinds) == 4);
    assert(kinds[0] == GROUP_ACTION_DISMISS && kinds[1] == GROUP_ACTION_DISMISS_FROM_WATCH);
    assert(kinds[2] == GROUP_ACTION_MUTE_APP && kinds[3] == GROUP_ACTION_ALWAYS_MUTE_APP);

    // Actions switched off on the phone are left out; Dismiss all always stays.
    assert(group_actions_available(GROUP_ACTIONS_OFF_DISMISS_FROM_WATCH, kinds) == 3);
    assert(kinds[1] == GROUP_ACTION_MUTE_APP);
    assert(group_actions_available(0xE0, kinds) == 1);
    assert(kinds[0] == GROUP_ACTION_DISMISS);

    group_actions_title(GROUP_ACTION_MUTE_APP, "YNAB", title, sizeof(title));
    assert(strcmp(title, "Mute YNAB for now") == 0);
    group_actions_title(GROUP_ACTION_ALWAYS_MUTE_APP, "YNAB", title, sizeof(title));
    assert(strcmp(title, "Always mute YNAB") == 0);
    group_actions_title(GROUP_ACTION_ALWAYS_MUTE_APP, "", title, sizeof(title));
    assert(strcmp(title, "Always mute app") == 0);
    group_actions_title(GROUP_ACTION_DISMISS_FROM_WATCH, "YNAB", title, sizeof(title));
    assert(strcmp(title, "Dismiss all from watch") == 0);

    puts("Group actions passed: offered actions, titles.");
    return 0;
}
