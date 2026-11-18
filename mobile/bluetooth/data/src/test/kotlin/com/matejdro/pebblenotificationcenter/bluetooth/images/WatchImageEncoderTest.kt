package com.matejdro.pebblenotificationcenter.bluetooth.images

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveAtLeastSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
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

   @Test
   fun `cutting to a circle clears the corners and keeps the centre and edge midpoints`() {
      val argb = IntArray(SIZE * SIZE) { RED }

      WatchImageEncoder.cutToCircle(argb, SIZE, SIZE)

      listOf(0, SIZE - 1, SIZE * (SIZE - 1), SIZE * SIZE - 1).map { argb[it] } shouldContainExactly List(4) { 0 }
      val mid = SIZE / 2
      listOf(mid * SIZE + mid, mid, mid * SIZE, mid * SIZE + SIZE - 1, (SIZE - 1) * SIZE + mid)
         .map { argb[it] } shouldContainExactly List(5) { RED }
   }

   @Test
   fun `circle-cut icon on a black and white watch is transparent outside the circle`() {
      val argb = IntArray(SIZE * SIZE) { WHITE }
      WatchImageEncoder.cutToCircle(argb, SIZE, SIZE)

      val image = WatchImageEncoder.encode(argb, SIZE, SIZE, colorWatch = false, dither = false)

      val clearIndex = image.palette.size - 1
      image.palette[clearIndex] shouldBe 0.toByte()
      indexAt(image, 0, 0) shouldBe clearIndex
      indexAt(image, SIZE / 2, SIZE / 2) shouldNotBe clearIndex
   }

   private fun indexAt(image: WatchImage, x: Int, y: Int): Int {
      val byte = image.pixels[y * ((SIZE + 1) / 2) + x / 2].toInt()
      return if (x % 2 == 0) (byte shr 4) and 0x0F else byte and 0x0F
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
private const val WHITE = 0xFFFFFFFF.toInt()
