#include "popup_queue.h"

#include <string.h>

// Seen buckets are dropped, so everything here is unseen.
static uint8_t queue[MAX_BUCKETS];
static uint8_t count;

static void remove_at(const unsigned index)
{
    count--;
    memmove(&queue[index], &queue[index + 1], count - index);
}

void popup_queue_mark_seen(const uint8_t bucket_id)
{
    for (unsigned i = count; i-- > 0;)
    {
        if (queue[i] == bucket_id)
        {
            remove_at(i);
        }
    }
}

void popup_queue_add(const uint8_t bucket_id)
{
    if (bucket_id == 0)
    {
        return;
    }
    // A repeat alert counts as a new arrival.
    popup_queue_mark_seen(bucket_id);
    if (count == MAX_BUCKETS)
    {
        remove_at(0);
    }
    queue[count++] = bucket_id;
}

void popup_queue_retain(bool (*exists)(uint8_t bucket_id))
{
    for (unsigned i = count; i-- > 0;)
    {
        if (!exists(queue[i]))
        {
            remove_at(i);
        }
    }
}

uint8_t popup_queue_next(const uint8_t current)
{
    for (unsigned i = 0; i < count; i++)
    {
        if (queue[i] != current)
        {
            return queue[i];
        }
    }
    return 0;
}

void popup_queue_clear(void)
{
    count = 0;
}
