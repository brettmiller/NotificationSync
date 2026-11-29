#pragma once
#include <pebble.h>
#include "notification_store.h"
#include "text_style.h"

// Geometry shared with PebbleOS' notification layout (src/fw/services/timeline/notification_layout.c).
// Round (Gabbro): PebbleOS's LAYOUT_TOP_BANNER_HEIGHT_ROUND (60) less the status bar, its 16 px arrow, and a text
// column narrow enough to stay inside the circle over most of the screen.
#define CARD_BANNER_HEIGHT PBL_IF_ROUND_ELSE(44, 36)
#define CARD_ARROW_HEIGHT PBL_IF_ROUND_ELSE(16, 19)
#define CARD_MARGIN PBL_IF_ROUND_ELSE(30, 10)
#define CARD_BOTTOM_PADDING 18
#define CARD_ICON_WIDTH 30
#define CARD_ICON_HEIGHT 25

#define CARD_ROUND_BANNER_RADIUS 140

typedef struct
{
    int16_t header_height;
    int16_t body_height;
    int16_t footer_height;
    /** Band reserved for an attached photo, padding included (0 for none). */
    int16_t image_height;
    int16_t total_height;
    bool open_ended;
} CardMetrics;

GColor card_color_for_id(uint8_t color_id);
GDrawCommandImage* card_icon_for_id(uint8_t icon_id);
void card_unload_icons(void);

/** Header line shown in bold above the body (sender / conversation / app). */
const char* card_header_text(const NotificationItem* item);

/** Body text, skipping a leading "Sender: " prefix that only repeats the header. */
const char* card_body_text(const NotificationItem* item, const char* body);

/**
 * Measure the card. total_height is never less than the screen height.
 * open_ended: the text shown is only the beginning of the message (the rest is still loading).
 */
void card_measure(const NotificationItem* item, const char* body, int16_t width, bool open_ended,
                  CardMetrics* metrics);

/**
 * Draw the card with its top edge at origin_y. counter_total <= 1 hides the "2/5" counter.
 * Round: like PebbleOS, the banner follows the card's position, from a half dot peeking at the bottom edge to the
 * full banner at the top.
 */
void card_draw(GContext* ctx, const NotificationItem* item, const char* body, const CardMetrics* metrics,
               int16_t width, int16_t origin_y, int16_t counter_index, int16_t counter_total);

/** PebbleOS's fonts for the resolved text size. */
void card_set_text_style(const TextStyle* style);
const TextStyle* card_text_style(void);

/** The system Gothic font closest to `points` (14, 18, 24, 28 or 36). */
GFont card_gothic(uint8_t points, bool bold);
/** Height of the card's top bar (clock and counter); taller than the status bar from Large text size up. */
int16_t card_top_bar_height(void);
/**
 * Height of the coloured header above the sender: on rect one row with the icon at the left and the clock and counter
 * at the right; on round the top bar and the curved banner with the icon.
 */
int16_t card_top_height(void);
/** The clock and counter pinned at the top in a slim bar of the page colours while the card is scrolled. */
void card_draw_pinned_bar(GContext* ctx, int16_t width, int16_t counter_index, int16_t counter_total);

/**
 * Card y of the blank just above (after: below) the sender or message line that y cuts through; y itself when it
 * cuts no line.
 */
int16_t card_line_edge(const CardMetrics* metrics, int16_t y, bool after);

void card_format_since(char* buffer, size_t size, time_t timestamp);
