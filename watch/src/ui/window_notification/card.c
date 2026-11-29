#include "card.h"
#include "../theme.h"

#include <stdlib.h>

#include "app_icon.h"
#include "notification_image.h"

// Round screens centre the text, like PebbleOS.
#define CARD_TEXT_ALIGNMENT PBL_IF_ROUND_ELSE(GTextAlignmentCenter, GTextAlignmentLeft)

#define DEFAULT_NOTIFICATION_COLOR GColorFolly
#define ICON_VERTICAL_OFFSET -1
// A few pixels more than stock between the banner and the sender, so the compact layout breathes a little.
#define HEADER_TOP_GAP 7
#define CARD_ICON_UPPER_PADDING (((CARD_BANNER_HEIGHT - CARD_ICON_HEIGHT) / 2) + ICON_VERTICAL_OFFSET)
// Rect header: one coloured row, the icon with a little room above and below.
#define HEADER_ROW_MIN_HEIGHT (CARD_ICON_HEIGHT + 5)
// Clock at the left edge, counter at the right, the icon centred between them.
#define CLOCK_EDGE_MARGIN 4
#define CLOCK_ICON_GAP 2

static const uint32_t icon_resource_ids[] = {
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_GENERIC,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_GMAIL,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_WHATSAPP,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_MESSENGER,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_FACEBOOK,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_TWITTER,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_TELEGRAM,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_HANGOUTS,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_INBOX,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_SMS,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_EMAIL,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_PHONE,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_INSTAGRAM,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_SLACK,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_LINKEDIN,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_AMAZON,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_MAPS,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_PHOTOS,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_CALENDAR,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_GOOGLE_MESSAGES,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_OUTLOOK,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_SKYPE,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_SNAPCHAT,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_LINE,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_WECHAT,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_KIK,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_VIBER,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_KAKAOTALK,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_BLACKBERRY_MESSENGER,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_YAHOO_MAIL,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_WEATHER,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_MUSIC,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_LOCATION,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_REMINDER,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_WARNING,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_DISCORD,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_TEAMS,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_GOOGLE_CHAT,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_SIGNAL,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_REDDIT,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_YOUTUBE,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_ZOOM,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_TWITCH,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_GOOGLE_TASKS,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_TESLA,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_AIRMAIL,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_BEEPER,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_BLUESKY,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_DUOLINGO,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_ELEMENT,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_HOME_ASSISTANT,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_STEAM,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_SWARM,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_TAPO,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_THREADS,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_UNIFI_PROTECT,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_EBAY,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_SUNNY_DAY,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_SETTINGS,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_TV_SHOW,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_RUN,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_PAY_BILL,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_HOTEL,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_FLIGHT,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_DINNER,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_NEWS,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_STOCKS,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_GLUCOSE,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_SPORTS,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_RADIO,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_MOVIE,
    RESOURCE_ID_PEBBLEOS_NOTIFICATION_VIDEO_CALL,
};
static GDrawCommandImage* icons[ARRAY_LENGTH(icon_resource_ids)];

GColor card_color_for_id(const uint8_t color_id)
{
    switch (color_id)
    {
    case 1: return PBL_IF_COLOR_ELSE(GColorRed, GColorBlack);
    case 2: return PBL_IF_COLOR_ELSE(GColorIslamicGreen, GColorBlack);
    case 3: return PBL_IF_COLOR_ELSE(GColorBlueMoon, GColorBlack);
    case 4: return PBL_IF_COLOR_ELSE(GColorCobaltBlue, GColorBlack);
    case 5: return PBL_IF_COLOR_ELSE(GColorVividCerulean, GColorBlack);
    case 6: return PBL_IF_COLOR_ELSE(GColorChromeYellow, GColorBlack);
    case 7: return PBL_IF_COLOR_ELSE(GColorIslamicGreen, GColorBlack);
    case 8: return PBL_IF_COLOR_ELSE(GColorCobaltBlue, GColorBlack);
    case 9: return PBL_IF_COLOR_ELSE(GColorFolly, GColorBlack);
    case 10: return PBL_IF_COLOR_ELSE(GColorChromeYellow, GColorBlack);
    case 11: return PBL_IF_COLOR_ELSE(GColorVividViolet, GColorBlack);
    case 12: return PBL_IF_COLOR_ELSE(GColorIndigo, GColorBlack);
    case 13: return PBL_IF_COLOR_ELSE(GColorJaegerGreen, GColorBlack);
    case 14: return PBL_IF_COLOR_ELSE(GColorOrange, GColorBlack);
    case 15: return PBL_IF_COLOR_ELSE(GColorYellow, GColorBlack);
    case 16: return PBL_IF_COLOR_ELSE(GColorDarkGray, GColorBlack);
    default: return PBL_IF_COLOR_ELSE(DEFAULT_NOTIFICATION_COLOR, GColorBlack);
    }
}

