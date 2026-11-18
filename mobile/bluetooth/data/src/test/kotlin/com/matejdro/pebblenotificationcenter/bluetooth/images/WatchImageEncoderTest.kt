package com.matejdro.pebblenotificationcenter.bluetooth.images

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveAtLeastSize
import org.junit.jupiter.api.Test

class WatchImageEncoderTest {
   @Test
   fun `flat brand colour of an icon encodes to one solid colour`() {
      val image = WatchImageEncoder.encode(redIconWithBlackGlyph(), SIZE, SIZE, colorWatch = true, dither = false)

      redIndices(image) shouldContainExactly setOf(redIndices(image).first())
   }

   @Test
   fun `photos are still dithered`() {
      val image = WatchImageEncoder.encode(redIconWithBlackGlyph(), SIZE, SIZE, colorWatch = true, dither = true)

      redIndices(image) shouldHaveAtLeastSize 2
   }

   // Todoist-like red sits between Pebble colours, so error diffusion would sprinkle the black glyph's colour into it.
   private fun redIconWithBlackGlyph() = IntArray(SIZE * SIZE) { i ->
      if (i % SIZE >= GLYPH_START && i / SIZE >= GLYPH_START) BLACK else RED
   }

   private fun redIndices(image: WatchImage): Set<Int> {
      val stride = (SIZE + 1) / 2
      return (0 until SIZE * SIZE)
         .filter { i -> !(i % SIZE >= GLYPH_START && i / SIZE >= GLYPH_START) }
         .map { i ->
            val x = i % SIZE
            val byte = image.pixels[(i / SIZE) * stride + x / 2].toInt()
            if (x % 2 == 0) (byte shr 4) and 0x0F else byte and 0x0F
         }
         .toSet()
   }
}

private const val SIZE = 25
private const val GLYPH_START = 20
private const val RED = 0xFFE44332.toInt()
private const val BLACK = 0xFF000000.toInt()
