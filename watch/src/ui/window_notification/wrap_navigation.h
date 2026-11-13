#pragma once
#include <stdbool.h>
#include <stdint.h>

/** Whether the selection may land on a row; NULL means every row. */
typedef bool (*WrapLandable)(int16_t row);

void wrap_navigation_set_enabled(bool enabled);

/** Row to jump to when pressing past an end of `count` rows, or -1 to step normally. */
int16_t wrap_navigation_target(int16_t selected, int16_t count, bool up, WrapLandable landable);