static bool normalize_stroke(GDrawCommand* command, uint32_t index, void* context)
{
    (void)index;
    (void)context;
    if (gdraw_command_get_stroke_width(command) > 0)
    {
        gdraw_command_set_stroke_width(command, 2);
    }
    return true;
}

static GDrawCommandImage* load_icon(const uint32_t resource_id)
{
    GDrawCommandImage* icon = gdraw_command_image_create_with_resource(resource_id);
    if (icon == NULL)
    {
        return NULL;
    }

    GDrawCommandImage* writable = gdraw_command_image_clone(icon);
    if (writable == NULL)
    {
        return icon;
    }
    gdraw_command_image_destroy(icon);
    gdraw_command_list_iterate(gdraw_command_image_get_command_list(writable), normalize_stroke, NULL);
    return writable;
}

GDrawCommandImage* card_icon_for_id(uint8_t icon_id)
{
    if (icon_id >= ARRAY_LENGTH(icons))
    {
        icon_id = 0;
    }
    if (icons[icon_id] == NULL)
    {
        icons[icon_id] = load_icon(icon_resource_ids[icon_id]);
    }
    if (icons[icon_id] == NULL && icon_id != 0)
    {
        return card_icon_for_id(0);
    }
    return icons[icon_id];
}

void card_unload_icons(void)
{
    for (uint8_t i = 0; i < ARRAY_LENGTH(icons); i++)
    {
        if (icons[i] != NULL)
        {
            gdraw_command_image_destroy(icons[i]);
            icons[i] = NULL;
        }
    }
}

static bool is_empty(const char* text)
{
    return text == NULL || text[0] == '\0';
}

const char* card_header_text(const NotificationItem* item)
{
    if (item == NULL)
    {
        return "Notification";
    }
    if (!item->loaded)
    {
        return "Loading";
    }
    if (!is_empty(item->title))
    {
        return item->title;
    }
    if (!is_empty(item->app_name))
    {
        return item->app_name;
    }
    return "Notification";
}

const char* card_body_text(const NotificationItem* item, const char* body)
{
    if (body == NULL)
    {
        return "";
    }

    const char* sender = card_header_text(item);
    const size_t sender_length = strlen(sender);
    if (sender_length > 0 && strncmp(body, sender, sender_length) == 0)
    {
        if (body[sender_length] == ':' && body[sender_length + 1] == ' ')
        {
            return body + sender_length + 2;
        }
        if (body[sender_length] == '\n')
        {
            return body + sender_length + 1;
        }
    }
    return body;
}

static TextStyle style;

void card_set_text_style(const TextStyle* text_style)
{
    style = *text_style;
}

const TextStyle* card_text_style(void)
{
    return &style;
}

// The SDK has no key for Gothic 36; PebbleOS firmware ships it under these names. Older firmware may not, and then
// fonts_get_system_font returns its fallback font, so use 28 instead.
static GFont gothic_36(const bool bold)
{
    static GFont fonts[2];
    if (fonts[bold] == NULL)
    {
        const GFont fallback = fonts_get_system_font("RESOURCE_ID_NOTIFICATION_SYNC_NO_SUCH_FONT");
        const GFont font = fonts_get_system_font(bold ? "RESOURCE_ID_GOTHIC_36_BOLD" : "RESOURCE_ID_GOTHIC_36");
        fonts[bold] = font != fallback ? font
                                       : fonts_get_system_font(bold ? FONT_KEY_GOTHIC_28_BOLD : FONT_KEY_GOTHIC_28);
    }
    return fonts[bold];
}

