#include "image_chunk.h"

#include "commons/bytes.h"

// Transfer framing (phone -> watch), big endian like the rest of the protocol:
//   u8 bucket, u8 flags, u16 offset of this chunk's pixels in the pixel stream,
//   first chunk only: u16 width, u16 height, u8 palette_count, u8 palette[palette_count] (GColor8),
//   then pixel bytes: 4 bits per pixel, rows of (width + 1) / 2 bytes, even x in the high nibble.
// Mirrors the PebbleOS imaging endpoint's ImagingResponseHeader.
#define FLAG_FIRST 0x01
#define FLAG_LAST 0x02
#define FLAG_NO_IMAGE 0x04

static ImageChunkResult no_image(GBitmap** bitmap)
{
    if (*bitmap != NULL)
    {
        // Created with free_on_destroy, so the palette goes with it.
        gbitmap_destroy(*bitmap);
        *bitmap = NULL;
    }
    return IMAGE_CHUNK_NO_IMAGE;
}

ImageChunkResult image_chunk_receive(GBitmap** bitmap, const uint8_t* data, const size_t length, const GSize max)
{
    const uint8_t flags = data[1];
    if ((flags & FLAG_NO_IMAGE) != 0)
    {
        return no_image(bitmap);
    }

    const uint16_t offset = read_uint16_from_byte_array(data, 2);
    size_t position = 4;

    if ((flags & FLAG_FIRST) != 0)
    {
        no_image(bitmap);
        if (length < position + 5)
        {
            return IMAGE_CHUNK_NO_IMAGE;
        }
        const uint16_t width = read_uint16_from_byte_array(data, position);
        const uint16_t height = read_uint16_from_byte_array(data, position + 2);
        const uint8_t palette_count = data[position + 4];
        position += 5;
        if (width == 0 || height == 0 || width > max.w || height > max.h || palette_count == 0 ||
            palette_count > 16 || length < position + palette_count)
        {
            return IMAGE_CHUNK_NO_IMAGE;
        }

        GColor* palette = malloc(sizeof(GColor) * 16);
        if (palette == NULL)
        {
            return IMAGE_CHUNK_NO_IMAGE;
        }
        memset(palette, 0, sizeof(GColor) * 16);
        for (uint8_t i = 0; i < palette_count; i++)
        {
            palette[i].argb = data[position + i];
        }
        position += palette_count;
        *bitmap = gbitmap_create_blank_with_palette(GSize(width, height), GBitmapFormat4BitPalette, palette, true);
        if (*bitmap == NULL)
        {
            free(palette);
            return IMAGE_CHUNK_NO_IMAGE;
        }
    }

    if (*bitmap == NULL)
    {
        return IMAGE_CHUNK_IGNORED;
    }

    // Copy this chunk into the bitmap, row by row (the bitmap's rows may be padded).
    const GSize size = gbitmap_get_bounds(*bitmap).size;
    const uint16_t stream_row = (size.w + 1) / 2;
    const uint16_t bitmap_row = gbitmap_get_bytes_per_row(*bitmap);
    uint8_t* pixels = gbitmap_get_data(*bitmap);
    uint32_t stream_offset = offset;
    const uint32_t stream_total = (uint32_t)stream_row * size.h;
    while (position < length && stream_offset < stream_total)
    {
        const uint16_t row = stream_offset / stream_row;
        const uint16_t column = stream_offset % stream_row;
        size_t run = stream_row - column;
        if (run > length - position)
        {
            run = length - position;
        }
        memcpy(&pixels[(uint32_t)row * bitmap_row + column], &data[position], run);
        position += run;
        stream_offset += run;
    }

    return (flags & FLAG_LAST) != 0 ? IMAGE_CHUNK_DONE : IMAGE_CHUNK_MORE;
}
