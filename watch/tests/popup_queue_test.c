// Exercise which notification Back shows next in a pop-up session.
#include <assert.h>
#include <stdio.h>
#include "../src/ui/window_notification/popup_queue.c"

static uint8_t removed_bucket;
static bool exists(const uint8_t bucket_id)
{
    return bucket_id != removed_bucket;
}

// Back: the current card is seen, then show the oldest unseen one.
static uint8_t back(const uint8_t current)
{
    popup_queue_mark_seen(current);
    return popup_queue_next(current);
}

int main(void)
{
    // Burst A, B, C: only C stayed on screen long enough to be seen.
    popup_queue_add(1);
    popup_queue_add(2);
    popup_queue_add(3);
    popup_queue_mark_seen(3);
    assert(back(3) == 1);
    assert(back(1) == 2);
    assert(back(2) == 0);

    // A held alert never reached the screen, so Back shows it.
    popup_queue_clear();
    popup_queue_add(1);
    popup_queue_add(2);
    assert(back(1) == 2);
    assert(back(2) == 0);

    // Two alerts held while reading card 9 from the list: the oldest (1) shows first, Back then shows 2, then the list.
    popup_queue_clear();
    popup_queue_add(1);
    popup_queue_add(2);
    assert(back(9) == 1);
    assert(back(1) == 2);
    assert(back(2) == 0);
    // Back from a card the user opened, with nothing held: straight to the list.
    assert(back(9) == 0);

    // A notification dismissed elsewhere is skipped.
    popup_queue_clear();
    popup_queue_add(1);
    popup_queue_add(2);
    popup_queue_add(3);
    removed_bucket = 1;
    popup_queue_retain(exists);
    assert(back(3) == 2);
    removed_bucket = 0;

    // The card on screen is never "next", even when it is the oldest unseen.
    popup_queue_clear();
    popup_queue_add(1);
    popup_queue_add(2);
    assert(popup_queue_next(1) == 2);
    assert(popup_queue_next(2) == 1);

    // A repeat alert of an unseen one keeps its place; once seen it queues again at the back.
    popup_queue_clear();
    popup_queue_add(1);
    popup_queue_add(2);
    popup_queue_add(1);
    assert(popup_queue_next(0) == 1);
    assert(popup_queue_contains(1));
    popup_queue_mark_seen(1);
    assert(!popup_queue_contains(1));
    popup_queue_add(1);
    assert(popup_queue_next(0) == 2);
    assert(back(2) == 1);

    // Oldest usable: one not loaded yet is skipped without losing its place.
    popup_queue_clear();
    popup_queue_add(1);
    popup_queue_add(2);
    removed_bucket = 1;
    assert(popup_queue_oldest(exists) == 2);
    removed_bucket = 0;
    assert(popup_queue_oldest(exists) == 1);

    // Full: the oldest makes room.
    popup_queue_clear();
    for (uint8_t bucket = 1; bucket <= MAX_BUCKETS + 1; bucket++)
    {
        popup_queue_add(bucket);
    }
    assert(popup_queue_next(0) == 2);
    for (uint8_t bucket = 2; bucket <= MAX_BUCKETS + 1; bucket++)
    {
        assert(back(bucket - 1) == bucket);
    }
    assert(back(MAX_BUCKETS + 1) == 0);

    popup_queue_clear();
    popup_queue_add(0);
    assert(popup_queue_next(0) == 0);

    puts("popup queue tests passed");
    return 0;
}