GFont card_gothic(const uint8_t points, const bool bold)
{
    switch (points)
    {
    case 14:
        return fonts_get_system_font(bold ? FONT_KEY_GOTHIC_14_BOLD : FONT_KEY_GOTHIC_14);
    case 18:
        return fonts_get_system_font(bold ? FONT_KEY_GOTHIC_18_BOLD : FONT_KEY_GOTHIC_18);
    case 28:
        return fonts_get_system_font(bold ? FONT_KEY_GOTHIC_28_BOLD : FONT_KEY_GOTHIC_28);
    case 36:
        return gothic_36(bold);
    default:
        return fonts_get_system_font(bold ? FONT_KEY_GOTHIC_24_BOLD : FONT_KEY_GOTHIC_24);
    }
}

static GFont header_font(void)
{
    return card_gothic(style.card_header_points, true);
}

static GFont body_font(void)
{
    return card_gothic(style.card_body_points, style.card_body_bold);
}

static uint8_t top_bar_points(void)
{
#if !PBL_ROUND && PBL_DISPLAY_WIDTH <= 144
    // Past Medium, a 12-hour clock ("12:59 PM") would run into the centred icon on a 144 px screen.
    const uint8_t medium = text_style(TEXT_SIZE_MEDIUM, false).top_bar_points;
    return style.top_bar_points < medium ? style.top_bar_points : medium;
#else
    return style.top_bar_points;
#endif
}

int16_t card_top_bar_height(void)
{
    // 14 pt fits the PebbleOS status bar; larger text grows the bar (18 pt: 6 px, as #16 chose).
    const uint8_t points = top_bar_points();
    return points <= 14 ? STATUS_BAR_LAYER_HEIGHT : STATUS_BAR_LAYER_HEIGHT + points - 12;
}

static GFont top_bar_font(void)
{
    return card_gothic(top_bar_points(), true);
}

int16_t card_top_height(void)
{
    const int16_t bar_height = card_top_bar_height();
#if PBL_ROUND
    return bar_height + CARD_BANNER_HEIGHT;
#else
    return bar_height > HEADER_ROW_MIN_HEIGHT ? bar_height : HEADER_ROW_MIN_HEIGHT;
#endif
}

/** Round: the clock centred. Rect: the clock left and the "2/5" counter right, clear of the centred icon. */
static void draw_clock(GContext* ctx, const int16_t width, const int16_t y, const int16_t height, const GColor color,
                       const int16_t counter_index, const int16_t counter_total)
{
    char time_text[16];
    clock_copy_time_string(time_text, sizeof(time_text));
    const GFont font = top_bar_font();
    graphics_context_set_text_color(ctx, color);
#if PBL_ROUND
    (void)counter_index;
    (void)counter_total;
    graphics_draw_text(ctx, time_text, font, GRect(0, y, width, height), GTextOverflowModeTrailingEllipsis,
                       GTextAlignmentCenter, NULL);
#else
    const int16_t icon_left = (width - CARD_ICON_WIDTH) / 2;
    graphics_draw_text(ctx, time_text, font,
                       GRect(CLOCK_EDGE_MARGIN, y, icon_left - CLOCK_ICON_GAP - CLOCK_EDGE_MARGIN, height),
                       GTextOverflowModeTrailingEllipsis, GTextAlignmentLeft, NULL);
    if (counter_total > 1 && counter_index >= 0)
    {
        char counter_text[12];
        snprintf(counter_text, sizeof(counter_text), "%d/%d", counter_index + 1, counter_total);
        const int16_t left = icon_left + CARD_ICON_WIDTH + CLOCK_ICON_GAP;
        graphics_draw_text(ctx, counter_text, font, GRect(left, y, width - CLOCK_EDGE_MARGIN - left, height),
                           GTextOverflowModeTrailingEllipsis, GTextAlignmentRight, NULL);
    }
#endif
}

void card_draw_pinned_bar(GContext* ctx, const int16_t width, const int16_t counter_index,
                          const int16_t counter_total)
{
    const int16_t height = card_top_bar_height();
    graphics_context_set_fill_color(ctx, theme_bg());
    graphics_fill_rect(ctx, GRect(0, 0, width, height), 0, GCornerNone);
    draw_clock(ctx, width, 0, height, theme_fg(), counter_index, counter_total);
}

static GFont footer_font(void)
{
    return card_gothic(style.card_footer_points, false);
}

static int16_t text_height(const char* text, const GFont font, const int16_t width, const GTextOverflowMode mode)
{
    if (is_empty(text))
    {
        return 0;
    }
    return graphics_text_layout_get_content_size(text, font, GRect(0, 0, width, 4000), mode,
                                                 CARD_TEXT_ALIGNMENT).h;
}

