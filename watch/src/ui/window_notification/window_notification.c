#include "window_notification.h"
#include "../theme.h"
#include "../system_dark_mode.h"

#include <pebble.h>

#include "action_list.h"
#include "app_icon.h"
#include "card.h"
#include "detail_window.h"
#include "idle_handler.h"
#include "text_style.h"
#include "notification_image.h"
#include "notification_store.h"
#include "alert_hold.h"
#include "popup_queue.h"
#include "row_text.h"
#include "text_scroll.h"
#include "touch_gesture.h"
#include "group_menu.h"
#include "wrap_navigation.h"
#include "connection/packets.h"
#include "commons/connection/bucket_sync.h"

#define MAX_DEFERRED_VIBE_SEGMENTS 16
// If the phone never answers a launch, stop showing the splash and show what we have.
#define PHONE_LAUNCH_TIMEOUT_MS 6000
// How long to retry an alert that is waiting for the user to stop interacting.
#define ALERT_RETRY_MS 500
// A card on screen this long counts as seen; shorter means it only flashed by during a burst.
#define POPUP_SEEN_MS 1500

NotificationWindowData window_notification_data = {
    .active = false,
    .detail_open = false,
};

static Window* list_window;
static MenuLayer* menu_layer;
static Layer* empty_layer;
static Layer* splash_layer;

static uint8_t list_selected_bucket;

// Launch by the phone for a specific notification behaves like a PebbleOS notification popup: the list stays
// hidden and back exits the app.
static bool popup_session;
static bool waiting_for_launch_target;
static uint8_t launch_target_bucket;
static AppTimer* launch_timeout_timer;

// Whether the phone app has answered our hello. Without it the list can only ever be empty or stale.
#define PHONE_ANSWER_TIMEOUT_MS 10000
// Nothing at all on screen for this long while the phone answers: a blank screen that fills is calmer than a
// "Loading..." flashing up for a fraction of a second.
#define QUIET_START_MS 1500
typedef enum
{
    PhoneStateWaiting,
    PhoneStateAnswered,
    PhoneStateUnreachable,
    PhoneStateListenerUnavailable,
} PhoneState;
static PhoneState phone_state = PhoneStateWaiting;
static AppTimer* phone_timeout_timer;

static uint32_t deferred_vibration[MAX_DEFERRED_VIBE_SEGMENTS];
static uint32_t deferred_vibration_segments;

// Notifications whose content changed in the most recent sync, newest first as the list orders them.
static uint8_t last_changed[STORE_MAX_ITEMS + 1];
static uint8_t last_changed_count;

static uint8_t pending_alert_bucket;
static AppTimer* pending_alert_timer;
static bool pending_alert_was_held;
// Held while a card or menu was on top: returning to the list shows it.
static bool pending_alert_held_away;
static uint8_t unacknowledged_alert_bucket;
static uint8_t exit_when_gone_bucket;
static AppTimer* popup_seen_timer;

static char app_glance_subtitle[151];

static void open_detail(uint8_t bucket_id, bool animated);

// ------------------------------------------------------------------------------------------------ helpers

static bool launched_by_phone(void)
{
    return launch_reason() == APP_LAUNCH_PHONE;
}

// Row last selected; used when the selection is on a header (which has no notification of its own).
static int16_t list_selected_row;
// The user moved the selection (or opened something) since the list appeared.
static bool list_selection_moved;
// Selection set by the app (not by the user): don't treat it as the user's choice.
static bool setting_selection;

/** Row to select: the selected notification's row (or the closed header/stack holding it). */
static int16_t selected_index(void)
{
    const int16_t row = notification_store_row_of_bucket(list_selected_bucket);
    if (row >= 0)
    {
        return row;
    }
    const int16_t rows = notification_store_row_count();
    if (rows == 0)
    {
        return 0;
    }
    if (!list_selection_moved)
    {
        // Nothing chosen yet: start on the first notification rather than on a section header.
        for (int16_t i = 0; i < rows; i++)
        {
            const ListRow* row = notification_store_row(i);
            if (row->kind != ROW_HEADER && !(row->kind == ROW_STACK && row->expanded))
            {
                return i;
            }
        }
    }
    return list_selected_row < rows ? list_selected_row : rows - 1;
}

static bool row_is_header(const ListRow* row)
{
    return row != NULL && (row->kind == ROW_HEADER || (row->kind == ROW_STACK && row->expanded));
}

/** The notification a row stands for (a collapsed stack stands for its newest), NULL for headers. */
static const NotificationItem* row_item(const ListRow* row)
{
    if (row == NULL || row_is_header(row))
    {
        return NULL;
    }
    return notification_store_item(row->item);
}

GColor window_notification_ui_get_primary_color()
{
    const NotificationItem* item = notification_store_item_by_bucket(window_notification_data.currently_selected_bucket);
    return card_color_for_id(item != NULL ? item->color_id : 0);
}

uint8_t window_notification_ui_unacknowledged_alert(void)
{
    return unacknowledged_alert_bucket;
}

static void play_vibration(const uint32_t* durations, const uint32_t num_segments)
{
    if (durations == NULL || num_segments == 0)
    {
        return;
    }

    const VibePattern pattern = {
        .durations = (uint32_t*)durations,
        .num_segments = num_segments,
    };
    // A suppressed buzz still counts as a new alert so the pop-up and reminder bookkeeping stay the same.
    if (notification_vibration_allowed())
    {
        vibes_cancel();
        vibes_enqueue_custom_pattern(pattern);
    }
    idle_handler_notify_received_new_vibration();
    // Match stock PebbleOS: a buzz lights the screen, except during Quiet Time.
    if (!quiet_time_is_active())
    {
        light_enable_interaction();
    }
}

static void flush_deferred_vibration(void)
{
    if (deferred_vibration_segments == 0)
    {
        return;
    }
    const uint32_t segments = deferred_vibration_segments;
    deferred_vibration_segments = 0;
    play_vibration(deferred_vibration, segments);
}

static void update_layer_visibility(void)
{
    if (list_window == NULL || menu_layer == NULL || empty_layer == NULL || splash_layer == NULL)
    {
        return;
    }

    const bool show_splash = waiting_for_launch_target || (popup_session && !detail_window_is_open());
    layer_set_hidden(splash_layer, !show_splash);
    layer_set_hidden(menu_layer_get_layer(menu_layer), show_splash);
    layer_set_hidden(empty_layer, show_splash || notification_store_count() != 0);
    layer_mark_dirty(empty_layer);
}

// ------------------------------------------------------------------------------------------------ app glance

static void app_glance_reload_callback(AppGlanceReloadSession* session, size_t limit, void* context)
{
    (void)context;
    if (limit == 0 || app_glance_subtitle[0] == '\0')
    {
        return;
    }

    const AppGlanceSlice slice = {
        .layout = {
            .icon = APP_GLANCE_SLICE_DEFAULT_ICON,
            .subtitle_template_string = app_glance_subtitle,
        },
        .expiration_time = APP_GLANCE_SLICE_NO_EXPIRATION,
    };
    app_glance_add_slice(session, slice);
}

static void update_app_glance(void)
{
    char subtitle[sizeof(app_glance_subtitle)];
    subtitle[0] = '\0';

    const NotificationItem* top = notification_store_item(0);
    if (top != NULL && top->loaded)
    {
        // PebbleOS source: launcher/default/app_glance_notifications.c
        const char* text = top->title[0] != '\0' ? top->title : (top->summary[0] != '\0' ? top->summary : top->app_name);
        strncpy(subtitle, text, sizeof(subtitle) - 1);
        subtitle[sizeof(subtitle) - 1] = '\0';
        for (char* c = subtitle; *c != '\0'; c++)
        {
            if (*c == '\n' || *c == '\r')
            {
                *c = ' ';
            }
        }
    }

    if (strcmp(subtitle, app_glance_subtitle) == 0)
    {
        return;
    }
    strcpy(app_glance_subtitle, subtitle);
    app_glance_reload(app_glance_reload_callback, NULL);
}

// ------------------------------------------------------------------------------------------------ list window

// Fonts and row heights for the chosen text size (load_text_size).
static TextStyle list_style;

static int16_t full_row_height(const ListRow* row)
{
    if (row_is_header(row))
    {
        return list_style.header_height + PBL_IF_ROUND_ELSE(4, 0);
    }
    return list_style.cell_height;
}

// ---------------------------------------------------------------------------------- open / close animation
// Opening or closing a section grows or shrinks its rows in place, so the rows below slide instead of jumping,
// with a little overshoot like PebbleOS's own animations.

#define FOLD_OPEN_MS 280
#define FOLD_CLOSE_MS 220
#define FOLD_FULL 1000

static Animation* fold_animation;
static int16_t fold_first = -1;
static int16_t fold_count;
static int16_t fold_header;
static bool fold_opening;
// How open the folding rows are, in thousandths; overshoots a little past FOLD_FULL.
static int32_t fold_amount = FOLD_FULL;

static bool row_is_folding(const int16_t index)
{
    return fold_first >= 0 && index >= fold_first && index < fold_first + fold_count;
}

static int16_t row_height_at(const int16_t index)
{
    const int16_t full = full_row_height(notification_store_row(index));
    if (row_is_folding(index))
    {
        const int32_t height = full * fold_amount / FOLD_FULL;
        return height > 0 ? height : 0;
    }
    return full;
}

/** Back easing: past the target by about a tenth, then back (PebbleOS calls its version "moook"). */
static int32_t ease_out_back(const int32_t t)
{
    const int64_t u = t - FOLD_FULL;
    return FOLD_FULL + (int32_t)(2702 * u * u * u / 1000000000LL + 1702 * u * u / 1000000LL);
}

static int32_t ease_in_back(const int32_t t)
{
    const int64_t v = t;
    return (int32_t)(2702 * v * v * v / 1000000000LL - 1702 * v * v / 1000000LL);
}

static void fold_reload(void)
{
    if (menu_layer != NULL)
    {
        menu_layer_reload_data(menu_layer);
    }
}

static void fold_finish(const bool apply)
{
    if (fold_first < 0)
    {
        return;
    }
    const bool closing = !fold_opening;
    const int16_t header = fold_header;
    fold_first = -1;
    fold_count = 0;
    fold_amount = FOLD_FULL;
    Animation* running = fold_animation;
    fold_animation = NULL;
    if (running != NULL)
    {
        animation_unschedule(running);
    }
    if (closing && apply)
    {
        notification_store_toggle_row(header);
    }
    fold_reload();
}

