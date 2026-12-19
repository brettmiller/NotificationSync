#include "action_list.h"
#include "wrap_navigation.h"
#include <string.h>
#include "../theme.h"
#include "card.h"
#include "detail_window.h"
#include "idle_handler.h"
#include "touch_gesture.h"

static AppTimer* action_retry_timer = NULL;

#include <pebble.h>

#include "window_notification.h"
#include "commons/connection/bluetooth.h"
#include "connection/packets.h"

typedef struct
{
    uint8_t action_id;
    uint8_t menu_id;
    bool voice;
} MenuActionData;

static Layer* inline_action_layer;
static MenuActionData active_voice_action;
static uint8_t active_voice_notification_id;
static bool active_voice_action_valid;
static bool action_send_in_progress;
static uint16_t selected_action_index;
static int16_t scroll_offset;
#if HAS_TOUCH
static TouchGesture menu_touch;
static int16_t drag_base;
#endif
static uint8_t sent_notification_id;
static uint8_t sent_action_id;
static uint8_t sent_menu_id;
static bool sent_dismisses;
static uint16_t sent_index;
// Row of the main menu that opened the submenu on screen, so Back returns to it.
static uint16_t main_opener_index;
// Only the answer to an action the user chose may open a submenu; Back or leaving the menu cancels that.
static bool submenu_expected;
// A submenu opened from another submenu (Mute & hide, then Hide channel) goes back to that one.
static uint8_t parent_menu_id;
static uint16_t parent_opener_index;
static uint8_t main_opener_action_id;
// Row selected when the awaited submenu appears: the opener when Back asked the phone for a menu again.
static uint16_t submenu_row;
// The send in flight is Back asking the phone for the parent submenu again; if it fails, Back lands on the main menu.
static bool rerequesting_parent_menu;

static void send_notification_voice(void);
static void show_selected_row(void);
static void confirm_action(uint8_t notification_id, uint8_t action_id, uint8_t menu_id, const char* text);

static uint16_t get_num_actions(void)
{
    if (window_notification_data.currently_displayed_menu_id == 0)
    {
        return window_notification_data.num_actions;
    }

    return window_notification_data.num_submenu_actions;
}

static Action* get_actions(void)
{
    if (window_notification_data.currently_displayed_menu_id == 0)
    {
        return window_notification_data.actions;
    }

    return window_notification_data.submenu_actions;
}

static void close_current_menu(void)
{
    window_notification_data.menu_displayed = false;
    if (inline_action_layer == NULL)
    {
        return;
    }

    layer_destroy(inline_action_layer);
    inline_action_layer = NULL;
    window_notification_ui_on_menu_closed();
}

static void forget_pending_submenu(void)
{
    submenu_expected = false;
    window_notification_data.open_menu_on_success = 0;
    rerequesting_parent_menu = false;
}

/** Back from a submenu shows the main menu again, on the row that opened it. False on the main menu. */
static bool go_up_a_level(void)
{
    forget_pending_submenu();
    if (window_notification_data.currently_displayed_menu_id == 0 || action_send_in_progress)
    {
        return false;
    }

    if (parent_menu_id != 0)
    {
        // The phone forgets a menu once one of its items is picked: ask for it again by re-running its opener.
        confirm_action(window_notification_data.currently_selected_bucket, main_opener_action_id, 0, NULL);
        sent_index = main_opener_index;
        submenu_row = parent_opener_index;
        rerequesting_parent_menu = true;
        return true;
    }

    window_notification_data.currently_displayed_menu_id = 0;
    selected_action_index = main_opener_index;
    return true;
}

static void on_send_failed(void)
{
    action_send_in_progress = false;
    vibes_double_pulse();
    if (!rerequesting_parent_menu)
    {
        return;
    }

    // Without the phone the parent submenu can't come back; staying would trap Back here.
    forget_pending_submenu();
    parent_menu_id = 0;
    window_notification_data.currently_displayed_menu_id = 0;
    selected_action_index = main_opener_index;
    if (inline_action_layer != NULL)
    {
        scroll_offset = 0;
        show_selected_row();
    }
}