static int16_t line_pitch(const GFont font)
{
    const GRect box = GRect(0, 0, 200, 400);
    return graphics_text_layout_get_content_size("A\nA", font, box, GTextOverflowModeWordWrap, GTextAlignmentLeft).h -
        graphics_text_layout_get_content_size("A", font, box, GTextOverflowModeWordWrap, GTextAlignmentLeft).h;
}

static int16_t line_edge(const int16_t y, const int16_t top, const int16_t height, const GFont font, const bool after)
{
    const int16_t pitch = line_pitch(font);
    // Gothic draws each line's ink from about 3/10 of the way down its box to a few px past its bottom; cutting
    // there falls in the blank between two lines at every size (measured on 18 to 36, bold and regular).
    const int16_t first = top + pitch * 3 / 10;
    const int16_t last = first + height;
    if (height <= 0 || y <= first || y >= last)
    {
        return y;
    }
    const int16_t start = first + (y - first) / pitch * pitch;
    if (start == y || !after)
    {
        return start;
    }
    return start + pitch < last ? start + pitch : last;
}

int16_t card_line_edge(const CardMetrics* metrics, const int16_t y, const bool after)
{
    const int16_t header_top = card_top_height() + HEADER_TOP_GAP;
    const int16_t body_top = header_top + metrics->header_height + 3;
    const int16_t snapped = line_edge(y, header_top, metrics->header_height, header_font(), after);
    return snapped != y ? snapped : line_edge(y, body_top, metrics->body_height, body_font(), after);
}

void card_format_since(char* buffer, const size_t size, const time_t timestamp)
{
    if (size == 0)
    {
        return;
    }
    if (timestamp == 0)
    {
        buffer[0] = '\0';
        return;
    }

    const time_t now = time(NULL);
    const int32_t seconds = now > timestamp ? now - timestamp : 0;
    if (seconds < 60)
    {
        snprintf(buffer, size, "Just now");
    }
    else if (seconds < 3600)
    {
        const int32_t minutes = seconds / 60;
        snprintf(buffer, size, "%ld minute%s ago", (long)minutes, minutes == 1 ? "" : "s");
    }
    else if (seconds < 86400)
    {
        const int32_t hours = seconds / 3600;
        snprintf(buffer, size, "%ld hour%s ago", (long)hours, hours == 1 ? "" : "s");
    }
    else
    {
        const int32_t days = seconds / 86400;
        snprintf(buffer, size, "%ld day%s ago", (long)days, days == 1 ? "" : "s");
    }
}

void card_measure(const NotificationItem* item, const char* body, const int16_t width, const bool open_ended,
                  CardMetrics* metrics)
{
    metrics->open_ended = open_ended;
    const int16_t text_width = width - (CARD_MARGIN * 2);
    char footer[32];
    card_format_since(footer, sizeof(footer), item != NULL ? item->receive_time : 0);

    metrics->header_height = text_height(card_header_text(item), header_font(), text_width,
                                         GTextOverflowModeTrailingEllipsis);
    metrics->body_height = text_height(card_body_text(item, body), body_font(), text_width,
                                       GTextOverflowModeWordWrap);
    // An open-ended card is still waiting for the rest of its text: instead of the "x minutes ago" footer
    // (which would mark the end of the message) it ends with a "..." line where the text will continue.
    metrics->footer_height = open_ended ?
        text_height("...", body_font(), text_width, GTextOverflowModeTrailingEllipsis) :
        text_height(footer, footer_font(), text_width, GTextOverflowModeTrailingEllipsis);

    int16_t height = card_top_height() + HEADER_TOP_GAP;
    height += metrics->header_height + 3;
    height += metrics->body_height + 3;
    // PebbleOS: the photo goes below the message text, above the time.
    metrics->image_height = notification_image_band_height(item, text_width);
    height += metrics->image_height;
    height += metrics->footer_height;
    height += CARD_BOTTOM_PADDING + CARD_ARROW_HEIGHT;
    metrics->total_height = height > PBL_DISPLAY_HEIGHT ? height : PBL_DISPLAY_HEIGHT;
}

