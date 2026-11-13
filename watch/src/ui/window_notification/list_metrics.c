#include "list_metrics.h"

// Text plus the padding the original list had around it (46 px for 24 + 14 pt).
#define CELL_PADDING 8
#define HEADER_PADDING 8

ListMetrics list_metrics(const uint8_t text_size)
{
    static const uint8_t titles[] = {18, 24, 28};
    static const uint8_t subtitles[] = {14, 14, 18};
    static const uint8_t headers[] = {14, 14, 18};
    const uint8_t size = text_size <= CARD_TEXT_SIZE_LARGE ? text_size : CARD_TEXT_SIZE_DEFAULT;

    return (ListMetrics){
        .title_points = titles[size],
        .subtitle_points = subtitles[size],
        .header_points = headers[size],
        .cell_height = titles[size] + subtitles[size] + CELL_PADDING,
        .header_height = headers[size] + HEADER_PADDING,
    };
}