static void on_sending_finished(const bool success)
{
    action_send_in_progress = false;
    if (success)
    {
        rerequesting_parent_menu = false;
        if (window_notification_data.open_menu_on_success != 0)
        {
            window_notification_data.currently_displayed_menu_id = window_notification_data.open_menu_on_success;
            window_notification_data.open_menu_on_success = 0;
            if (inline_action_layer != NULL)
            {
                selected_action_index = submenu_row;
                scroll_offset = 0;
                show_selected_row();
                return;
            }

            window_notification_action_list_show();
        }
        else
        {
            close_current_menu();
            // Before the dismiss hides it, so Back's rules run for this card and not its neighbour.
            detail_window_on_actions_finished();
            if (sent_dismisses)
            {
                window_notification_ui_on_dismiss_sent(sent_notification_id);
            }
            else if (window_notification_ui_is_popup_session())
            {
                // Like a PebbleOS popup: acting on the notification ends the interruption.
                send_close_me_without_animation();
            }
        }
    }
    else
    {
        on_send_failed();
    }
}

static void select_action_data(const MenuActionData data)
{
    if (data.voice)
    {
        // The menu stays up under the dictation screen, so cancelling dictation returns to it.
        active_voice_action = data;
        active_voice_notification_id = window_notification_data.currently_selected_bucket;
        active_voice_action_valid = true;
        action_send_in_progress = true;
        send_notification_voice();
        return;
    }

    confirm_action(window_notification_data.currently_selected_bucket, data.action_id, data.menu_id, NULL);
}

#if PBL_ROUND
// Rows stay in the band where the screen is wide enough for this inset to keep text off the curved edge.
#define ROWS_TOP 42
#define ROWS_BOTTOM_MARGIN 42
#define TEXT_INSET 36
#define ROW_ALIGNMENT GTextAlignmentCenter
#else
#define ROWS_TOP 26
#define ROWS_BOTTOM_MARGIN 0
#define TEXT_INSET 6
#define ROW_ALIGNMENT GTextAlignmentLeft
#endif
#define ROW_PADDING 4
#define ROW_MIN_HEIGHT 28
// Round watches draw the caret in the inset beside the centred text; rectangular ones take it from the text's width.
#define CARET_X(width) PBL_IF_ROUND_ELSE((width) - TEXT_INSET + 8, (width) - 8)
#define CARET_SPACE PBL_IF_ROUND_ELSE(0, 12)

static GFont row_font(void)
{
    // The list's title font, so the menu follows the text size setting.
    return card_gothic(card_text_style()->title_points, true);
}

static int16_t rows_viewport_height(void)
{
    return layer_get_bounds(inline_action_layer).size.h - ROWS_TOP - ROWS_BOTTOM_MARGIN;
}

static int16_t row_text_width(const Action* action)
{
    return layer_get_bounds(inline_action_layer).size.w - 2 * TEXT_INSET - (action->opens_menu ? CARET_SPACE : 0);
}

/** Rows are as tall as their title needs: long titles wrap instead of being cut off. */
static int16_t row_height(const uint16_t index)
{
    const Action* action = &get_actions()[index];
    const GSize size = graphics_text_layout_get_content_size(action->text, row_font(),
                                                             GRect(0, 0, row_text_width(action), 1000),
                                                             GTextOverflowModeWordWrap, ROW_ALIGNMENT);
    const int16_t height = size.h + ROW_PADDING;
    return height < ROW_MIN_HEIGHT ? ROW_MIN_HEIGHT : height;
}

/** Distance from the top of the first row to the top of this one (the height of all rows for index = count). */
static int16_t row_top(const uint16_t index)
{
    int16_t top = 0;
    for (uint16_t i = 0; i < index; i++)
    {
        top += row_height(i);
    }
    return top;
}

#if HAS_TOUCH
static int16_t max_scroll_offset(void)
{
    const int16_t max = row_top(get_num_actions()) - rows_viewport_height();
    return max > 0 ? max : 0;
}
#endif

static void show_selected_row(void)
{
    if (selected_action_index < get_num_actions())
    {
        scroll_offset = wrap_navigation_scroll_to_show(scroll_offset, row_top(selected_action_index),
                                                       row_height(selected_action_index), rows_viewport_height());
    }
    layer_mark_dirty(inline_action_layer);
}