static void draw_icon(GContext* ctx, const NotificationItem* item, const GRect frame)
{
    GBitmap* app_icon = app_icon_get(item);
    if (app_icon != NULL)
    {
        GRect icon_rect = {.size = gbitmap_get_bounds(app_icon).size};
        grect_align(&icon_rect, &frame, GAlignCenter, false);
        if (app_icon_is_disc(app_icon))
        {
            // So an icon in the banner's own colour keeps its outline.
            graphics_context_set_stroke_color(ctx, gcolor_legible_over(card_color_for_id(item->color_id)));
            graphics_draw_circle(ctx, grect_center_point(&icon_rect), icon_rect.size.w / 2 + 1);
        }
        // Set, not assign: transparent parts show the banner. No inversion, like the stock icons here.
        graphics_context_set_compositing_mode(ctx, GCompOpSet);
        graphics_draw_bitmap_in_rect(ctx, app_icon, icon_rect);
        graphics_context_set_compositing_mode(ctx, GCompOpAssign);
        return;
    }
    if (app_icon_awaited(item))
    {
        return;
    }
    GDrawCommandImage* icon = card_icon_for_id(item != NULL ? item->icon_id : 0);
    if (icon != NULL)
    {
        GRect icon_rect = {.size = gdraw_command_image_get_bounds_size(icon)};
        grect_align(&icon_rect, &frame, GAlignCenter, false);
        gdraw_command_image_draw(ctx, icon, icon_rect.origin);
    }
}

