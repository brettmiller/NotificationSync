package com.matejdro.pebblenotificationcenter.bluetooth.images

import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon

class FakeDrawableExtractor : DrawableExtractor {
   private val outputMap = mutableMapOf<Any, ByteArray>()
   private val appIcons = mutableMapOf<AppIconRequest, WatchImage>()
   val appIconRenders = ArrayList<String>()

   fun registerAppIcon(packageName: String, width: Int, height: Int, colorWatch: Boolean, output: WatchImage) {
      appIcons[AppIconRequest(packageName, width, height, colorWatch)] = output
   }

   fun registerOutput(drawable: Drawable, width: Int, height: Int, colorWatch: Boolean, output: ByteArray) {
      outputMap[DrawableExtractorRequest(drawable, width, height, colorWatch)] = output
   }

   fun registerOutput(icon: Any, output: ByteArray) {
      outputMap[icon] = output
   }

   override fun convertIconDrawableToBitmapBytes(
      drawable: Drawable,
      width: Int,
      height: Int,
      colorWatch: Boolean,
   ): ByteArray {
      return outputMap[DrawableExtractorRequest(drawable, width, height, colorWatch)]
         ?: error(
            "Output of drawable=$drawable, width=$width, height=$height, colorWatch=$colorWatch does not exist." +
               " Existing fakes: ${outputMap.keys}"
         )
   }

   override fun convertIconToBitmapBytes(icon: Icon): ByteArray {
      return outputMap[icon] ?: error("Icon $icon does not exist. Existing fakes: ${outputMap.keys}")
   }

   override fun convertAppIcon(packageName: String, width: Int, height: Int, colorWatch: Boolean): WatchImage? {
      appIconRenders += packageName
      return appIcons[AppIconRequest(packageName, width, height, colorWatch)]
   }

   private data class AppIconRequest(
      val packageName: String,
      val width: Int,
      val height: Int,
      val colorWatch: Boolean,
   )

   private data class DrawableExtractorRequest(
      val drawable: Drawable,
      val width: Int,
      val height: Int,
      val colorWatch: Boolean,
   )
}
