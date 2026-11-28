// Exercise the watch image window on the host, with only Pebble OS calls stubbed.
#include <assert.h>
#include <stdio.h>
#include <pebble.h>

typedef struct Layer { int unused; } Layer;
typedef struct GContext GContext;
typedef struct GBitmap { int unused; } GBitmap;
typedef void* GFont;
typedef struct { int16_t x, y; } GPoint;
typedef struct { int16_t w, h; } GSize;
typedef struct { GPoint origin; GSize size; } GRect;
#define GRect(x, y, w, h) ((GRect){{(x), (y)}, {(w), (h)}})
typedef int GColor;
#define GColorBlack 0
#define GColorWhite 1
#define GCornerNone 0
#define GTextOverflowModeWordWrap 0
#define GTextAlignmentCenter 0
#define FONT_KEY_GOTHIC_18_BOLD "gothic18b"
typedef struct Window Window;
typedef struct { void (*load)(Window*); void (*unload)(Window*); } WindowHandlers;
struct Window { WindowHandlers handlers; Layer root; };

static int windows_pushed;
static int live_windows;
static int live_bitmaps;
static Window* top_window;

Window* window_create(void) { live_windows++; return calloc(1, sizeof(Window)); }
void window_destroy(Window* window) { live_windows--; free(window); }
void window_set_window_handlers(Window* window, WindowHandlers handlers) { window->handlers = handlers; }
void window_stack_push(Window* window, bool animated)
{ (void)animated; windows_pushed++; top_window = window; window->handlers.load(window); }
Layer* window_get_root_layer(Window* window) { return &window->root; }
void layer_set_update_proc(Layer* layer, void (*proc)(Layer*, GContext*)) { (void)layer; (void)proc; }
void layer_mark_dirty(Layer* layer) { assert(top_window != NULL && layer == &top_window->root); }
GRect layer_get_bounds(Layer* layer) { (void)layer; return GRect(0, 0, 200, 228); }
GBitmap* gbitmap_create_from_png_data(const uint8_t* data, size_t size)
{ (void)data; (void)size; live_bitmaps++; return malloc(sizeof(GBitmap)); }
void gbitmap_destroy(GBitmap* bitmap) { live_bitmaps--; free(bitmap); }
GRect gbitmap_get_bounds(GBitmap* bitmap) { (void)bitmap; return GRect(0, 0, 1, 1); }
void vibes_double_pulse(void) {}
void graphics_context_set_fill_color(GContext* ctx, GColor color) { (void)ctx; (void)color; }
void graphics_context_set_text_color(GContext* ctx, GColor color) { (void)ctx; (void)color; }
void graphics_fill_rect(GContext* ctx, GRect rect, uint16_t radius, int corners)
{ (void)ctx; (void)rect; (void)radius; (void)corners; }
GFont fonts_get_system_font(const char* key) { (void)key; return NULL; }
void graphics_draw_text(GContext* ctx, const char* text, GFont font, GRect box, int overflow, int alignment, void* layout)
{ (void)ctx; (void)text; (void)font; (void)box; (void)overflow; (void)alignment; (void)layout; }
void graphics_draw_bitmap_in_rect(GContext* ctx, const GBitmap* bitmap, GRect rect) { (void)ctx; (void)bitmap; (void)rect; }

#include "../src/ui/window_image.c"

static void press_back(void)
{
    Window* window = top_window;
    top_window = NULL;
    window->handlers.unload(window);
}

// Packet layout: total PNG size (uint16), flags (1 = first, 2 = last), then PNG bytes.
static const uint8_t first[] = {0, 4, 1, 'a', 'b'};
static const uint8_t last[] = {0, 4, 2, 'c', 'd'};

int main(void)
{
    // Back mid-transfer, then the remaining packets arrive
    window_image_show(first, sizeof(first));
    assert(windows_pushed == 1 && live_windows == 1);
    press_back();
    window_image_show(last, sizeof(last));
    assert(live_windows == 0);
    assert(live_bitmaps == 0);
    assert(bitmap_data == NULL);

    // A new picture while one is already shown reuses the window and frees the old picture
    window_image_show(first, sizeof(first));
    window_image_show(last, sizeof(last));
    assert(live_bitmaps == 1);
    window_image_show(first, sizeof(first));
    assert(windows_pushed == 2 && live_windows == 1);
    assert(live_bitmaps == 0);
    window_image_show(last, sizeof(last));
    assert(live_bitmaps == 1);
    press_back();
    assert(live_windows == 0 && live_bitmaps == 0);

    puts("image tests passed");
    return 0;
}