/** After a section opens, scroll just enough to show what it revealed, keeping its header on screen. */
static void reveal_opened_rows(const int16_t header, const int16_t count)
{
#if !PBL_ROUND
    ScrollLayer* scroll = menu_layer_get_scroll_layer(menu_layer);
    const int16_t offset = -scroll_layer_get_content_offset(scroll).y;
    int16_t header_top = 0;
    for (int16_t i = 0; i < header; i++)
    {
        header_top += row_height_at(i);
    }
    int16_t bottom = header_top + row_height_at(header);
    for (int16_t i = 1; i <= count; i++)
    {
        bottom += row_height_at(header + i);
    }
    const int16_t view = layer_get_bounds(menu_layer_get_layer(menu_layer)).size.h;
    if (bottom <= offset + view)
    {
        return;
    }
    int16_t target = bottom - view;
    if (target > header_top)
    {
        target = header_top;
    }
    if (target > offset)
    {
        scroll_layer_set_content_offset(scroll, GPoint(0, -target), true);
    }
#else
    (void)header;
    (void)count;
#endif
}

static void fold_update(Animation* animation, const AnimationProgress progress)
{
    (void)animation;
    const int32_t t = (int32_t)progress * FOLD_FULL / ANIMATION_NORMALIZED_MAX;
    fold_amount = fold_opening ? ease_out_back(t) : FOLD_FULL - ease_in_back(t);
    fold_reload();
}

static void fold_stopped(Animation* animation, const bool finished, void* context)
{
    (void)context;
    if (animation != fold_animation)
    {
        return;
    }
    fold_animation = NULL;
    if (finished)
    {
        const bool opened = fold_opening;
        const int16_t header = fold_header;
        const int16_t count = fold_count;
        fold_finish(true);
        if (opened)
        {
            reveal_opened_rows(header, count);
        }
    }
}

static void fold_start(const int16_t header, const int16_t count, const bool opening)
{
    fold_header = header;
    fold_first = header + 1;
    fold_count = count;
    fold_opening = opening;
    fold_amount = opening ? 0 : FOLD_FULL;

    static const AnimationImplementation implementation = {.update = fold_update};
    fold_animation = animation_create();
    if (fold_animation == NULL)
    {
        fold_finish(true);
        return;
    }
    animation_set_implementation(fold_animation, &implementation);
    animation_set_duration(fold_animation, opening ? FOLD_OPEN_MS : FOLD_CLOSE_MS);
    animation_set_curve(fold_animation, AnimationCurveLinear);
    animation_set_handlers(fold_animation, (AnimationHandlers){.stopped = fold_stopped}, NULL);
    fold_reload();
    if (!animation_schedule(fold_animation))
    {
        fold_finish(true);
    }
}

#if PBL_ROUND
// Round lists slide like rectangular ones (PebbleOS's centred mode jumps a whole row per press instead) and keep
// the selection in the middle, except at the ends: there the first and last rows stop one row away from the
// middle, instead of leaving half the screen empty. Space above the first row is section 0's header; space below
// the last is one extra, unselectable row.
#define ROUND_MIN_TOP_SPACE 12

static int16_t round_end_space(const int16_t end_row_height)
{
    const int16_t space = PBL_DISPLAY_HEIGHT / 2 - end_row_height / 2 - list_style.cell_height;
    return space > 0 ? space : 0;
}

static int16_t round_space_above(void)
{
    // One row tighter than the bottom: the list starts higher, with less empty screen above it.
    if (notification_store_row_count() == 0)
    {
        return 0;
    }
    const int16_t space = round_end_space(row_height_at(0)) - list_style.cell_height;
    return space > ROUND_MIN_TOP_SPACE ? space : ROUND_MIN_TOP_SPACE;
}

static int16_t round_space_below(void)
{
    const uint8_t count = notification_store_row_count();
    return count > 0 ? round_end_space(row_height_at(count - 1)) : 0;
}

static int16_t get_header_height(MenuLayer* layer, uint16_t section, void* context)
{
    (void)layer;
    (void)section;
    (void)context;
    return round_space_above();
}

static void draw_header(GContext* ctx, const Layer* cell_layer, uint16_t section, void* context)
{
    (void)ctx;
    (void)cell_layer;
    (void)section;
    (void)context;
}

static void selection_will_change(MenuLayer* layer, MenuIndex* new_index, MenuIndex old_index, void* context)
{
    (void)layer;
    (void)old_index;
    (void)context;
    const uint8_t count = notification_store_row_count();
    if (count > 0 && new_index->row >= count)
    {
        new_index->row = count - 1;
    }
}
#endif

static uint16_t get_num_rows(MenuLayer* layer, uint16_t section, void* context)
{
    (void)layer;
    (void)section;
    (void)context;
    const uint8_t count = notification_store_row_count();
    return count + PBL_IF_ROUND_ELSE(count > 0 ? 1 : 0, 0);
}

static int16_t get_cell_height(MenuLayer* layer, MenuIndex* index, void* context)
{
    (void)layer;
    (void)context;
#if PBL_ROUND
    if (index->row >= notification_store_row_count())
    {
        return round_space_below();
    }
#endif
    return row_height_at(index->row);
}

/** A small triangle: pointing down when open, right when closed. */
void window_notification_draw_caret(GContext* ctx, const GPoint center, const bool open)
{
    GPoint points[3];
    if (open)
    {
        points[0] = GPoint(center.x - 4, center.y - 2);
        points[1] = GPoint(center.x + 4, center.y - 2);
        points[2] = GPoint(center.x, center.y + 3);
    }
    else
    {
        points[0] = GPoint(center.x - 2, center.y - 4);
        points[1] = GPoint(center.x - 2, center.y + 4);
        points[2] = GPoint(center.x + 3, center.y);
    }
    // Filled line by line: no allocation while the list is scrolling.
    if (open)
    {
        for (int16_t i = 0; i <= 4; i++)
        {
            graphics_fill_rect(ctx, GRect(points[0].x + i, points[0].y + i, 9 - 2 * i, 1), 0, GCornerNone);
        }
    }
    else
    {
        for (int16_t i = 0; i <= 4; i++)
        {
            graphics_fill_rect(ctx, GRect(points[0].x + i, points[0].y + i, 1, 9 - 2 * i), 0, GCornerNone);
        }
    }
}

/** Section, category or opened stack: a small caption with a caret, and the count when closed. */
#define HEADER_INDENT_STEP PBL_IF_ROUND_ELSE(14, 10)

static int16_t header_depth(const ListRow* row)
{
    return (row->group >= GROUP_SUGGESTED ? 1 : 0) + (row->kind == ROW_STACK ? 1 : 0);
}

#if PBL_ROUND
static int16_t row_height_at(int16_t index);
static int32_t isqrt(int32_t value);

/** The rim's distance from the left edge for a row at this height on screen (at its end nearer the rim). */
static int16_t rim_for_screen_row(const int16_t screen_top, const int16_t height)
{
    const int32_t radius = PBL_DISPLAY_WIDTH / 2;
    int32_t dy = screen_top + height / 2 - PBL_DISPLAY_HEIGHT / 2;
    dy += dy > 0 ? height / 2 : -height / 2;
    const int32_t span_sq = radius * radius - dy * dy;
    return radius - (span_sq > 0 ? isqrt(span_sq) : 0);
}

/**
 * Where a header's caret starts on a round watch. Rows slide sideways along the rim as the list scrolls, so a
 * fixed indent isn't enough: a header always starts at least one step right of its parent header, wherever
 * each of them is on screen.
 */
static int16_t round_header_left(const int16_t index, const int16_t screen_top)
{
    const ListRow* row = notification_store_row(index);
    int16_t left = rim_for_screen_row(screen_top, row_height_at(index)) + 4;
    left = left < 12 ? 12 : (left > 60 ? 60 : left);
    const int16_t depth = header_depth(row);
    if (depth == 0)
    {
        return left;
    }
    int16_t y = screen_top;
    for (int16_t i = index - 1; i >= 0; i--)
    {
        y -= row_height_at(i);
        const ListRow* above = notification_store_row(i);
        if (row_is_header(above) && header_depth(above) < depth)
        {
            const int16_t parent = round_header_left(i, y) + HEADER_INDENT_STEP;
            return parent > left ? parent : left;
        }
    }
    return left + depth * HEADER_INDENT_STEP;
}
#endif

#define UNREAD_DOT_RADIUS 3
// Gap after the text plus the dot's width.
#define HEADER_DOT_ROOM (4 + UNREAD_DOT_RADIUS * 2 + 1)

static void draw_header_row(GContext* ctx, const Layer* cell_layer, const GRect bounds, const ListRow* row,
                            const int16_t row_index)
{
    const bool highlighted = menu_cell_layer_is_highlighted(cell_layer);
    const GColor color = highlighted ? PBL_IF_COLOR_ELSE(GColorWhite, theme_bg()) : theme_fg();
    graphics_context_set_text_color(ctx, color);
    // Grey reads too faintly for text; only the caret keeps it.
    graphics_context_set_fill_color(ctx, highlighted ? color : theme_secondary());

    char text[48];
    const char* name = row->kind == ROW_STACK
        ? notification_store_item(row->item)->app_name
        : notification_store_group_name(row->group);
    if (row->expanded && row->kind == ROW_HEADER)
    {
        snprintf(text, sizeof(text), "%s", name);
    }
    else
    {
        snprintf(text, sizeof(text), "%s  %d", name, row->count);
    }

    const GFont font = card_gothic(list_style.header_points, true);
    const int16_t text_height = list_style.header_points + 4;
    // Left aligned, one step further in for each level: section, then category (inside Silent), then an opened
    // stack inside either.
#if PBL_ROUND
    const int16_t screen_top = layer_convert_point_to_screen(cell_layer, bounds.origin).y;
    const int16_t left = round_header_left(row_index, screen_top);
#else
    (void)row_index;
    const int16_t left = 8 + header_depth(row) * HEADER_INDENT_STEP;
#endif
    const int16_t text_top = (bounds.size.h - text_height) / 2;
    window_notification_draw_caret(ctx, GPoint(left + 4, bounds.size.h / 2), row->expanded);
    const bool unread = row->kind == ROW_HEADER && !row->expanded && notification_store_group_unread(row->group);
    // An unread closed header keeps room after its text for the dot.
    const GRect text_box = GRect(left + 14, text_top, bounds.size.w - left - 20 - (unread ? HEADER_DOT_ROOM : 0),
                                 text_height);
    graphics_draw_text(ctx, text, font, text_box, GTextOverflowModeTrailingEllipsis, GTextAlignmentLeft, NULL);
    if (!unread)
    {
        return;
    }
    const GSize drawn = graphics_text_layout_get_content_size(text, font, text_box, GTextOverflowModeTrailingEllipsis,
                                                              GTextAlignmentLeft);
    int16_t x = text_box.origin.x + drawn.w + 4 + UNREAD_DOT_RADIUS;
#if PBL_ROUND
    const int16_t visible_right = bounds.size.w - rim_for_screen_row(screen_top, bounds.size.h) - UNREAD_DOT_RADIUS - 2;
    x = x < visible_right ? x : visible_right;
#endif
    graphics_context_set_fill_color(ctx, color);
    graphics_fill_circle(ctx, GPoint(x, bounds.size.h / 2), UNREAD_DOT_RADIUS);
}

