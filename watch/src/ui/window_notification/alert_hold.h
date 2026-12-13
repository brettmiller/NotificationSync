#pragma once
#include <stdbool.h>

typedef enum
{
    ALERT_SHOW,
    ALERT_HOLD,
    ALERT_DROP,
} AlertDecision;

/**
 * What to do with an alert outside a pop-up session's rules: `busy` is the user interacting (or a menu open),
 * `held_away` that it was held while a card or menu, not the list, was on top.
 */
static inline AlertDecision alert_decision(const bool busy, const bool popup, const bool list_on_top,
                                           const bool held_away)
{
    if (!popup && list_on_top && held_away)
    {
        // Back on the list from where it was held: show it now rather than lose it.
        return ALERT_SHOW;
    }
    if (!busy)
    {
        return ALERT_SHOW;
    }
    // On the list the new row already shows, so a card popping up later would only feel random.
    return !popup && list_on_top ? ALERT_DROP : ALERT_HOLD;
}
