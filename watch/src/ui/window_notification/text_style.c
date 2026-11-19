#include "text_style.h"

// Values from PebbleOS's src/fw/shell/system_theme_style.c, indexed by size (Small, Medium, Large, Extra large).
static const uint8_t header[] = {18, 18, 24, 28};
static const uint8_t body[] = {18, 24, 28, 36};
static const uint8_t footer[] = {14, 18, 18, 24};
static const uint8_t caption[] = {14, 14, 18, 24};
static const uint8_t menu_title[] = {18, 24, 24, 28};
static const uint8_t menu_subtitle[] = {18, 18, 24, 28};
static const uint8_t time_header_words[] = {14, 14, 18, 24};
// notifications.c prv_get_cell_height on rect: 46, 46, then menu_cell basic_cell_height.
static const int16_t rect_cell_height[] = {46, 46, 50, 64};

#define CELL_PADDING 8
#define HEADER_PADDING 8

uint8_t text_size_resolve(const uint8_t setting, const uint8_t watch_size)
{
    // Anything but a manual size (Match watch, or junk) takes the watch's own setting, like PebbleOS's default.
    const uint8_t size = setting <= TEXT_SIZE_EXTRA_LARGE ? setting : watch_size;
    return size <= TEXT_SIZE_EXTRA_LARGE ? size : TEXT_SIZE_MEDIUM;
}

TextStyle text_style(uint8_t size, const bool round)
{
    if (size > TEXT_SIZE_EXTRA_LARGE)
    {
        size = TEXT_SIZE_MEDIUM;
    }
    const uint8_t subtitle = round ? menu_subtitle[size] : caption[size];
    // PebbleOS's round list has focused/unfocused rows; ours shows both lines on every row, so it fits them.
    const int16_t cell = round ? menu_title[size] + subtitle + CELL_PADDING : rect_cell_height[size];

    return (TextStyle){
        .card_header_points = header[size],
        .card_body_points = body[size],
        .card_body_bold = size == TEXT_SIZE_MEDIUM,
        .card_footer_points = round ? caption[size] : footer[size],
        .top_bar_points = caption[size],
        .title_points = menu_title[size],
        .subtitle_points = subtitle,
        .header_points = time_header_words[size],
        .cell_height = cell,
        .header_height = time_header_words[size] + HEADER_PADDING,
    };
}