static void draw_item_row(GContext* ctx, const Layer* cell_layer, GRect bounds, const NotificationItem* item,
                          const ListRow* row, int16_t row_index);

#define STACK_LINE_EDGE 5
#define STACK_LINE_WIDTH 2
#define STACK_LINE_GAP 4
// Space between the line and where the selection highlight starts.
#define STACK_LINE_HIGHLIGHT_GAP 2
// Round watches: never trim the highlight further in than this, so text is never cut into.
#define STACK_TRIM_MAX 60

#if PBL_ROUND
static int32_t isqrt(const int32_t value)
{
    if (value <= 0)
    {
        return 0;
    }
    int32_t root = 0;
    int32_t bit = 1 << 14;
    int32_t rest = value;
    while (bit > rest)
    {
        bit >>= 2;
    }
    while (bit != 0)
    {
        if (rest >= root + bit)
        {
            rest -= root + bit;
            root = (root >> 1) + bit;
        }
        else
        {
            root >>= 1;
        }
        bit >>= 2;
    }
    return root;
}
#endif

/**
 * A line down the left of an opened stack ties its notifications together without indenting them more. It
 * stops a little short of the rows above and below the stack; on round watches it follows the edge of the
 * screen as an arc.
 */
static void draw_stack_line(GContext* ctx, const Layer* cell_layer, const GRect bounds, const int16_t row_index,
                            const int16_t content_left)
{
    const ListRow* above = notification_store_row(row_index - 1);
    const ListRow* below = notification_store_row(row_index + 1);
    const int16_t top = bounds.origin.y + (above != NULL && above->in_stack ? 0 : STACK_LINE_GAP);
    const int16_t bottom = bounds.origin.y + bounds.size.h - (below != NULL && below->in_stack ? 0 : STACK_LINE_GAP);
#if PBL_ROUND
    // Same grey whether or not the row is selected (black and white watches have no grey: there the selected row
    // is black, so the line has to flip to stay visible).
#if PBL_COLOR
    graphics_context_set_fill_color(ctx, theme_secondary());
#else
    graphics_context_set_fill_color(ctx, menu_cell_layer_is_highlighted(cell_layer) ? theme_bg() : theme_fg());
#endif
    // A ring concentric with the screen, so it stays the same distance from the edge all the way round. Each pixel
    // row fills the span between the ring's outer and inner circle, which keeps the stroke even where it turns
    // sideways. The row's icon and text are moved in to clear it (stack_arc_clearance), so it's never cut.
    (void)content_left;
    const int32_t radius = PBL_DISPLAY_WIDTH / 2;
    const int32_t outer = radius - STACK_LINE_EDGE;
    const int32_t inner = outer - STACK_LINE_WIDTH;
    const int16_t screen_y = layer_convert_point_to_screen(cell_layer, GPointZero).y;
    for (int16_t y = top; y < bottom; y++)
    {
        const int32_t dy = screen_y + y - PBL_DISPLAY_HEIGHT / 2;
        if (dy * dy >= outer * outer)
        {
            continue;
        }
        const int16_t from = radius - isqrt(outer * outer - dy * dy);
        int16_t to = dy * dy < inner * inner ? radius - isqrt(inner * inner - dy * dy) : radius;
        if (to <= from)
        {
            to = from + 1;
        }
        graphics_fill_rect(ctx, GRect(from, y, to - from, 1), 0, GCornerNone);
    }
#else
    // The selection highlight starts after this line (see trim_highlight_strip), so it's never inside it.
    (void)cell_layer;
    (void)content_left;
    graphics_context_set_fill_color(ctx, theme_secondary());
    graphics_fill_rect(ctx, GRect(STACK_LINE_EDGE, top, STACK_LINE_WIDTH, bottom - top), 0, GCornerNone);
#endif
}

/**
 * When the selected row is inside an opened stack, the highlight starts after the stack's line. PebbleOS slides
 * its highlight between rows by redrawing every row it touches as highlighted, clipped to it, including the few
 * pixels it overshoots into the next row. Trimming every highlighted row the same way keeps the moving bar one
 * shape, so it never peeks out beside the line.
 */
static void trim_highlight_strip(GContext* ctx, const Layer* cell_layer)
{
    if (!menu_cell_layer_is_highlighted(cell_layer))
    {
        return;
    }
    const ListRow* selected = notification_store_row(menu_layer_get_selected_index(menu_layer).row);
    if (selected == NULL || !selected->in_stack)
    {
        return;
    }
    const GRect bounds = layer_get_bounds(cell_layer);
    graphics_context_set_fill_color(ctx, theme_bg());
#if PBL_ROUND
    // Follow the arc: on each pixel row the highlight starts just inside the arc's inner edge.
    const int32_t radius = PBL_DISPLAY_WIDTH / 2;
    const int32_t inner = radius - STACK_LINE_EDGE - STACK_LINE_WIDTH;
    const int16_t screen_y = layer_convert_point_to_screen(cell_layer, GPointZero).y;
    int16_t run_start = 0;
    int16_t run_x = -1;
    for (int16_t y = 0; y <= bounds.size.h; y++)
    {
        int16_t x = -1;
        if (y < bounds.size.h)
        {
            const int32_t dy = screen_y + y - PBL_DISPLAY_HEIGHT / 2;
            x = (dy * dy < inner * inner ? radius - isqrt(inner * inner - dy * dy) : radius) +
                STACK_LINE_HIGHLIGHT_GAP;
            if (x > STACK_TRIM_MAX)
            {
                x = STACK_TRIM_MAX;
            }
        }
        // Rows with the same edge are filled as one rectangle.
        if (x != run_x)
        {
            if (run_x > 0)
            {
                graphics_fill_rect(ctx, GRect(0, run_start, run_x, y - run_start), 0, GCornerNone);
            }
            run_start = y;
            run_x = x;
        }
    }
#else
    graphics_fill_rect(ctx, GRect(0, 0, STACK_LINE_EDGE + STACK_LINE_WIDTH + STACK_LINE_HIGHLIGHT_GAP, bounds.size.h),
                       0, GCornerNone);
#endif
}

static void draw_row(GContext* ctx, const Layer* cell_layer, MenuIndex* index, void* context)
{
    (void)context;
    const ListRow* row = notification_store_row(index->row);
    if (row == NULL)
    {
        return;
    }
    trim_highlight_strip(ctx, cell_layer);
    // A row that is opening or closing is drawn at full size, sliding out from under the row above it.
    GRect bounds = layer_get_bounds(cell_layer);
    const int16_t full = full_row_height(row);
    if (bounds.size.h < full)
    {
        bounds.origin.y = bounds.size.h - full;
        bounds.size.h = full;
    }
    const NotificationItem* item = row_item(row);
    if (item == NULL)
    {
        draw_header_row(ctx, cell_layer, bounds, row, index->row);
        return;
    }
    draw_item_row(ctx, cell_layer, bounds, item, row, index->row);
}

// Sideways scroll of the highlighted row; ported from PebbleOS applib/ui/menu_text_scroll.c (Apache-2.0).
// PebbleOS only scrolls on rectangular screens; round keeps the plain ellipsis.
#if !PBL_ROUND
static AppTimer* text_scroll_timer;
static uint32_t text_scroll_start_ms;
static uint32_t text_scroll_drawn_ms;
static int16_t text_scroll_row = -1;
static int16_t text_scroll_overflow;

static uint32_t now_ms(void)
{
    time_t seconds;
    uint16_t ms;
    time_ms(&seconds, &ms);
    return (uint32_t)seconds * 1000 + ms;
}

static void text_scroll_frame(void* context)
{
    (void)context;
    text_scroll_timer = NULL;
    // Keep going only while the highlighted row is still drawing overflowing text.
    if (now_ms() - text_scroll_drawn_ms > TEXT_SCROLL_STALL_MS)
    {
        return;
    }
    text_scroll_timer = app_timer_register(TEXT_SCROLL_FRAME_MS, text_scroll_frame, NULL);
    layer_mark_dirty(menu_layer_get_layer(menu_layer));
}

static void text_scroll_stop(void)
{
    if (text_scroll_timer != NULL)
    {
        app_timer_cancel(text_scroll_timer);
        text_scroll_timer = NULL;
    }
    text_scroll_row = -1;
}

static int16_t text_scroll_get_offset(const int16_t row_index, const int16_t overflow)
{
    const uint32_t now = now_ms();
    // Another row or other text starts from the beginning.
    if (text_scroll_row != row_index || text_scroll_overflow != overflow)
    {
        text_scroll_row = row_index;
        text_scroll_overflow = overflow;
        text_scroll_start_ms = now;
    }
    text_scroll_drawn_ms = now;
    if (text_scroll_timer == NULL)
    {
        text_scroll_timer = app_timer_register(TEXT_SCROLL_FRAME_MS, text_scroll_frame, NULL);
    }
    return text_scroll_offset(now - text_scroll_start_ms, overflow);
}

static int16_t text_overflow(const char* text, const GFont font, const GRect box)
{
    const GSize size = graphics_text_layout_get_content_size(text, font, GRect(0, 0, 1000, box.size.h),
                                                             GTextOverflowModeFill, GTextAlignmentLeft);
    return size.w > box.size.w ? size.w - box.size.w : 0;
}
#endif

static void draw_row_text(GContext* ctx, const char* text, const GFont font, GRect box, const int16_t overflow,
                          const int16_t offset)
{
    GTextOverflowMode mode = GTextOverflowModeTrailingEllipsis;
    if (overflow > 0 && offset > 0)
    {
        box.origin.x -= offset < overflow ? offset : overflow;
        box.size.w += overflow;
        mode = GTextOverflowModeFill;
    }
    graphics_draw_text(ctx, text, font, box, mode, GTextAlignmentLeft, NULL);
}