static void inline_action_layer_update(Layer* layer, GContext* ctx)
{
    const GRect bounds = layer_get_bounds(layer);
    const uint16_t num_actions = get_num_actions();
    Action* actions = get_actions();
    const int16_t rows_bottom = bounds.size.h - ROWS_BOTTOM_MARGIN;

    graphics_context_set_fill_color(ctx, theme_bg());
    graphics_fill_rect(ctx, bounds, 0, GCornerNone);

    int16_t y = ROWS_TOP - scroll_offset;
    for (uint16_t action_index = 0; action_index < num_actions && y < rows_bottom; action_index++)
    {
        const int16_t height = row_height(action_index);
        const GRect row = GRect(0, y, bounds.size.w, height);
        y += height;
        if (y <= ROWS_TOP)
        {
            continue;
        }

        const bool selected = action_index == selected_action_index;
        if (selected)
        {
            graphics_context_set_fill_color(ctx, theme_fg());
            graphics_fill_rect(ctx, row, 0, GCornerNone);
        }
        const GColor text_color = selected ? theme_bg() : theme_fg();
        graphics_context_set_text_color(ctx, text_color);

        graphics_draw_text(ctx,
                           actions[action_index].text,
                           row_font(),
                           GRect(TEXT_INSET, row.origin.y - 2, row_text_width(&actions[action_index]), row.size.h),
                           GTextOverflowModeWordWrap,
                           ROW_ALIGNMENT,
                           NULL);
        if (actions[action_index].opens_menu)
        {
            graphics_context_set_fill_color(ctx, text_color);
            window_notification_draw_caret(ctx, GPoint(CARET_X(bounds.size.w), row.origin.y + row.size.h / 2), false);
        }
    }

    // Rows scroll underneath the title (and, on round watches, the strip below the rows).
    graphics_context_set_fill_color(ctx, theme_bg());
    graphics_fill_rect(ctx, GRect(0, 0, bounds.size.w, ROWS_TOP), 0, GCornerNone);
    graphics_fill_rect(ctx, GRect(0, rows_bottom, bounds.size.w, ROWS_BOTTOM_MARGIN), 0, GCornerNone);
    graphics_context_set_text_color(ctx, theme_fg());
    graphics_draw_text(ctx,
                       "Actions",
                       fonts_get_system_font(FONT_KEY_GOTHIC_18_BOLD),
                       GRect(0, ROWS_TOP - 24, bounds.size.w, 24),
                       GTextOverflowModeTrailingEllipsis,
                       GTextAlignmentCenter,
                       NULL);
}

static bool show_inline_actions(void)
{
    Window* window = window_stack_get_top_window();
    if (window == NULL)
    {
        return false;
    }

    Layer* window_layer = window_get_root_layer(window);
    if (window_layer == NULL)
    {
        return false;
    }

    inline_action_layer = layer_create(layer_get_bounds(window_layer));
    if (inline_action_layer == NULL)
    {
        return false;
    }

    layer_set_update_proc(inline_action_layer, inline_action_layer_update);
    layer_add_child(window_layer, inline_action_layer);
    selected_action_index = 0;
    scroll_offset = 0;
#if HAS_TOUCH
    touch_gesture_reset(&menu_touch);
#endif
    window_notification_data.menu_displayed = true;
    action_send_in_progress = false;
    return true;
}

void window_notification_action_list_init(const Window* window)
{
    inline_action_layer = NULL;
    active_voice_notification_id = 0;
    active_voice_action_valid = false;
    action_send_in_progress = false;
    selected_action_index = 0;
}

void window_notification_action_list_deinit()
{
    if (action_retry_timer != NULL)
    {
        // Leaving the window abandons an action that has not gone out yet.
        app_timer_cancel(action_retry_timer);
        action_retry_timer = NULL;
        action_send_in_progress = false;
    }
    forget_pending_submenu();
    close_current_menu();

    active_voice_action_valid = false;
    active_voice_notification_id = 0;
    action_send_in_progress = false;
    selected_action_index = 0;
}

void window_notification_action_list_show()
{
    // The menu is drawn inside the notification's own window; a submenu that arrives after leaving it has no place.
    if (!window_notification_data.detail_open)
    {
        return;
    }

    if (get_num_actions() == 0)
    {
        vibes_double_pulse();
        return;
    }

    if (inline_action_layer != NULL)
    {
        layer_mark_dirty(inline_action_layer);
        return;
    }
    if (!show_inline_actions())
    {
        window_notification_data.menu_displayed = false;
        vibes_double_pulse();
    }
}

void window_notification_action_list_hide()
{
    forget_pending_submenu();
    close_current_menu();
}

