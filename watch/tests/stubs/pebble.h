#pragma once
#include <stdint.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#define PBL_PLATFORM_TYPE_CURRENT 0
#define PBL_PLATFORM_SWITCH(platform,a,b,c,d,e,f,g) e
#define E_DOES_NOT_EXIST -1
typedef struct AppTimer { void (*callback)(void*); } AppTimer;
typedef int AppMessageResult;
typedef struct DictionaryIterator DictionaryIterator;
AppTimer* app_timer_register(uint32_t, void (*)(void*), void*);
void app_timer_cancel(AppTimer*);
int persist_read_data(uint32_t, void*, size_t);
int persist_write_data(uint32_t, const void*, size_t);
int persist_delete(uint32_t);
bool persist_exists(uint32_t);
typedef struct { int16_t w; int16_t h; } GSize;
typedef struct { int16_t x; int16_t y; } GPoint;
typedef struct { GPoint origin; GSize size; } GRect;
#define GPoint(x, y) ((GPoint){(x), (y)})
#define PBL_DISPLAY_HEIGHT 228
typedef enum { TouchEvent_Touchdown, TouchEvent_Liftoff, TouchEvent_PositionUpdate } TouchEventType;
typedef struct { TouchEventType type; bool non_navigational; int16_t x; int16_t y; } TouchEvent;
#define ARRAY_LENGTH(array) (sizeof(array) / sizeof((array)[0]))
uint16_t time_ms(time_t*, uint16_t*);
typedef struct MenuLayer MenuLayer;
typedef struct { uint16_t section; uint16_t row; } MenuIndex;
#define MenuIndex(section, row) ((MenuIndex){(section), (row)})
typedef enum { MenuRowAlignCenter } MenuRowAlign;
typedef void* ClickRecognizerRef;
bool click_recognizer_is_repeating(ClickRecognizerRef);
MenuIndex menu_layer_get_selected_index(const MenuLayer*);
void menu_layer_set_selected_index(MenuLayer*, MenuIndex, MenuRowAlign, bool);
void menu_layer_set_selected_next(MenuLayer*, bool, MenuRowAlign, bool);