#if PBL_ROUND
/** Distance from the screen's left edge to its curved rim, at the row's top or bottom (whichever is nearer it). */
static int16_t round_rim_at_row(const Layer* cell_layer, const GRect bounds)
{
    const GPoint on_screen = layer_convert_point_to_screen(cell_layer, bounds.origin);
    const int32_t radius = PBL_DISPLAY_WIDTH / 2;
    int32_t dy = on_screen.y + bounds.size.h / 2 - PBL_DISPLAY_HEIGHT / 2;
    dy += dy > 0 ? bounds.size.h / 2 : -bounds.size.h / 2;
    const int32_t span_sq = radius * radius - dy * dy;
    return radius - (span_sq > 0 ? isqrt(span_sq) : 0);
}

/**
 * Where an opened stack's arc ends beside this row's icon (the icon is centred in the row, about 26 px tall), so
 * the icon can start clear of it.
 */
static int16_t stack_arc_clearance(const Layer* cell_layer, const GRect bounds)
{
    const GPoint on_screen = layer_convert_point_to_screen(cell_layer, bounds.origin);
    const int32_t radius = PBL_DISPLAY_WIDTH / 2;
    const int32_t inner = radius - STACK_LINE_EDGE - STACK_LINE_WIDTH;
    int32_t dy = on_screen.y + bounds.size.h / 2 - PBL_DISPLAY_HEIGHT / 2;
    dy += dy > 0 ? 13 : -13;
    const int32_t span_sq = inner * inner - dy * dy;
    return radius - (span_sq > 0 ? isqrt(span_sq) : 0) + STACK_LINE_GAP;
}
#endif

// A closed stack counts as unread while any notification in it is.
static bool row_is_unread(const ListRow* row, const NotificationItem* item)
{
    if (row->kind != ROW_STACK)
    {
        return item->unread;
    }
    for (int i = row->item; i < row->item + row->count; i++)
    {
        const NotificationItem* member = notification_store_item(i);
        if (member != NULL && member->unread)
        {
            return true;
        }
    }
    return false;
}

// PebbleOS source: src/fw/apps/system/notifications.c (prv_draw_notification_cell_rect)
static void draw_item_row(GContext* ctx, const Layer* cell_layer, const GRect bounds, const NotificationItem* item,
                          const ListRow* row, const int16_t row_index)
{
#if PBL_ROUND
    // Keep the icon and text clear of the curved edge: rows above and below the centre start further in.
    int16_t inset = 12;
    {
        const int16_t edge = round_rim_at_row(cell_layer, bounds) + 4;
        if (edge > inset)
        {
            inset = edge > 60 ? 60 : edge;
        }
    }
    if (row->in_stack)
    {
        inset += 7;
        const int16_t clear = stack_arc_clearance(cell_layer, bounds);
        if (clear > inset)
        {
            inset = clear;
        }
    }
    if (row->in_stack && inset > 80)
    {
        // A stack row almost entirely past the top or bottom edge: there's no room for its icon beside the
        // arc (it would sit on the arc or float mid-screen), and its text is cut off anyway. Just the arc.
        draw_stack_line(ctx, cell_layer, bounds, row_index, inset);
        return;
    }
#else
    const int16_t inset = row->in_stack ? 12 : 5;
#endif

    GBitmap* app_icon = app_icon_get(item);
    // While the app's own icon is on its way, its spot stays empty.
    GDrawCommandImage* icon = app_icon == NULL && app_icon_awaited(item) ? NULL : card_icon_for_id(item->icon_id);
    GSize icon_size = GSize(0, 0);
    if (app_icon != NULL)
    {
        icon_size = gbitmap_get_bounds(app_icon).size;
    }
    else if (icon != NULL)
    {
        icon_size = gdraw_command_image_get_bounds_size(icon);
    }
    const bool highlighted = menu_cell_layer_is_highlighted(cell_layer);
    const bool unread = row_is_unread(row, item);

    const char* body = card_body_text(item, item->summary);
    RowText text = row_text(row->kind, row->in_stack, item->icon_id, item->app_name, item->title, body);
    if (!item->loaded)
    {
        text = (RowText){.title = "Loading", .subtitle = body};
    }
    const char* title = text.title;
    const char* subtitle = text.subtitle;

    // A little breathing room between the icon and the text.
    const int16_t icon_gap = 5;
    const int16_t text_left = inset + (icon_size.w > 25 ? icon_size.w : 25) + icon_gap;
    // A closed stack keeps room on the right for its count; the box grows past 16 px only for counts that need it.
    char count[6];
    snprintf(count, sizeof(count), "%d", row->count);
    const GFont count_font = card_gothic(list_style.header_points, true);
    const int16_t count_height = list_style.header_points + 4;
    int16_t count_width = 16;
    if (row->kind == ROW_STACK)
    {
        const int16_t needed = graphics_text_layout_get_content_size(count, count_font, GRect(0, 0, 100, count_height),
                                                                     GTextOverflowModeFill, GTextAlignmentRight).w + 2;
        count_width = needed > count_width ? needed : count_width;
    }
    const int16_t right_room = PBL_IF_ROUND_ELSE(inset, 5) + (row->kind == ROW_STACK ? 22 + count_width - 16 : 0);
    const GRect text_box = grect_inset(bounds, GEdgeInsets(0, right_room, 0, text_left));
    const GFont title_font = card_gothic(list_style.title_points, true);
    const GFont subtitle_font = card_gothic(list_style.subtitle_points, false);
    const int16_t title_height = list_style.title_points;
    const int16_t subtitle_height = subtitle != NULL ? list_style.subtitle_points : 0;
    const int16_t top = text_box.origin.y + (text_box.size.h - (title_height + subtitle_height + 10)) / 2;

    const GRect title_box = GRect(text_box.origin.x, top, text_box.size.w, title_height + 4);
    const GRect subtitle_box = GRect(text_box.origin.x, top + title_height, text_box.size.w, subtitle_height + 4);

    // The highlighted row scrolls its overlong title and subtitle sideways together, like PebbleOS menus.
    int16_t title_overflow = 0;
    int16_t subtitle_overflow = 0;
    int16_t offset = 0;
#if !PBL_ROUND
    if (highlighted)
    {
        title_overflow = text_overflow(title, title_font, title_box);
        subtitle_overflow = subtitle != NULL ? text_overflow(subtitle, subtitle_font, subtitle_box) : 0;
        const int16_t overflow = title_overflow > subtitle_overflow ? title_overflow : subtitle_overflow;
        if (overflow > 0)
        {
            offset = text_scroll_get_offset(row_index, overflow);
        }
    }
#endif
    draw_row_text(ctx, title, title_font, title_box, title_overflow, offset);
    if (subtitle != NULL)
    {
        draw_row_text(ctx, subtitle, subtitle_font, subtitle_box, subtitle_overflow, offset);
    }
#if !PBL_ROUND
    if (offset > 0)
    {
        // Apps can't set a clip box, so cover the text that scrolled past either side before the icon, stack line
        // and count go on top.
        graphics_context_set_fill_color(ctx, list_highlight_color());
        graphics_fill_rect(ctx, GRect(0, bounds.origin.y, text_box.origin.x, bounds.size.h), 0, GCornerNone);
        const int16_t text_right = text_box.origin.x + text_box.size.w;
        graphics_fill_rect(ctx, GRect(text_right, bounds.origin.y, bounds.size.w - text_right, bounds.size.h), 0,
                           GCornerNone);
        trim_highlight_strip(ctx, cell_layer);
    }
#endif

    if (row->in_stack)
    {
        draw_stack_line(ctx, cell_layer, bounds, row_index, inset);
    }

    GRect icon_box = bounds;
    icon_box.origin.x += inset;
    // With no icon drawn (yet), the dot still sits where a 25 px icon's would.
    GRect icon_rect = {.size = icon_size.w > 0 ? icon_size : GSize(25, 25)};
    grect_align(&icon_rect, &icon_box, GAlignLeft, false);
    if (app_icon != NULL || icon != NULL)
    {
        if (app_icon != NULL)
        {
            theme_draw_bitmap_icon(ctx, app_icon, icon_rect.origin, highlighted);
        }
        else
        {
            theme_draw_icon(ctx, icon, icon_rect.origin, highlighted);
        }
    }

    if (row->kind == ROW_STACK)
    {
        // A closed stack: how many notifications it holds, with a caret to open it.
        const int16_t right = bounds.size.w - PBL_IF_ROUND_ELSE(inset, 5);
        const int16_t middle = bounds.size.h / 2;
        graphics_draw_text(ctx, count, count_font,
                           GRect(right - 10 - count_width, middle - count_height / 2 - 1, count_width, count_height),
                           GTextOverflowModeFill,
                           GTextAlignmentRight, NULL);
        graphics_context_set_fill_color(ctx, highlighted ? PBL_IF_COLOR_ELSE(GColorWhite, theme_bg()) : theme_fg());
        window_notification_draw_caret(ctx, GPoint(right - 4, middle), false);
    }

    if (unread)
    {
        // Below the icon, drawn last so it sits over the scroll cover; text colour, as the highlight colour vanished
        // on unfocused rows.
        graphics_context_set_fill_color(ctx, highlighted ? PBL_IF_COLOR_ELSE(GColorWhite, theme_bg()) : theme_fg());
        const int16_t icon_bottom = icon_rect.origin.y + icon_rect.size.h;
        const int16_t y = icon_bottom + (bounds.origin.y + bounds.size.h - icon_bottom) / 2;
        graphics_fill_circle(ctx, GPoint(icon_rect.origin.x + icon_rect.size.w / 2, y), UNREAD_DOT_RADIUS);
    }
}

static void toggle_row(const uint8_t row)
{
    if (fold_first >= 0)
    {
        // Pressed again mid-animation: just finish it (closing changes which row is where).
        const bool was_closing = !fold_opening;
        fold_finish(true);
        if (was_closing)
        {
            return;
        }
    }
    list_selection_moved = true;
    list_selected_row = row;
    list_selected_bucket = 0;
    const ListRow* current = notification_store_row(row);
    if (current == NULL)
    {
        return;
    }
    if (current->expanded)
    {
        // Close: shrink the rows first, the store drops them when the animation ends.
        const uint8_t count = notification_store_rows_folded_by(row);
        if (count > 0)
        {
            fold_start(row, count, false);
            return;
        }
        notification_store_toggle_row(row);
    }
    else
    {
        const uint8_t before = notification_store_row_count();
        notification_store_toggle_row(row);
        const uint8_t after = notification_store_row_count();
        if (after > before)
        {
            fold_start(row, after - before, true);
            return;
        }
    }
    menu_layer_reload_data(menu_layer);
}

