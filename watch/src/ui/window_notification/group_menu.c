#include "group_menu.h"
#include "../../connection/packets.h"
#include "../theme.h"
#include "card.h"
#include "group_actions.h"
#include "idle_handler.h"
#include "touch_gesture.h"
#include "wrap_navigation.h"

// A list of up to 60 notifications can sit in one stack.
#define MAX_GROUP_BUCKETS 60
#define TITLE_SIZE 48
#define SEND_RETRY_MS 250
#define SEND_ATTEMPTS 8
#define HEADER_HEIGHT 22
#define ROW_PADDING 4
#define ROW_MIN_HEIGHT 32
#define TEXT_INSET PBL_IF_ROUND_ELSE(36, 6)
#define TEXT_ALIGNMENT PBL_IF_ROUND_ELSE(GTextAlignmentCenter, GTextAlignmentLeft)
// Same auto-repeat interval as PebbleOS's own MenuLayer.
#define BUTTON_REPEAT_MS 100
// Finger travel that moves the selection one row (touch).
#define DRAG_STEP_PX 24

static uint8_t settings_flags;

static Window* window;
static MenuLayer* menu_layer;
static ClickConfigProvider menu_click_config_provider;
// Room for the app name plus " (255)".
static char header[TITLE_SIZE + 8];
static char app[TITLE_SIZE];
static uint8_t buckets[MAX_GROUP_BUCKETS];
static uint8_t bucket_count;
static uint8_t kinds[GROUP_ACTION_COUNT];
static uint8_t kind_count;
static uint8_t pending_kind;
static uint8_t attempts_left;
static AppTimer* retry_timer;
#if HAS_TOUCH
static TouchGesture touch;
static int16_t drag_steps;
#endif

void group_menu_set_settings_flags(const uint8_t flags)
{
    settings_flags = flags;
}

static GFont row_font(void)
{
    // The list's title font, so the menu follows the text size setting.
    return card_gothic(card_text_style()->title_points, true);
}

static void row_title(const uint16_t row, char* out, const size_t size)
{
    group_actions_title(kinds[row], app, out, size);
}

static uint16_t get_num_rows(MenuLayer* layer, uint16_t section, void* context)
{
    (void)layer;
    (void)section;
    (void)context;
    return kind_count;
}

static int16_t get_cell_height(MenuLayer* layer, MenuIndex* index, void* context)
{
    (void)context;
    char title[TITLE_SIZE];
    row_title(index->row, title, sizeof(title));
    const int16_t width = layer_get_bounds(menu_layer_get_layer(layer)).size.w - 2 * TEXT_INSET;
    const GSize size = graphics_text_layout_get_content_size(title, row_font(), GRect(0, 0, width, 200),
                                                             GTextOverflowModeWordWrap, TEXT_ALIGNMENT);
    const int16_t height = size.h + 2 * ROW_PADDING;
    return height < ROW_MIN_HEIGHT ? ROW_MIN_HEIGHT : height;
}

static void draw_row(GContext* ctx, const Layer* cell_layer, MenuIndex* index, void* context)
{
    (void)context;
    char title[TITLE_SIZE];
    row_title(index->row, title, sizeof(title));
    const GRect bounds = layer_get_bounds(cell_layer);
    // The system font sits low in its box; lift it so the padding looks even.
    graphics_draw_text(ctx, title, row_font(),
                       GRect(TEXT_INSET, ROW_PADDING - 5, bounds.size.w - 2 * TEXT_INSET, bounds.size.h),
                       GTextOverflowModeWordWrap, TEXT_ALIGNMENT, NULL);
}

static int16_t get_header_height(MenuLayer* layer, uint16_t section, void* context)
{
    (void)layer;
    (void)section;
    (void)context;
    return HEADER_HEIGHT;
}

static void draw_header(GContext* ctx, const Layer* cell_layer, uint16_t section, void* context)
{
    (void)section;
    (void)context;
    const GRect bounds = layer_get_bounds(cell_layer);
    graphics_context_set_text_color(ctx, theme_fg());
    graphics_draw_text(ctx, header, fonts_get_system_font(FONT_KEY_GOTHIC_14_BOLD),
                       GRect(TEXT_INSET, 1, bounds.size.w - 2 * TEXT_INSET, HEADER_HEIGHT),
                       GTextOverflowModeTrailingEllipsis, PBL_IF_ROUND_ELSE(GTextAlignmentCenter, GTextAlignmentLeft),
                       NULL);
}

static void close_menu(void)
{
    if (window != NULL)
    {
        window_stack_remove(window, true);
    }
}

static void try_send(void* context)
{
    (void)context;
    retry_timer = NULL;
    if (send_group_action(pending_kind, buckets, bucket_count))
    {
        vibes_short_pulse();
        close_menu();
        return;
    }
    // The outbox is busy with another message; it frees up shortly.
    if (--attempts_left == 0)
    {
        vibes_double_pulse();
        return;
    }
    retry_timer = app_timer_register(SEND_RETRY_MS, try_send, NULL);
}

static void select_click(MenuLayer* layer, MenuIndex* index, void* context)
{
    (void)layer;
    (void)context;
    idle_handler_notify_user_interacted();
    if (retry_timer != NULL)
    {
        return;
    }
    pending_kind = kinds[index->row];
    attempts_left = SEND_ATTEMPTS;
    try_send(NULL);
}

