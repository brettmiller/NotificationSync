// PebbleOS's notification fonts per text size, checked on the host.
#include <assert.h>
#include <stdio.h>
#include "../src/ui/window_notification/text_style.c"

static void check_card(const TextStyle s, const int header, const int body, const bool body_bold, const int footer,
                       const int top_bar)
{
    assert(s.card_header_points == header);
    assert(s.card_body_points == body && s.card_body_bold == body_bold);
    assert(s.card_footer_points == footer);
    assert(s.top_bar_points == top_bar);
}

static void check_list(const TextStyle s, const int title, const int subtitle, const int header, const int cell)
{
    assert(s.title_points == title && s.subtitle_points == subtitle);
    assert(s.header_points == header && s.header_height == header + 8);
    assert(s.cell_height == cell);
    // The title and subtitle fit the row with the list's padding.
    assert(s.cell_height >= s.title_points + s.subtitle_points + 8);
}

int main(void)
{
    // Rect (system_theme_style.c): Header bold / Body / Footer; top bar uses Caption.
    check_card(text_style(TEXT_SIZE_SMALL, false), 18, 18, false, 14, 14);
    check_card(text_style(TEXT_SIZE_MEDIUM, false), 18, 24, true, 18, 14);
    check_card(text_style(TEXT_SIZE_LARGE, false), 24, 28, false, 18, 18);
    check_card(text_style(TEXT_SIZE_EXTRA_LARGE, false), 28, 36, false, 24, 24);
    // Round: the time uses Caption instead of Footer.
    check_card(text_style(TEXT_SIZE_SMALL, true), 18, 18, false, 14, 14);
    check_card(text_style(TEXT_SIZE_MEDIUM, true), 18, 24, true, 14, 14);
    check_card(text_style(TEXT_SIZE_LARGE, true), 24, 28, false, 18, 18);
    check_card(text_style(TEXT_SIZE_EXTRA_LARGE, true), 28, 36, false, 24, 24);

    // List (notifications.c): rect rows are MenuCellTitle + Caption, PebbleOS's row heights.
    check_list(text_style(TEXT_SIZE_SMALL, false), 18, 14, 14, 46);
    check_list(text_style(TEXT_SIZE_MEDIUM, false), 24, 14, 14, 46);
    check_list(text_style(TEXT_SIZE_LARGE, false), 24, 18, 18, 50);
    check_list(text_style(TEXT_SIZE_EXTRA_LARGE, false), 28, 24, 24, 64);
    // Round rows are MenuCellTitle + MenuCellSubtitle.
    check_list(text_style(TEXT_SIZE_SMALL, true), 18, 18, 14, 44);
    check_list(text_style(TEXT_SIZE_MEDIUM, true), 24, 18, 14, 50);
    check_list(text_style(TEXT_SIZE_LARGE, true), 24, 24, 18, 56);
    check_list(text_style(TEXT_SIZE_EXTRA_LARGE, true), 28, 28, 24, 64);

    // "Match watch" takes the watch's own size; manual choices win; a junk setting also follows the watch.
    assert(text_size_resolve(TEXT_SIZE_MATCH_WATCH, TEXT_SIZE_LARGE) == TEXT_SIZE_LARGE);
    assert(text_size_resolve(TEXT_SIZE_MATCH_WATCH, TEXT_SIZE_SMALL) == TEXT_SIZE_SMALL);
    assert(text_size_resolve(TEXT_SIZE_EXTRA_LARGE, TEXT_SIZE_SMALL) == TEXT_SIZE_EXTRA_LARGE);
    assert(text_size_resolve(TEXT_SIZE_SMALL, TEXT_SIZE_LARGE) == TEXT_SIZE_SMALL);
    assert(text_size_resolve(TEXT_SIZE_MATCH_WATCH, 9) == TEXT_SIZE_MEDIUM);
    assert(text_size_resolve(9, TEXT_SIZE_LARGE) == TEXT_SIZE_LARGE);
    assert(text_style(9, false).card_body_points == text_style(TEXT_SIZE_MEDIUM, false).card_body_points);

    puts("Text style regressions passed: PebbleOS fonts for every size, rect and round.");
    return 0;
}