static void activate_row(const uint8_t index)
{
    const ListRow* row = notification_store_row(index);
    if (row == NULL)
    {
        return;
    }
    if (row->kind != ROW_ITEM)
    {
        // Headers and stacks open or close, like on the phone.
        toggle_row(index);
        return;
    }
    const NotificationItem* item = notification_store_item(row->item);
    if (item != NULL)
    {
        list_selected_row = index;
        list_selected_bucket = item->bucket_id;
        open_detail(item->bucket_id, true);
    }
}

static void select_click(MenuLayer* layer, MenuIndex* index, void* context)
{
    (void)layer;
    (void)context;
    idle_handler_notify_user_interacted();
    activate_row(index->row);
}

static void select_long_click(MenuLayer* layer, MenuIndex* index, void* context)
{
    (void)layer;
    (void)context;
    idle_handler_notify_user_interacted();
    const ListRow* row = notification_store_row(index->row);
    if (row != NULL && row->kind == ROW_ITEM)
    {
        activate_row(index->row);
        if (detail_window_is_open())
        {
            detail_window_open_actions_from_list();
        }
        return;
    }
    if (row == NULL || row->kind != ROW_STACK)
    {
        return;
    }

    // A stack's notifications sit next to each other in card order, starting at the row's item.
    uint8_t buckets[STORE_MAX_ITEMS];
    uint8_t count = 0;
    for (uint8_t i = 0; i < row->count; i++)
    {
        const NotificationItem* item = notification_store_item(row->item + i);
        if (item != NULL)
        {
            buckets[count++] = item->bucket_id;
        }
    }
    const NotificationItem* first = notification_store_item(row->item);
    group_menu_show(first != NULL ? first->app_name : "", buckets, count);
}

// Fetching a message's full text while the list is still moving makes scrolling stutter, so wait until the
// selection rests for a moment.
#define PREFETCH_DELAY_MS 350
static AppTimer* prefetch_timer;

static void prefetch_selected(void* context)
{
    (void)context;
    prefetch_timer = NULL;
    if (list_selected_bucket != 0)
    {
        notification_store_want_details(list_selected_bucket, false);
    }
}

static void selection_changed(MenuLayer* layer, MenuIndex new_index, MenuIndex old_index, void* context)
{
    (void)layer;
    (void)old_index;
    (void)context;
    if (setting_selection)
    {
        return;
    }
    idle_handler_notify_user_interacted();
    list_selection_moved = true;
    list_selected_row = new_index.row;
    const NotificationItem* item = row_item(notification_store_row(new_index.row));
    list_selected_bucket = item != NULL ? item->bucket_id : 0;
    if (fold_first >= 0 && new_index.row != fold_header)
    {
        fold_finish(true);
    }
    if (item != NULL)
    {
        if (prefetch_timer != NULL)
        {
            app_timer_reschedule(prefetch_timer, PREFETCH_DELAY_MS);
        }
        else
        {
            prefetch_timer = app_timer_register(PREFETCH_DELAY_MS, prefetch_selected, NULL);
        }
    }
}

// ------------------------------------------------------------------------------------------------ list touch
#if HAS_TOUCH

#define LIST_FLING_DECELERATION 2600
#define LIST_FLING_MIN_MS 180
#define LIST_FLING_MAX_MS 900

static TouchGesture list_touch;
static int16_t list_drag_base;
static bool list_dragging;
static Animation* list_fling;
static int16_t list_fling_from;
static int16_t list_fling_to;

static int16_t list_content_height(void)
{
    return scroll_layer_get_content_size(menu_layer_get_scroll_layer(menu_layer)).h;
}

/** Round menus pad the content so the first and last rows can sit in the middle of the screen. */
static int16_t rows_height(void)
{
    int16_t total = 0;
    for (uint8_t i = 0; i < notification_store_row_count(); i++)
    {
        total += row_height_at(i);
    }
    return total;
}

static int16_t list_top_padding(void)
{
#if PBL_ROUND
    return round_space_above();
#else
    // Rectangular lists only pad below the last row.
    return 0;
#endif
}

/** The row at this distance from the top of the first row, -1 above it, the last row below the end. */
static int16_t row_at(const int16_t position)
{
    if (position < 0)
    {
        return -1;
    }
    int16_t top = 0;
    const uint8_t count = notification_store_row_count();
    for (uint8_t i = 0; i < count; i++)
    {
        top += row_height_at(i);
        if (position < top)
        {
            return i;
        }
    }
    return count > 0 ? count - 1 : -1;
}

static int16_t list_max_offset(void)
{
    const int16_t max = list_content_height() - PBL_DISPLAY_HEIGHT;
    return max > 0 ? max : 0;
}

static int16_t list_offset(void)
{
    return -scroll_layer_get_content_offset(menu_layer_get_scroll_layer(menu_layer)).y;
}

static void set_list_offset(const int16_t value)
{
    scroll_layer_set_content_offset(menu_layer_get_scroll_layer(menu_layer), GPoint(0, -value), false);
}

/** After the list comes to rest, highlight the row in the middle of the screen (without scrolling). */
static void select_row_at_center(void)
{
    if (menu_layer == NULL || notification_store_row_count() == 0)
    {
        return;
    }
    int16_t row = row_at(list_offset() + PBL_DISPLAY_HEIGHT / 2 - list_top_padding());
    if (row < 0)
    {
        row = 0;
    }
    menu_layer_set_selected_index(menu_layer, MenuIndex(0, row), MenuRowAlignNone, false);
}

static void list_fling_update(Animation* animation, const AnimationProgress progress)
{
    (void)animation;
    if (menu_layer == NULL)
    {
        return;
    }
    const int32_t range = (int32_t)list_fling_to - list_fling_from;
    set_list_offset(list_fling_from + (int16_t)((range * (int32_t)progress) / ANIMATION_NORMALIZED_MAX));
}

static void list_fling_stopped(Animation* animation, const bool finished, void* context)
{
    (void)finished;
    (void)context;
    if (animation == list_fling)
    {
        list_fling = NULL;
        select_row_at_center();
    }
}

static void stop_list_fling(void)
{
    Animation* running = list_fling;
    list_fling = NULL;
    if (running != NULL)
    {
        animation_unschedule(running);
    }
}

static void list_touch_down(void* context)
{
    (void)context;
    idle_handler_notify_user_interacted();
    stop_list_fling();
    list_drag_base = list_offset();
    list_dragging = false;
}

static void list_drag_moved(const int16_t dy, void* context)
{
    (void)context;
    list_dragging = true;
    int16_t value = list_drag_base - dy;
    const int16_t max = list_max_offset();
    if (value < 0)
    {
        value /= 3;
    }
    else if (value > max)
    {
        value = max + (value - max) / 3;
    }
    set_list_offset(value);
}

static void list_drag_ended(const int16_t dy, const int32_t velocity, void* context)
{
    (void)dy;
    (void)context;
    if (!list_dragging)
    {
        return;
    }
    list_dragging = false;

    const int32_t speed = velocity < 0 ? -velocity : velocity;
    int32_t travel = (speed * speed) / (2 * LIST_FLING_DECELERATION);
    if (velocity > 0)
    {
        travel = -travel;
    }
    const int16_t from = list_offset();
    int32_t target = from + travel;
    const int16_t max = list_max_offset();
    target = target < 0 ? 0 : (target > max ? max : target);

    uint32_t duration = (uint32_t)((speed * 1000) / LIST_FLING_DECELERATION);
    duration = duration < LIST_FLING_MIN_MS ? LIST_FLING_MIN_MS :
        (duration > LIST_FLING_MAX_MS ? LIST_FLING_MAX_MS : duration);

    if (target == from)
    {
        select_row_at_center();
        return;
    }

    static const AnimationImplementation implementation = {
        .update = list_fling_update,
    };
    list_fling_from = from;
    list_fling_to = (int16_t)target;
    list_fling = animation_create();
    if (list_fling == NULL)
    {
        set_list_offset((int16_t)target);
        select_row_at_center();
        return;
    }
    animation_set_implementation(list_fling, &implementation);
    animation_set_duration(list_fling, duration);
    animation_set_curve(list_fling, AnimationCurveEaseOut);
    animation_set_handlers(list_fling, (AnimationHandlers){.stopped = list_fling_stopped}, NULL);
    if (!animation_schedule(list_fling))
    {
        list_fling = NULL;
        set_list_offset((int16_t)target);
        select_row_at_center();
    }
}

/** Selects the row under the finger; -1 when there is none. */
static int16_t select_row_at_point(const GPoint point)
{
    const int16_t position = list_offset() + point.y - list_top_padding();
    if (position < 0 || position >= rows_height())
    {
        return -1;
    }
    const int16_t row = row_at(position);
    if (row >= 0)
    {
        menu_layer_set_selected_index(menu_layer, MenuIndex(0, row), MenuRowAlignNone, false);
    }
    return row;
}

static void list_tap(const GPoint point, void* context)
{
    (void)context;
    const int16_t row = select_row_at_point(point);
    if (row >= 0)
    {
        activate_row(row);
    }
}

static void list_long_press(const GPoint point, void* context)
{
    // The hold timer can outlive the list being on top (an alert's card may have opened meanwhile).
    if (window_stack_get_top_window() != list_window)
    {
        return;
    }
    const int16_t row = select_row_at_point(point);
    if (row >= 0)
    {
        MenuIndex index = MenuIndex(0, row);
        select_long_click(menu_layer, &index, context);
    }
}

static void list_swipe_back(void* context)
{
    (void)context;
    send_close_me();
}

static const TouchGestureHandlers list_touch_handlers = {
    .touch_down = list_touch_down,
    .tap = list_tap,
    .long_press = list_long_press,
    .drag_moved = list_drag_moved,
    .drag_ended = list_drag_ended,
    .swipe_back = list_swipe_back,
    .edge_swipe_up = NULL,
};

static void on_touch(const TouchEvent* event, void* context)
{
    (void)context;
    if (group_menu_handle_touch(event) || window_notification_action_list_handle_touch(event) ||
        detail_window_handle_touch(event))
    {
        return;
    }
    if (list_window == NULL || menu_layer == NULL || window_stack_get_top_window() != list_window ||
        notification_store_count() == 0 || waiting_for_launch_target)
    {
        return;
    }
    touch_gesture_feed(&list_touch, event, &list_touch_handlers, NULL);
}
#endif