void window_notification_action_list_back()
{
    if (inline_action_layer != NULL && go_up_a_level())
    {
        scroll_offset = 0;
        show_selected_row();
        return;
    }
    window_notification_action_list_hide();
    detail_window_on_actions_finished();
}

static void move_selection(const bool up)
{
    if (inline_action_layer == NULL || action_send_in_progress)
    {
        return;
    }

    const uint16_t num_actions = get_num_actions();
    const int16_t target = wrap_navigation_target((int16_t)selected_action_index, (int16_t)num_actions, up, NULL);
    if (target >= 0)
    {
        selected_action_index = (uint16_t)target;
    }
    else if (up && selected_action_index > 0)
    {
        selected_action_index--;
    }
    else if (!up && selected_action_index + 1 < num_actions)
    {
        selected_action_index++;
    }
    else
    {
        vibes_short_pulse();
        return;
    }
    show_selected_row();
}

void window_notification_action_list_move_up()
{
    move_selection(true);
}

void window_notification_action_list_move_down()
{
    move_selection(false);
}

void window_notification_action_select()
{
    if (inline_action_layer == NULL || action_send_in_progress || selected_action_index >= get_num_actions())
    {
        return;
    }

    Action* actions = get_actions();
    select_action_data((MenuActionData){
        .action_id = actions[selected_action_index].id,
        .menu_id = window_notification_data.currently_displayed_menu_id,
        .voice = actions[selected_action_index].voice,
    });
}

#if HAS_TOUCH
static void menu_touch_down(void* context)
{
    (void)context;
    idle_handler_notify_user_interacted();
    drag_base = scroll_offset;
}

static void menu_drag_moved(const int16_t dy, void* context)
{
    (void)context;
    const int16_t max = max_scroll_offset();
    const int16_t value = drag_base - dy;
    scroll_offset = value < 0 ? 0 : (value > max ? max : value);
    layer_mark_dirty(inline_action_layer);
}

static void menu_tap(const GPoint point, void* context)
{
    (void)context;
    if (point.y < ROWS_TOP || point.y >= ROWS_TOP + rows_viewport_height())
    {
        return;
    }
    const int16_t position = scroll_offset + point.y - ROWS_TOP;
    const uint16_t num_actions = get_num_actions();
    int16_t bottom = 0;
    for (uint16_t i = 0; i < num_actions; i++)
    {
        bottom += row_height(i);
        if (position < bottom)
        {
            selected_action_index = i;
            layer_mark_dirty(inline_action_layer);
            window_notification_action_select();
            return;
        }
    }
}

static void menu_swipe_back(void* context)
{
    (void)context;
    window_notification_action_list_back();
}

bool window_notification_action_list_handle_touch(const TouchEvent* event)
{
    if (inline_action_layer == NULL)
    {
        return false;
    }
    if (action_send_in_progress)
    {
        // The choice is made (it is on its way, or dictation is on screen): the menu no longer reacts.
        touch_gesture_reset(&menu_touch);
        return true;
    }

    static const TouchGestureHandlers handlers = {
        .touch_down = menu_touch_down,
        .tap = menu_tap,
        .drag_moved = menu_drag_moved,
        .swipe_back = menu_swipe_back,
    };
    touch_gesture_feed(&menu_touch, event, &handlers, NULL);
    return true;
}
#endif

#define ACTION_SEND_RETRY_MS 250
#define ACTION_SEND_ATTEMPTS 8

static int action_attempts_left = 0;
static char action_text[301];
static bool action_has_text = false;

static void try_send_action(void* context)
{
    (void)context;
    action_retry_timer = NULL;
    if (send_action_trigger(sent_notification_id, sent_action_id, sent_menu_id,
                            action_has_text ? action_text : NULL))
    {
        bluetooth_register_sending_finish(on_sending_finished);
        return;
    }

    // The outbox is often busy for a moment (a prefetch, a sync answer): try again shortly instead of failing.
    if (--action_attempts_left > 0)
    {
        action_retry_timer = app_timer_register(ACTION_SEND_RETRY_MS, try_send_action, NULL);
        return;
    }

    on_send_failed();
}