#if PBL_ROUND
static int32_t isqrt32(const int32_t value)
{
    if (value <= 0)
    {
        return 0;
    }
    int32_t root = 0;
    int32_t bit = 1 << 30;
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

static void fill_circle_rows(GContext* ctx, const GPoint center, const int16_t radius, const int16_t from_y,
                             const int16_t to_y)
{
    const int16_t screen_height = PBL_DISPLAY_HEIGHT;
    for (int16_t y = from_y; y < to_y; y++)
    {
        if (y < 0 || y >= screen_height)
        {
            continue;
        }
        const int32_t dy = y - center.y;
        const int32_t half = isqrt32((int32_t)radius * radius - dy * dy);
        if (half > 0)
        {
            graphics_fill_rect(ctx, GRect(center.x - half, y, 2 * half, 1), 0, GCornerNone);
        }
    }
}

// PebbleOS notification_layout.c prv_draw_banner_round. Stock keeps the status bar outside the card, so its layout
// top is our origin_y + bar_height.
#define BOTTOM_BANNER_CIRCLE_RADIUS 8
#define LAYOUT_TOP_BANNER_ORIGIN_Y (CARD_BANNER_HEIGHT - CARD_ROUND_BANNER_RADIUS - 1)

static int32_t interpolate_linear(const int32_t out_min, const int32_t out_max, const int32_t in_min,
                                  const int32_t in_max, const int32_t progress)
{
    return out_min + (out_max - out_min) * (progress - in_min) / (in_max - in_min);
}

/** Like PebbleOS, the banner follows the card: a half dot while it peeks at the bottom, the full banner at the top. */
static void draw_round_banner(GContext* ctx, const int16_t origin_y, const int16_t bar_height)
{
    // How far the card has come up from its peeking spot (just below the screen, see detail_window's PEEK_PX).
    const int32_t peek_y = PBL_DISPLAY_HEIGHT - bar_height;
    int32_t movement = peek_y - origin_y;
    movement = movement < 0 ? 0 : (movement > peek_y ? peek_y : movement);
    const int32_t radius = interpolate_linear(BOTTOM_BANNER_CIRCLE_RADIUS, CARD_ROUND_BANNER_RADIUS, 0, peek_y,
                                              movement);
    const int32_t center_y = interpolate_linear(0, LAYOUT_TOP_BANNER_ORIGIN_Y, 0, peek_y, movement);
    // Stock turns clipping off for round layouts, so the circle stays whole, drawn over the card above it, until it
    // leaves the screen.
    const GPoint center = GPoint(PBL_DISPLAY_WIDTH / 2, (int16_t)(origin_y + bar_height + center_y));
    fill_circle_rows(ctx, center, (int16_t)radius, (int16_t)(center.y - radius), (int16_t)(center.y + radius + 1));
}
#endif

void card_draw(GContext* ctx, const NotificationItem* item, const char* body, const CardMetrics* metrics,
               const int16_t width, const int16_t origin_y, const int16_t counter_index,
               const int16_t counter_total)
{
    const int16_t bar_height = card_top_bar_height();
    const int16_t top_height = card_top_height();
    const int16_t screen_height = PBL_DISPLAY_HEIGHT;
    if (origin_y >= screen_height || origin_y + metrics->total_height <= 0)
    {
        return;
    }

    graphics_context_set_fill_color(ctx, theme_bg());
    graphics_fill_rect(ctx, GRect(0, origin_y, width, metrics->total_height), 0, GCornerNone);

    const GColor header_color = card_color_for_id(item != NULL ? item->color_id : 0);
    graphics_context_set_fill_color(ctx, header_color);
#if PBL_ROUND
    draw_round_banner(ctx, origin_y, bar_height);
#else
    graphics_fill_rect(ctx, GRect(0, origin_y, width, top_height), 0, GCornerNone);
#endif

    // Clock and counter belong to the card at the top; a peeking card only shows its icon. Once the card scrolls,
    // the detail window pins them in a slim bar (card_draw_pinned_bar).
    if (origin_y <= 0 && origin_y + top_height > 0)
    {
        draw_clock(ctx, width, origin_y + PBL_IF_ROUND_ELSE(0, (top_height - bar_height) / 2), bar_height,
                   gcolor_legible_over(header_color), counter_index, counter_total);
    }

    // Round: only once the banner has (nearly) arrived; while it moves it is too small to hold the icon.
    if (PBL_IF_ROUND_ELSE(origin_y >= -2 && origin_y <= 18, origin_y + top_height > 0))
    {
        draw_icon(ctx, item,
                  PBL_IF_ROUND_ELSE(GRect((width - CARD_ICON_WIDTH) / 2, origin_y + bar_height + CARD_ICON_UPPER_PADDING,
                                          CARD_ICON_WIDTH, CARD_ICON_HEIGHT),
                                    GRect((width - CARD_ICON_WIDTH) / 2, origin_y, CARD_ICON_WIDTH, top_height)));
    }

    const int16_t text_width = width - (CARD_MARGIN * 2);
    int16_t y = origin_y + top_height + HEADER_TOP_GAP;
    graphics_context_set_text_color(ctx, theme_fg());

    if (y < screen_height && y + metrics->header_height > 0)
    {
        graphics_draw_text(ctx, card_header_text(item), header_font(),
                           GRect(CARD_MARGIN, y, text_width, metrics->header_height + 4),
                           GTextOverflowModeTrailingEllipsis, CARD_TEXT_ALIGNMENT, NULL);
    }
    y += metrics->header_height + 3;

    if (y < screen_height && y + metrics->body_height > 0)
    {
        graphics_draw_text(ctx, card_body_text(item, body), body_font(),
                           GRect(CARD_MARGIN, y, text_width, metrics->body_height),
                           GTextOverflowModeWordWrap, CARD_TEXT_ALIGNMENT, NULL);
    }
    y += metrics->body_height + 3;

    if (metrics->open_ended)
    {
        if (y < screen_height && y + metrics->footer_height > 0)
        {
            graphics_context_set_text_color(ctx, theme_fg());
            graphics_draw_text(ctx, "...", body_font(), GRect(CARD_MARGIN, y, text_width, metrics->footer_height + 4),
                               GTextOverflowModeTrailingEllipsis, GTextAlignmentCenter, NULL);
        }
        y += metrics->footer_height;
        if (metrics->image_height > 0 && y < screen_height && y + metrics->image_height > 0)
        {
            notification_image_draw(ctx, item, CARD_MARGIN, y, text_width);
        }
        return;
    }

    if (metrics->image_height > 0)
    {
        if (y < screen_height && y + metrics->image_height > 0)
        {
            notification_image_draw(ctx, item, CARD_MARGIN, y, text_width);
        }
        y += metrics->image_height;
    }

    if (y < screen_height && y + metrics->footer_height > 0)
    {
        char footer[32];
        card_format_since(footer, sizeof(footer), item != NULL ? item->receive_time : 0);
        graphics_draw_text(ctx, footer, footer_font(),
                           GRect(CARD_MARGIN, y, text_width, metrics->footer_height + 4),
                           GTextOverflowModeTrailingEllipsis, CARD_TEXT_ALIGNMENT, NULL);
    }
}