static void sync_list_selection(void)
{
    if (menu_layer == NULL)
    {
        return;
    }
    // The rows changed underneath a running open/close: stop it where the list now is.
    fold_finish(false);
    menu_layer_reload_data(menu_layer);
    if (notification_store_row_count() > 0)
    {
        const int16_t index = selected_index();
        const NotificationItem* item = row_item(notification_store_row(index));
        if (item != NULL)
        {
            list_selected_bucket = item->bucket_id;
        }
        list_selected_row = index;
        // Only move when the selection actually moved, and then without re-centring: an update arriving while
        // you scroll must not make the list jump.
        if (menu_layer_get_selected_index(menu_layer).row != index)
        {
            setting_selection = true;
            menu_layer_set_selected_index(menu_layer, MenuIndex(0, index), MenuRowAlignNone, false);
            setting_selection = false;
        }
    }
}

static void draw_unreachable_phone_icon(GContext* ctx, const GPoint center)
{
    // A phone outline with a slash through it, drawn in the 2px stroke style of the PebbleOS system icons.
    graphics_context_set_stroke_color(ctx, theme_fg());
    graphics_context_set_stroke_width(ctx, 3);
    const GRect phone = GRect(center.x - 13, center.y - 21, 26, 42);
    graphics_draw_round_rect(ctx, phone, 4);
    graphics_draw_line(ctx, GPoint(phone.origin.x + 9, phone.origin.y + phone.size.h - 7),
                       GPoint(phone.origin.x + phone.size.w - 10, phone.origin.y + phone.size.h - 7));
    graphics_context_set_stroke_color(ctx, PBL_IF_COLOR_ELSE(GColorRed, GColorBlack));
    graphics_draw_line(ctx, GPoint(center.x - 21, center.y - 21), GPoint(center.x + 21, center.y + 21));
    graphics_context_set_stroke_width(ctx, 1);
}

static void draw_centered_message(GContext* ctx, const GRect bounds, const char* title, const char* body,
                                  const bool with_icon)
{
    const int16_t margin = 10;
    const GRect text_box = GRect(margin, 0, bounds.size.w - margin * 2, bounds.size.h);
    const GFont title_font = card_gothic(list_style.title_points, true);
    const GFont body_font = card_gothic(list_style.card_header_points, false);
    const int16_t icon_height = with_icon ? 50 : 0;
    const int16_t title_height = graphics_text_layout_get_content_size(title, title_font, text_box,
                                                                       GTextOverflowModeWordWrap,
                                                                       GTextAlignmentCenter).h;
    const int16_t body_height = body != NULL ?
        graphics_text_layout_get_content_size(body, body_font, text_box, GTextOverflowModeWordWrap,
                                              GTextAlignmentCenter).h : 0;
    int16_t y = (bounds.size.h - (icon_height + title_height + body_height + 4)) / 2;

    if (with_icon)
    {
        draw_unreachable_phone_icon(ctx, GPoint(bounds.size.w / 2, y + 22));
        y += icon_height;
    }

    graphics_context_set_text_color(ctx, theme_fg());
    graphics_draw_text(ctx, title, title_font, GRect(text_box.origin.x, y, text_box.size.w, title_height + 4),
                       GTextOverflowModeWordWrap, GTextAlignmentCenter, NULL);
    y += title_height + 4;
    if (body != NULL)
    {
        graphics_draw_text(ctx, body, body_font, GRect(text_box.origin.x, y, text_box.size.w, body_height + 4),
                           GTextOverflowModeWordWrap, GTextAlignmentCenter, NULL);
    }
}

static bool quiet_start;

static void empty_layer_update(Layer* layer, GContext* ctx)
{
    const GRect bounds = layer_get_bounds(layer);
    graphics_context_set_fill_color(ctx, theme_bg());
    graphics_fill_rect(ctx, bounds, 0, GCornerNone);

    switch (phone_state)
    {
    case PhoneStateWaiting:
        if (!quiet_start)
        {
            draw_centered_message(ctx, bounds, "Loading...", NULL, false);
        }
        break;
    case PhoneStateAnswered:
        if (notification_store_is_live())
        {
            draw_centered_message(ctx, bounds, "No Notifications", NULL, false);
        }
        else if (!quiet_start)
        {
            // Answered, first notifications still on the way.
            draw_centered_message(ctx, bounds, "Loading...", NULL, false);
        }
        break;
    case PhoneStateListenerUnavailable:
        draw_centered_message(ctx, bounds, "Waiting for Notifications",
                              "Check notification access in the phone app.", false);
        break;
    case PhoneStateUnreachable:
        if (!connection_service_peek_pebble_app_connection())
        {
            draw_centered_message(ctx, bounds, "Phone Disconnected",
                                  "Connect your phone to see notifications.", true);
        }
        else
        {
            draw_centered_message(ctx, bounds, "Phone App Not Responding",
                                  "Open Notification Sync on your phone and finish its setup.", true);
        }
        break;
    }
}

static void set_phone_state(const PhoneState state)
{
    phone_state = state;
    if (empty_layer != NULL)
    {
        layer_mark_dirty(empty_layer);
    }
    if (menu_layer != NULL)
    {
        layer_mark_dirty(menu_layer_get_layer(menu_layer));
    }
}

static AppTimer* quiet_start_timer = NULL;

static void on_quiet_start_over(void* context)
{
    (void)context;
    quiet_start_timer = NULL;
    quiet_start = false;
    if (empty_layer != NULL)
    {
        layer_mark_dirty(empty_layer);
    }
}

static void on_phone_timeout(void* context)
{
    (void)context;
    phone_timeout_timer = NULL;
    if (phone_state == PhoneStateWaiting)
    {
        set_phone_state(PhoneStateUnreachable);
    }
}

void window_notification_ui_on_listener_unavailable(void)
{
    set_phone_state(PhoneStateListenerUnavailable);
}

void window_notification_ui_on_phone_answered(void)
{
    if (phone_timeout_timer != NULL)
    {
        app_timer_cancel(phone_timeout_timer);
        phone_timeout_timer = NULL;
    }
    set_phone_state(PhoneStateAnswered);
}

static void splash_layer_update(Layer* layer, GContext* ctx)
{
    // Plain background while the phone hands us the notification, so nothing flashes before the card appears.
    graphics_context_set_fill_color(ctx, theme_bg());
    graphics_fill_rect(ctx, layer_get_bounds(layer), 0, GCornerNone);
}

// ------------------------------------------------------------------------------------------------ detail

static void on_popup_seen_timer(void* context)
{
    (void)context;
    popup_seen_timer = NULL;
    popup_queue_mark_seen(detail_window_current_bucket());
}

static void cancel_popup_seen_timer(void)
{
    if (popup_seen_timer != NULL)
    {
        app_timer_cancel(popup_seen_timer);
        popup_seen_timer = NULL;
    }
}

static void restart_popup_seen_timer(void)
{
    cancel_popup_seen_timer();
    // Also outside pop-up sessions: alerts held away from the list queue up the same way.
    popup_seen_timer = app_timer_register(POPUP_SEEN_MS, on_popup_seen_timer, NULL);
}

static void cancel_pending_alert(void);

// Back walks through every notification that alerted and wasn't seen, oldest first.
static bool show_next_unseen(void)
{
    const uint8_t current = detail_window_current_bucket();
    popup_queue_mark_seen(current);
    const uint8_t next = popup_queue_next(current);
    if (next == 0)
    {
        return false;
    }
    if (next == pending_alert_bucket)
    {
        cancel_pending_alert();
    }
    open_detail(next, true);
    return true;
}

static void on_detail_back(void)
{
    if (popup_session)
    {
        if (!show_next_unseen())
        {
            send_close_me_without_animation();
        }
        return;
    }

    // Alerts held while away from the list are queued too, so this also shows them, oldest first.
    if (show_next_unseen())
    {
        return;
    }

    const uint8_t bucket = detail_window_current_bucket();
    if (bucket != 0)
    {
        list_selected_bucket = bucket;
    }
    detail_window_close(true);
    sync_list_selection();
}

static void on_detail_emptied(void)
{
    if (popup_session)
    {
        send_close_me_without_animation();
        return;
    }
    detail_window_close(true);
    sync_list_selection();
    update_layer_visibility();
}

static void on_detail_card_shown(const uint8_t bucket_id)
{
    notification_store_mark_seen(bucket_id);
    restart_popup_seen_timer();
    list_selected_bucket = bucket_id;
    notification_image_request(bucket_id);
    if (bucket_id == launch_target_bucket && deferred_vibration_segments > 0)
    {
        flush_deferred_vibration();
    }
}

static void on_detail_interacted(void)
{
    idle_handler_notify_user_interacted();
    unacknowledged_alert_bucket = 0;
    popup_queue_mark_seen(detail_window_current_bucket());
}

static const DetailCallbacks detail_callbacks = {
    .back_pressed = on_detail_back,
    .emptied = on_detail_emptied,
    .card_shown = on_detail_card_shown,
    .interacted = on_detail_interacted,
};

static void open_detail(const uint8_t bucket_id, const bool animated)
{
    if (detail_window_is_open())
    {
        detail_window_show_bucket(bucket_id);
    }
    else
    {
        detail_window_open(bucket_id, animated);
    }
    update_layer_visibility();
}

// ------------------------------------------------------------------------------------------------ phone launch

static void cancel_launch_timeout(void)
{
    if (launch_timeout_timer != NULL)
    {
        app_timer_cancel(launch_timeout_timer);
        launch_timeout_timer = NULL;
    }
}

static bool is_loaded(const uint8_t bucket_id)
{
    const NotificationItem* item = notification_store_item_by_bucket(bucket_id);
    return item != NULL && item->loaded;
}

static uint8_t pick_launch_target(const bool may_wait)
{
    if (launch_target_bucket != 0)
    {
        const NotificationItem* item = notification_store_item_by_bucket(launch_target_bucket);
        if (item != NULL && item->loaded)
        {
            return launch_target_bucket;
        }
        if (may_wait && bucket_sync_is_currently_syncing)
        {
            // It may still be on its way.
            return 0;
        }
    }

    // Fall back to the newest unread notification, then simply the newest one.
    const uint8_t newest_unread = notification_store_newest(true);
    return newest_unread != 0 ? newest_unread : notification_store_newest(false);
}

