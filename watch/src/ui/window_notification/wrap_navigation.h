#pragma once
#include <stdbool.h>
#include <stdint.h>
#include <pebble.h>

/** Whether the selection may land on a row; NULL means every row. */
typedef bool (*WrapLandable)(int16_t row);

void wrap_navigation_set_enabled(bool enabled);

/** Row to jump to when pressing past an end of `count` rows, or -1 to step normally. */
int16_t wrap_navigation_target(int16_t selected, int16_t count, bool up, WrapLandable landable);

/** Up/Down click on a MenuLayer of `count` rows: wraps past an end, or steps normally. */
void wrap_navigation_step(MenuLayer* menu_layer, ClickRecognizerRef recognizer, bool up, int16_t count,
                          WrapLandable landable);

/** Scroll offset that brings a row fully into view, moving as little as possible; a row taller than the viewport shows its top. */
int16_t wrap_navigation_scroll_to_show(int16_t offset, int16_t row_top, int16_t row_height, int16_t viewport);
