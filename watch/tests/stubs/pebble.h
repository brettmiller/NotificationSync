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
typedef union { uint8_t argb; } GColor;
#define ARRAY_LENGTH(array) (sizeof(array) / sizeof((array)[0]))
typedef struct { const uint32_t* durations; uint32_t num_segments; } VibePattern;
void vibes_enqueue_custom_pattern(VibePattern);
typedef enum { APP_LAUNCH_SYSTEM, APP_LAUNCH_USER, APP_LAUNCH_PHONE, APP_LAUNCH_WAKEUP } AppLaunchReason;
AppLaunchReason launch_reason(void);
bool quiet_time_is_active(void);
typedef struct { uint8_t charge_percent; bool is_charging; bool is_plugged; } BatteryChargeState;
BatteryChargeState battery_state_service_peek(void);
uint16_t time_ms(time_t*, uint16_t*);