static void finish_phone_launch(const bool may_wait)
{
    if (!waiting_for_launch_target || close_after_sync)
    {
        // Background sync launches only refresh data and close again; nothing to show.
        return;
    }

    if (may_wait && !notification_store_is_live())
    {
        // Notifications only show once this session's sync from the phone is in.
        return;
    }

    // The oldest that buzzed first, so a burst shows in the order it arrived.
    uint8_t target = popup_queue_oldest(is_loaded);
    if (target == 0)
    {
        target = pick_launch_target(may_wait);
    }
    if (target == 0)
    {
        if ((!may_wait || !bucket_sync_is_currently_syncing) && notification_store_count() == 0)
        {
            // Nothing to show (it was dismissed on the phone before we got here).
            waiting_for_launch_target = false;
            cancel_launch_timeout();
            send_close_me_without_animation();
        }
        return;
    }

    waiting_for_launch_target = false;
    cancel_launch_timeout();
    launch_target_bucket = target;
    unacknowledged_alert_bucket = target;
    popup_queue_add(target);
    open_detail(target, false);
    if (detail_window_current_bucket() == target)
    {
        flush_deferred_vibration();
    }
}

static void on_launch_timeout(void* context)
{
    (void)context;
    launch_timeout_timer = NULL;
    if (!waiting_for_launch_target)
    {
        return;
    }

    if (notification_store_count() == 0)
    {
        // Phone never answered and we have nothing stored: fall back to the plain list.
        waiting_for_launch_target = false;
        popup_session = false;
        update_layer_visibility();
        flush_deferred_vibration();
        return;
    }

    finish_phone_launch(false);
}

static void try_finish_phone_launch(void)
{
    finish_phone_launch(true);
}

void window_notification_ui_open_phone_launch_detail(const uint8_t bucket_id)
{
    if (!popup_session)
    {
        return;
    }
    launch_target_bucket = bucket_id;
    try_finish_phone_launch();
}

// ------------------------------------------------------------------------------------------------ alerts

static void cancel_pending_alert(void)
{
    pending_alert_bucket = 0;
    pending_alert_was_held = false;
    pending_alert_held_away = false;
    if (pending_alert_timer != NULL)
    {
        app_timer_cancel(pending_alert_timer);
        pending_alert_timer = NULL;
    }
}

static bool should_hold_alert(void)
{
    return window_notification_data.menu_displayed || idle_handler_should_keep_current_notification();
}

static void schedule_alert_retry(void);

static void deliver_alert(void)
{
    const uint8_t bucket = pending_alert_bucket;
    if (bucket == 0)
    {
        return;
    }

    const NotificationItem* item = notification_store_item_by_bucket(bucket);
    if (item == NULL || !item->loaded)
    {
        cancel_pending_alert();
        return;
    }

    const bool list_on_top = window_stack_get_top_window() == list_window;
    const AlertDecision decision =
        alert_decision(should_hold_alert(), popup_session, list_on_top, pending_alert_held_away);
    if (decision == ALERT_DROP)
    {
        cancel_pending_alert();
        // The list already shows them, so Back from a card opened later shouldn't bring them up.
        popup_queue_clear();
        return;
    }
    if (decision == ALERT_HOLD)
    {
        pending_alert_was_held = true;
        pending_alert_held_away = pending_alert_held_away || !list_on_top;
        schedule_alert_retry();
        return;
    }

    // The full vibration played on arrival; a tap marks the late screen switch so it doesn't feel random.
    if (pending_alert_was_held && notification_vibration_allowed())
    {
        vibes_short_pulse();
    }
    cancel_pending_alert();
    open_detail(bucket, true);
    // A repeat alert for the card already on screen shows no new card, so time it from here too.
    restart_popup_seen_timer();
}

static void on_alert_timer(void* context)
{
    (void)context;
    pending_alert_timer = NULL;
    deliver_alert();
}

static void schedule_alert_retry(void)
{
    if (pending_alert_timer != NULL)
    {
        return;
    }
    uint32_t wait = idle_handler_ms_until_current_notification_release();
    if (wait < ALERT_RETRY_MS)
    {
        wait = ALERT_RETRY_MS;
    }
    pending_alert_timer = app_timer_register(wait, on_alert_timer, NULL);
}

// In a pop-up session this also queues every changed unread notification as unseen, oldest first.
static uint8_t newest_changed_unread(void)
{
    uint8_t best = 0;
    time_t best_time = 0;
    for (unsigned i = last_changed_count; i > 0; i--)
    {
        const NotificationItem* item = notification_store_item_by_bucket(last_changed[i - 1]);
        if (item == NULL || !item->unread || !item->loaded)
        {
            continue;
        }
        if (popup_session)
        {
            popup_queue_add(item->bucket_id);
        }
        // >= because the walk is backwards: ties still go to the first changed bucket.
        if (best == 0 || item->receive_time >= best_time)
        {
            best = item->bucket_id;
            best_time = item->receive_time;
        }
    }
    return best;
}

void window_notification_ui_play_or_defer_vibration(const uint32_t* durations, const uint32_t num_segments,
                                                    const uint8_t* bucket_ids, const uint16_t bucket_count)
{
    // Every alert is queued in the order it buzzed: the screen shows the oldest unseen, Back the next.
    for (uint16_t i = 0; i < bucket_count; i++)
    {
        popup_queue_add(bucket_ids[i]);
    }

    if (waiting_for_launch_target)
    {
        // A launch bucket the phone already sent with the hello stays the fallback target.
        if (launch_target_bucket == 0 && bucket_count > 0)
        {
            launch_target_bucket = bucket_ids[0];
        }
        // Vibrate when the notification is actually on screen, like a PebbleOS popup.
        const uint32_t copied = num_segments < MAX_DEFERRED_VIBE_SEGMENTS ? num_segments : MAX_DEFERRED_VIBE_SEGMENTS;
        memcpy(deferred_vibration, durations, copied * sizeof(uint32_t));
        deferred_vibration_segments = copied;
        return;
    }

    play_vibration(durations, num_segments);

    // A vibration means "this is a new notification the user should see" (muted/silent ones never
    // vibrate). Without word from the phone on which one buzzed, guess the newest such notification.
    if (popup_queue_oldest(is_loaded) == 0)
    {
        const uint8_t guess = newest_changed_unread();
        popup_queue_add(guess != 0 ? guess : notification_store_newest(true));
    }
    const uint8_t target = popup_queue_oldest(is_loaded);
    if (target == 0)
    {
        return;
    }

    const uint8_t current = detail_window_is_open() ? detail_window_current_bucket() : 0;
    if (current != 0 && popup_queue_contains(current))
    {
        // The card on screen hasn't been seen yet: it stays, and the new alert waits its turn for Back.
        for (uint16_t i = 0; i < bucket_count; i++)
        {
            if (bucket_ids[i] == current)
            {
                restart_popup_seen_timer();
            }
        }
        return;
    }

    unacknowledged_alert_bucket = target;
    cancel_pending_alert();
    pending_alert_bucket = target;
    deliver_alert();
}

static void list_window_appear(Window* window)
{
    (void)window;
    if (popup_session || !pending_alert_held_away)
    {
        return;
    }
    // Right away, but from a timer so the card isn't pushed in the middle of the list's own transition.
    if (pending_alert_timer != NULL)
    {
        app_timer_cancel(pending_alert_timer);
    }
    pending_alert_timer = app_timer_register(0, on_alert_timer, NULL);
}

void window_notification_ui_on_menu_closed(void)
{
    if (pending_alert_bucket != 0 && pending_alert_timer == NULL)
    {
        schedule_alert_retry();
    }
}

void window_notification_ui_on_dismiss_sent(const uint8_t bucket_id)
{
    // Like a PebbleOS popup: dismissing the notification the app was opened for ends the session.
    if (popup_session && bucket_id == launch_target_bucket)
    {
        exit_when_gone_bucket = bucket_id;
    }
    notification_store_hide(bucket_id);
}

bool window_notification_ui_is_popup_session(void)
{
    return popup_session;
}

// ------------------------------------------------------------------------------------------------ store events

static bool in_store(const uint8_t bucket_id)
{
    return notification_store_index_of(bucket_id) >= 0;
}

static void on_list_changed(const uint8_t* changed, const uint8_t changed_count)
{
    popup_queue_retain(in_store);
    uint8_t unseen_after_exit = 0;
    if (exit_when_gone_bucket != 0 && !in_store(exit_when_gone_bucket))
    {
        exit_when_gone_bucket = 0;
        unseen_after_exit = popup_queue_next(0);
        if (unseen_after_exit == 0)
        {
            send_close_me_without_animation();
            return;
        }
    }

    last_changed_count = changed_count < sizeof(last_changed) ? changed_count : sizeof(last_changed);
    memcpy(last_changed, changed, last_changed_count);

    if (pending_alert_bucket != 0 && notification_store_index_of(pending_alert_bucket) < 0)
    {
        cancel_pending_alert();
    }
    if (unacknowledged_alert_bucket != 0 && notification_store_index_of(unacknowledged_alert_bucket) < 0)
    {
        unacknowledged_alert_bucket = 0;
    }

    detail_window_on_list_changed(changed, changed_count);
    if (unseen_after_exit != 0)
    {
        open_detail(unseen_after_exit, true);
    }
    notification_image_on_list_changed();
    if (detail_window_is_open())
    {
        notification_image_request(detail_window_current_bucket());
    }
    sync_list_selection();
    update_app_glance();
    try_finish_phone_launch();
    update_layer_visibility();
    idle_handler_notify_notifications_updated();
}

static void on_details_changed(const uint8_t bucket_id)
{
    detail_window_on_details_changed(bucket_id);
    if (menu_layer != NULL && !detail_window_is_open())
    {
        layer_mark_dirty(menu_layer_get_layer(menu_layer));
    }
}

// Settings bucket layout (phone: WatchSyncerImpl.syncPreferences): flags, auto close (2), interaction timeout (2),
// text size, two unused bytes (were sender and message bold).
#define SETTINGS_FLAGS_INDEX 0
#define SETTINGS_FLAG_NEWEST_SECTION_FIRST 0x10
#define SETTINGS_TEXT_SIZE_INDEX 5
#define SETTINGS_THEME_INDEX 8
#define SETTINGS_SECTIONS_INDEX 9
#define SETTINGS_STACKS_INDEX 10
// 11-12: auto close after a manual open (idle_handler.c).
#define SETTINGS_LIST_FLAGS_INDEX 13
#define SETTINGS_HIGHLIGHT_INDEX 14
#define SETTINGS_STACKS_OPEN_FLAG 0x01
#define SETTINGS_WRAP_NAVIGATION_FLAG 0x08
// Same auto-repeat interval as PebbleOS's own MenuLayer.
#define LIST_BUTTON_REPEAT_MS 100

// The MenuLayer's own button handling, kept so wrap-around only replaces up and down.
static ClickConfigProvider menu_click_config_provider;
static void* menu_click_config_context;
static bool list_wraps;

