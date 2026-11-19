// Exercise the list's text-size metrics on the host.
#include <assert.h>
#include <stdio.h>
#include "../src/ui/window_notification/list_metrics.c"

int main(void)
{
    // Default must stay the original list layout (46 px rows, 22 px headers).
    const ListMetrics normal = list_metrics(CARD_TEXT_SIZE_DEFAULT);
    assert(normal.title_points == 24 && normal.subtitle_points == 14 && normal.header_points == 14);
    assert(normal.cell_height == 46 && normal.header_height == 22);

    const ListMetrics small = list_metrics(CARD_TEXT_SIZE_SMALL);
    const ListMetrics large = list_metrics(CARD_TEXT_SIZE_LARGE);
    assert(small.title_points < normal.title_points && normal.title_points < large.title_points);
    assert(small.cell_height < normal.cell_height && normal.cell_height < large.cell_height);
    assert(large.header_points > normal.header_points && large.header_height > normal.header_height);

    // Every size leaves the same padding around the title and subtitle, and headers fit their caption.
    const ListMetrics all[] = {small, normal, large};
    for (int i = 0; i < 3; i++)
    {
        assert(all[i].cell_height - all[i].title_points - all[i].subtitle_points == 8);
        assert(all[i].header_height >= all[i].header_points + 8);
    }

    // Out-of-range sizes fall back to the default, like the cards.
    assert(list_metrics(7).cell_height == normal.cell_height);

    puts("List metrics regressions passed: default unchanged, sizes scale and fit.");
    return 0;
}
