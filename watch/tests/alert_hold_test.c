// Whether an alert shows, waits or is dropped, depending on where the user is.
#include <assert.h>
#include <stdio.h>
#include "../src/ui/window_notification/alert_hold.h"

int main(void)
{
    // Idle: shows wherever the user is.
    assert(alert_decision(false, false, true, false) == ALERT_SHOW);
    assert(alert_decision(false, false, false, true) == ALERT_SHOW);
    // Busy on the list: the row is there, no card.
    assert(alert_decision(true, false, true, false) == ALERT_DROP);
    // Busy on a card or menu: held, also on a retry while still there.
    assert(alert_decision(true, false, false, false) == ALERT_HOLD);
    assert(alert_decision(true, false, false, true) == ALERT_HOLD);
    // Held on a card, then back on the list: shows right away even while busy (the old race dropped it).
    assert(alert_decision(true, false, true, true) == ALERT_SHOW);
    // Pop-up sessions never drop: busy holds, idle shows.
    assert(alert_decision(true, true, true, false) == ALERT_HOLD);
    assert(alert_decision(true, true, true, true) == ALERT_HOLD);
    assert(alert_decision(false, true, false, false) == ALERT_SHOW);
    puts("Alert hold tests passed");
    return 0;
}