static bool list_row_is_notification(const int16_t row)
{
    return row_item(notification_store_row(row)) != NULL;
}

static void list_step(ClickRecognizerRef recognizer, const bool up)
{
    wrap_navigation_step(menu_layer, recognizer, up, (int16_t)notification_store_row_count(), list_row_is_notification);
}

static void list_up_click(ClickRecognizerRef recognizer, void* context)
{
    (void)context;
    list_step(recognizer, true);
}

static void list_down_click(ClickRecognizerRef recognizer, void* context)
{
    (void)context;
    list_step(recognizer, false);
}

static void wrapping_list_click_config(void* context)
{
    menu_click_config_provider(context);
    window_single_repeating_click_subscribe(BUTTON_ID_UP, LIST_BUTTON_REPEAT_MS, list_up_click);
    window_single_repeating_click_subscribe(BUTTON_ID_DOWN, LIST_BUTTON_REPEAT_MS, list_down_click);
}

static void apply_list_wrap(void)
{
    if (list_window == NULL || menu_click_config_provider == NULL)
    {
        return;
    }
    window_set_click_config_provider_with_context(
        list_window, list_wraps ? wrapping_list_click_config : menu_click_config_provider, menu_click_config_context);
}

static void apply_list_colors(void)
{
    if (menu_layer == NULL)
    {
        return;
    }
    menu_layer_set_normal_colors(menu_layer, theme_bg(), theme_fg());
    // Black and white watches highlight with the text colour: black in light mode, white in dark mode.
    menu_layer_set_highlight_colors(menu_layer, list_highlight_color(),
                                    PBL_IF_COLOR_ELSE(GColorWhite, theme_bg()));
    if (list_window != NULL)
    {
        window_set_background_color(list_window, theme_bg());
    }
    layer_mark_dirty(menu_layer_get_layer(menu_layer));
    if (empty_layer != NULL)
    {
        layer_mark_dirty(empty_layer);
    }
}

// Theme setting from the phone: light, dark, or follow the watch's own Dark Mode (where the watch can tell us).
#define THEME_LIGHT 0
#define THEME_DARK 1
#define THEME_MATCH_WATCH 2

static bool following_watch_theme;

static void restyle(void)
{
    apply_list_colors();
    sync_list_selection();
    update_layer_visibility();
    detail_window_on_style_changed();
}

static void on_watch_dark_mode_changed(const bool is_dark)
{
    if (!following_watch_theme || theme_is_dark() == is_dark)
    {
        return;
    }
    theme_set_dark(is_dark);
    restyle();
}

static void apply_theme_setting(const uint8_t setting)
{
    const bool follow = setting == THEME_MATCH_WATCH && system_dark_mode_available();
    if (follow != following_watch_theme)
    {
        if (follow)
        {
            system_dark_mode_subscribe(on_watch_dark_mode_changed);
        }
        else
        {
            system_dark_mode_unsubscribe();
        }
        following_watch_theme = follow;
    }
    // Watches that can't report Dark Mode stay light when set to match.
    theme_set_dark(follow ? system_dark_mode_peek() : setting == THEME_DARK);
}

static void load_text_size(void)
{
    uint8_t config[SETTINGS_HIGHLIGHT_INDEX + 1];
    memset(config, 0, sizeof(config));
    config[SETTINGS_TEXT_SIZE_INDEX] = TEXT_SIZE_MATCH_WATCH;
    config[SETTINGS_THEME_INDEX] = THEME_MATCH_WATCH;
    config[SETTINGS_SECTIONS_INDEX] = 0;
    config[SETTINGS_STACKS_INDEX] = 0;
    const uint8_t size = bucket_sync_get_bucket_size(1);
    if (size > SETTINGS_TEXT_SIZE_INDEX)
    {
        bucket_sync_load_bucket_limited(1, config, size < sizeof(config) ? size : sizeof(config));
    }
    const uint8_t text_size = text_size_resolve(config[SETTINGS_TEXT_SIZE_INDEX], preferred_content_size());
    const TextStyle style = text_style(text_size, PBL_IF_ROUND_ELSE(true, false));
    card_set_text_style(&style);
    const bool heights_changed = style.cell_height != list_style.cell_height;
    list_style = style;
    if (heights_changed && menu_layer != NULL)
    {
        menu_layer_reload_data(menu_layer);
    }
    apply_theme_setting(config[SETTINGS_THEME_INDEX]);
    theme_set_list_highlight(config[SETTINGS_HIGHLIGHT_INDEX]);
    notification_store_set_grouping(config[SETTINGS_SECTIONS_INDEX] != 0, config[SETTINGS_STACKS_INDEX] != 0,
                                    (config[SETTINGS_FLAGS_INDEX] & SETTINGS_FLAG_NEWEST_SECTION_FIRST) != 0,
                                    (config[SETTINGS_LIST_FLAGS_INDEX] & SETTINGS_STACKS_OPEN_FLAG) != 0);
    list_wraps = (config[SETTINGS_FLAGS_INDEX] & SETTINGS_WRAP_NAVIGATION_FLAG) != 0;
    group_menu_set_settings_flags(config[SETTINGS_FLAGS_INDEX]);
    wrap_navigation_set_enabled(list_wraps);
    apply_list_wrap();
    restyle();
}

static void on_settings_changed(void)
{
    idle_handler_register_timers();
    load_text_size();
}

static const StoreListener store_listener = {
    .list_changed = on_list_changed,
    .details_changed = on_details_changed,
    .settings_changed = on_settings_changed,
};

// ------------------------------------------------------------------------------------------------ window

static void window_load(Window* window)
{
    Layer* root = window_get_root_layer(window);
    const GRect bounds = layer_get_bounds(root);

    menu_layer = menu_layer_create(bounds);
    menu_layer_set_callbacks(menu_layer, NULL, (MenuLayerCallbacks){
        .get_num_rows = get_num_rows,
        .get_cell_height = get_cell_height,
        .draw_row = draw_row,
        .select_click = select_click,
        .select_long_click = select_long_click,
        .selection_changed = selection_changed,
#if PBL_ROUND
        .get_header_height = get_header_height,
        .draw_header = draw_header,
        .selection_will_change = selection_will_change,
#endif
    });
#if PBL_ROUND
    menu_layer_set_center_focused(menu_layer, false);
    menu_layer_pad_bottom_enable(menu_layer, false);
#endif
    apply_list_colors();
    menu_layer_set_click_config_onto_window(menu_layer, window);
    menu_click_config_provider = window_get_click_config_provider(window);
    menu_click_config_context = window_get_click_config_context(window);
    apply_list_wrap();
    layer_add_child(root, menu_layer_get_layer(menu_layer));

    empty_layer = layer_create(bounds);
    layer_set_update_proc(empty_layer, empty_layer_update);
    layer_add_child(root, empty_layer);

    splash_layer = layer_create(bounds);
    layer_set_update_proc(splash_layer, splash_layer_update);
    layer_add_child(root, splash_layer);

#if HAS_TOUCH
    window_set_touch_bridge_disabled(window, true);
    touch_gesture_reset(&list_touch);
    if (touch_service_is_enabled())
    {
        touch_service_subscribe(on_touch, NULL);
    }
#endif

    window_notification_data.active = true;
    window_notification_action_list_init(window);
    sync_list_selection();
    update_layer_visibility();
}

static void window_unload(Window* window)
{
    if (following_watch_theme)
    {
        system_dark_mode_unsubscribe();
        following_watch_theme = false;
    }
    cancel_pending_alert();
    cancel_popup_seen_timer();
    popup_queue_clear();
    menu_click_config_provider = NULL;
    menu_click_config_context = NULL;
    cancel_launch_timeout();
    if (phone_timeout_timer != NULL)
    {
        app_timer_cancel(phone_timeout_timer);
        phone_timeout_timer = NULL;
    }
    if (quiet_start_timer != NULL)
    {
        app_timer_cancel(quiet_start_timer);
        quiet_start_timer = NULL;
    }
    quiet_start = false;
#if HAS_TOUCH
    touch_service_unsubscribe();
#endif
    fold_finish(false);
    if (prefetch_timer != NULL)
    {
        app_timer_cancel(prefetch_timer);
        prefetch_timer = NULL;
    }
#if HAS_TOUCH
    stop_list_fling();
#endif
#if !PBL_ROUND
    text_scroll_stop();
#endif
#if HAS_TOUCH
    touch_gesture_reset(&list_touch);
#endif
    detail_window_close(false);
    notification_image_clear();
    app_icon_clear();
    window_notification_action_list_deinit();

    menu_layer_destroy(menu_layer);
    layer_destroy(empty_layer);
    layer_destroy(splash_layer);
    menu_layer = NULL;
    empty_layer = NULL;
    splash_layer = NULL;

    window_notification_data.active = false;
    notification_store_set_listener(NULL);
    card_unload_icons();
    window_destroy(window);
    list_window = NULL;
}

static void on_app_icon_changed(void)
{
    if (menu_layer != NULL)
    {
        layer_mark_dirty(menu_layer_get_layer(menu_layer));
    }
    detail_window_on_image_changed(0);
}

void window_notification_show()
{
    list_window = window_create();
    if (list_window == NULL)
    {
        vibes_double_pulse();
        return;
    }

    popup_session = launched_by_phone();
    waiting_for_launch_target = popup_session;
    launch_target_bucket = 0;
    deferred_vibration_segments = 0;

    detail_window_set_callbacks(&detail_callbacks);
    notification_store_set_listener(&store_listener);
    notification_image_set_listener(detail_window_on_image_changed);
    app_icon_set_listener(on_app_icon_changed);
    load_text_size();

    window_set_background_color(list_window, theme_bg());
    window_set_window_handlers(list_window, (WindowHandlers){
        .load = window_load,
        .appear = list_window_appear,
        .unload = window_unload,
    });
    window_stack_push(list_window, !popup_session);

    if (popup_session)
    {
        launch_timeout_timer = app_timer_register(PHONE_LAUNCH_TIMEOUT_MS, on_launch_timeout, NULL);
    }
    if (phone_state == PhoneStateWaiting)
    {
        if (connection_service_peek_pebble_app_connection())
        {
            phone_timeout_timer = app_timer_register(PHONE_ANSWER_TIMEOUT_MS, on_phone_timeout, NULL);
        }
        else
        {
            phone_state = PhoneStateUnreachable;
        }
    }
    if (phone_state == PhoneStateWaiting)
    {
        quiet_start = true;
        quiet_start_timer = app_timer_register(QUIET_START_MS, on_quiet_start_over, NULL);
    }
    idle_handler_register_timers();
}
