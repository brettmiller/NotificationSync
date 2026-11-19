#include "theme.h"

static bool dark;

void theme_set_dark(const bool is_dark)
{
    dark = is_dark;
}

bool theme_is_dark(void)
{
    return dark;
}

static uint8_t list_highlight;

void theme_set_list_highlight(const uint8_t choice)
{
    list_highlight = choice;
}

GColor list_highlight_color(void)
{
#if PBL_COLOR
    // Same order as the phone's GlobalPreferenceKeys.watchListHighlight; 0 and unknown values are Automatic.
    switch (list_highlight)
    {
    case 1: return GColorOxfordBlue;
    case 2: return GColorCobaltBlue;
    case 3: return GColorDarkGray;
    case 4: return GColorImperialPurple;
    case 5: return GColorFolly;
    // White text reads at ~18:1 on Oxford blue; on Folly only 3.9:1, so Automatic avoids it.
    default: return dark ? GColorCobaltBlue : GColorOxfordBlue;
    }
#else
    return theme_fg();
#endif
}

GColor theme_bg(void)
{
    return dark ? GColorBlack : GColorWhite;
}

GColor theme_fg(void)
{
    return dark ? GColorWhite : GColorBlack;
}

GColor theme_secondary(void)
{
    return PBL_IF_COLOR_ELSE(dark ? GColorLightGray : GColorDarkGray, theme_fg());
}

static GColor swap_black_white(const GColor color)
{
    if (gcolor_equal(color, GColorBlack))
    {
        return GColorWhite;
    }
    if (gcolor_equal(color, GColorWhite))
    {
        return GColorBlack;
    }
    return color;
}

static bool invert_command(GDrawCommand* command, uint32_t index, void* context)
{
    (void)index;
    (void)context;
    gdraw_command_set_stroke_color(command, swap_black_white(gdraw_command_get_stroke_color(command)));
    gdraw_command_set_fill_color(command, swap_black_white(gdraw_command_get_fill_color(command)));
    return true;
}

static void invert_icon(GDrawCommandImage* icon)
{
    gdraw_command_list_iterate(gdraw_command_image_get_command_list(icon), invert_command, NULL);
}

static bool icon_inverted(const bool highlighted)
{
    // PebbleOS fw/apps/system/notifications.c prv_draw_notification_icon
    bool inverted = dark && !highlighted;
#if PBL_BW
    if (!dark && highlighted)
    {
        inverted = true;
    }
#endif
    return inverted;
}

void theme_draw_icon(GContext* ctx, GDrawCommandImage* icon, const GPoint origin, const bool highlighted)
{
    const bool inverted = icon_inverted(highlighted);
    if (inverted)
    {
        invert_icon(icon);
    }
    gdraw_command_image_draw(ctx, icon, origin);
    if (inverted)
    {
        invert_icon(icon);
    }
}

static void invert_palette(GBitmap* icon)
{
    // The icon decoder always allocates all 16 entries.
    GColor* palette = gbitmap_get_palette(icon);
    for (uint8_t i = 0; i < 16; i++)
    {
        palette[i] = swap_black_white(palette[i]);
    }
}

void theme_draw_bitmap_icon(GContext* ctx, GBitmap* icon, const GPoint origin, const bool highlighted)
{
    // Swapping black and white corrupts a real icon's colours; black and white watches need it to keep it visible.
    const bool inverted = PBL_IF_BW_ELSE(icon_inverted(highlighted), false);
    if (inverted)
    {
        invert_palette(icon);
    }
    // Set, not assign: transparent parts of an icon show the row behind it.
    graphics_context_set_compositing_mode(ctx, GCompOpSet);
    graphics_draw_bitmap_in_rect(ctx, icon, (GRect){.origin = origin, .size = gbitmap_get_bounds(icon).size});
    graphics_context_set_compositing_mode(ctx, GCompOpAssign);
    if (inverted)
    {
        invert_palette(icon);
    }
}
