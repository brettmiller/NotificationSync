#pragma once
#include <pebble.h>

typedef enum
{
    /** Not for this transfer (a later chunk before any first one): keep waiting. */
    IMAGE_CHUNK_IGNORED,
    IMAGE_CHUNK_MORE,
    IMAGE_CHUNK_DONE,
    /** The phone has no image, or the chunk is invalid or doesn't fit in memory; *bitmap is NULL. */
    IMAGE_CHUNK_NO_IMAGE,
} ImageChunkResult;

/**
 * Decodes one image chunk (photos, packet 16, and app icons, packet 19) into *bitmap, creating it on the first chunk.
 * The caller has checked the chunk is at least 4 bytes and for the bucket it waits on. The image may not exceed max.
 */
ImageChunkResult image_chunk_receive(GBitmap** bitmap, const uint8_t* data, size_t length, GSize max);