static bool is_dismiss_action(const uint8_t action_id, const uint8_t menu_id)
{
    if (menu_id != 0)
    {
        return false;
    }

    bool any_flagged = false;
    bool flagged = false;
    for (uint8_t i = 0; i < window_notification_data.num_actions; i++)
    {
        any_flagged |= window_notification_data.actions[i].dismisses;
        if (window_notification_data.actions[i].id == action_id)
        {
            flagged = window_notification_data.actions[i].dismisses;
        }
    }
    // An older phone sends no flags; its Dismiss is always action 0.
    return any_flagged ? flagged : action_id == 0;
}

static void confirm_action(const uint8_t notification_id, const uint8_t action_id, const uint8_t menu_id, const char* text)
{
    action_send_in_progress = true;
    sent_dismisses = is_dismiss_action(action_id, menu_id);
    sent_notification_id = notification_id;
    sent_action_id = action_id;
    sent_menu_id = menu_id;
    sent_index = selected_action_index;
    submenu_expected = true;
    submenu_row = 0;
    action_has_text = text != NULL;
    if (action_has_text)
    {
        strncpy(action_text, text, sizeof(action_text) - 1);
        action_text[sizeof(action_text) - 1] = '\0';
    }
    if (action_retry_timer != NULL)
    {
        app_timer_cancel(action_retry_timer);
        action_retry_timer = NULL;
    }
    action_attempts_left = ACTION_SEND_ATTEMPTS;
    try_send_action(NULL);
}

static void voice_callback(DictationSession* session, DictationSessionStatus status, char* transcription, void* context)
{
    if (status == DictationSessionStatusSuccess && active_voice_action_valid)
    {
        confirm_action(
            active_voice_notification_id,
            active_voice_action.action_id,
            active_voice_action.menu_id,
            transcription
        );
    }
    else
    {
        action_send_in_progress = false;
    }

    active_voice_action_valid = false;
    active_voice_notification_id = 0;
    dictation_session_destroy(session);
}

static void send_notification_voice()
{
    DictationSession* session = dictation_session_create(300, voice_callback, NULL);

    if (session == NULL)
    {
        active_voice_action_valid = false;
        active_voice_notification_id = 0;
        action_send_in_progress = false;
        vibes_double_pulse();
        return;
    }

    const DictationSessionStatus start_status = dictation_session_start(session);

    if (start_status != DictationSessionStatusSuccess)
    {
        active_voice_action_valid = false;
        active_voice_notification_id = 0;
        action_send_in_progress = false;
        vibes_double_pulse();
        dictation_session_destroy(session);
    }
}


void window_notification_action_list_receive_submenu(const uint8_t* data, const size_t data_size)
{
    if (data_size < 3)
    {
        return;
    }

    const uint8_t target_bucket = data[0];
    if (window_notification_data.currently_selected_bucket != target_bucket || !submenu_expected)
    {
        return;
    }
    submenu_expected = false;
    if (sent_menu_id == 0)
    {
        main_opener_index = sent_index;
        main_opener_action_id = sent_action_id;
    }
    else
    {
        parent_opener_index = sent_index;
    }
    parent_menu_id = sent_menu_id;

    const uint8_t menu_id = data[1];
    const uint8_t num_actions = data[2];
    size_t position = 3;
    uint8_t stored = 0;
    for (int i = 0; i < num_actions; i++)
    {
        size_t length = 0;
        while (position + length < data_size && data[position + length] != '\0')
        {
            length++;
        }
        if (position + length >= data_size)
        {
            break;
        }
        const size_t text_position = position;
        position += length + 1;
        if (position >= data_size)
        {
            break;
        }
        const bool voice = data[position++] == 1;
        if (stored < MAX_NOTIFICATION_ACTIONS)
        {
            action_set_text(&window_notification_data.submenu_actions[stored], &data[text_position], length);
            window_notification_data.submenu_actions[stored].id = i;
            window_notification_data.submenu_actions[stored].voice = voice;
            window_notification_data.submenu_actions[stored].dismisses = false;
            window_notification_data.submenu_actions[stored].opens_menu = false;
            stored++;
        }
    }
    window_notification_data.num_submenu_actions = stored;

    if (window_notification_data.menu_displayed)
    {
        window_notification_data.open_menu_on_success = menu_id;
    }
    else
    {
        window_notification_data.currently_displayed_menu_id = menu_id;
        window_notification_action_list_show();
        if (inline_action_layer != NULL)
        {
            selected_action_index = submenu_row;
            show_selected_row();
        }
    }
}