static void step(ClickRecognizerRef recognizer, const bool up)
{
    idle_handler_notify_user_interacted();
    wrap_navigation_step(menu_layer, recognizer, up, kind_count, NULL);
}

static void up_click(ClickRecognizerRef recognizer, void* context)
{
    (void)context;
    step(recognizer, true);
}

static void down_click(ClickRecognizerRef recognizer, void* context)
{
    (void)context;
    step(recognizer, false);
}

static void click_config(void* context)
{
    menu_click_config_provider(context);
    window_single_repeating_click_subscribe(BUTTON_ID_UP, BUTTON_REPEAT_MS, up_click);
    window_single_repeating_click_subscribe(BUTTON_ID_DOWN, BUTTON_REPEAT_MS, down_click);
}

// ------------------------------------------------------------------------------------------------ touch
#if HAS_TOUCH

static void touch_down(void* context)
{
    (void)context;
    idle_handler_notify_user_interacted();
    drag_steps = 0;
}

// At most four rows: a drag steps the selection, so the MenuLayer keeps doing its own (round: centred) scrolling.
static void touch_drag_moved(const int16_t dy, void* context)
{
    (void)context;
    const int16_t steps = -dy / DRAG_STEP_PX;
    while (drag_steps != steps)
    {
        const bool up = steps < drag_steps;
        drag_steps += up ? -1 : 1;
        menu_layer_set_selected_next(menu_layer, up, MenuRowAlignCenter, true);
    }
}

static void touch_tap(const GPoint point, void* context)
{
    (void)context;
    // Screen to content: rows follow the section header in the MenuLayer's scroll content.
    int16_t position = point.y - scroll_layer_get_content_offset(menu_layer_get_scroll_layer(menu_layer)).y -
        HEADER_HEIGHT;
    for (uint16_t row = 0; row < kind_count && position >= 0; row++)
    {
        MenuIndex index = MenuIndex(0, row);
        position -= get_cell_height(menu_layer, &index, NULL);
        if (position < 0)
        {
            menu_layer_set_selected_index(menu_layer, index, MenuRowAlignNone, false);
            select_click(menu_layer, &index, NULL);
        }
    }
}

static void touch_swipe_back(void* context)
{
    (void)context;
    close_menu();
}

bool group_menu_handle_touch(const TouchEvent* event)
{
    if (window == NULL || window_stack_get_top_window() != window)
    {
        return false;
    }
    static const TouchGestureHandlers handlers = {
        .touch_down = touch_down,
        .tap = touch_tap,
        .drag_moved = touch_drag_moved,
        .swipe_back = touch_swipe_back,
    };
    touch_gesture_feed(&touch, event, &handlers, NULL);
    return true;
}
#endif

static void window_load(Window* loaded)
{
    Layer* root = window_get_root_layer(loaded);
    window_set_background_color(loaded, theme_bg());

    menu_layer = menu_layer_create(layer_get_bounds(root));
    menu_layer_set_callbacks(menu_layer, NULL, (MenuLayerCallbacks){
        .get_num_rows = get_num_rows,
        .get_cell_height = get_cell_height,
        .draw_row = draw_row,
        .get_header_height = get_header_height,
        .draw_header = draw_header,
        .select_click = select_click,
    });
    menu_layer_set_normal_colors(menu_layer, theme_bg(), theme_fg());
    // Black and white watches highlight with the text colour, like the notification list.
    menu_layer_set_highlight_colors(menu_layer, list_highlight_color(),
                                    PBL_IF_COLOR_ELSE(GColorWhite, theme_bg()));
    menu_layer_set_click_config_onto_window(menu_layer, loaded);
    // Up and down are replaced so the ends can wrap around; everything else stays the MenuLayer's.
    menu_click_config_provider = window_get_click_config_provider(loaded);
    window_set_click_config_provider_with_context(loaded, click_config, window_get_click_config_context(loaded));
    layer_add_child(root, menu_layer_get_layer(menu_layer));
#if HAS_TOUCH
    // Touches come through the list's touch subscription (group_menu_handle_touch), as for the card.
    window_set_touch_bridge_disabled(loaded, true);
    touch_gesture_reset(&touch);
#endif
}

static void window_unload(Window* unloaded)
{
    if (retry_timer != NULL)
    {
        app_timer_cancel(retry_timer);
        retry_timer = NULL;
    }
#if HAS_TOUCH
    touch_gesture_reset(&touch);
#endif
    menu_layer_destroy(menu_layer);
    menu_layer = NULL;
    window_destroy(unloaded);
    window = NULL;
}

void group_menu_show(const char* app_name, const uint8_t* bucket_ids, const uint8_t count)
{
    if (window != NULL || count == 0)
    {
        return;
    }

    bucket_count = count < MAX_GROUP_BUCKETS ? count : MAX_GROUP_BUCKETS;
    memcpy(buckets, bucket_ids, bucket_count);
    strncpy(app, app_name != NULL ? app_name : "", sizeof(app) - 1);
    app[sizeof(app) - 1] = '\0';
    snprintf(header, sizeof(header), "%s (%d)", app[0] != '\0' ? app : "App", count);
    kind_count = group_actions_available(settings_flags, kinds);

    window = window_create();
    window_set_window_handlers(window, (WindowHandlers){.load = window_load, .unload = window_unload});
    window_stack_push(window, true);
}
