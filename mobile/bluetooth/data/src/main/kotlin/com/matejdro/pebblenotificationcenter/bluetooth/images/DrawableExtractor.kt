package com.matejdro.pebblenotificationcenter.bluetooth.images

import android.content.Context
import android.graphics.Bitmap
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Build
import com.matejdro.pebble.bluetooth.WatchMetadata
import com.matejdro.pebble.bluetooth.common.di.WatchappConnectionScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

interface DrawableExtractor {
   fun convertIconDrawableToBitmapBytes(drawable: Drawable, width: Int, height: Int, colorWatch: Boolean): ByteArray
   fun convertIconToBitmapBytes(icon: Icon): ByteArray

   /** The launcher icon of [packageName] at exactly [width] x [height] for the watch, or null if it isn't installed. */
   fun convertAppIcon(packageName: String, width: Int, height: Int, colorWatch: Boolean): WatchImage?
}

@Inject
@ContributesBinding(WatchappConnectionScope::class)
class DrawableExtractorImpl(
   private val context: Context,
   private val watchMetadata: WatchMetadata,
) : DrawableExtractor {
   override fun convertIconDrawableToBitmapBytes(
      drawable: Drawable,
      width: Int,
      height: Int,
      colorWatch: Boolean,
   ): ByteArray {
      val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
      val canvas = Canvas(bitmap)

      drawable.setBounds(0, 0, width, height)
      drawable.draw(canvas)

      val finalImage = ImagePixels(bitmap)
         .useAlphaAsValues()

      return if (colorWatch) {
         finalImage
            .dither(toColorScreen = true)
            .encodeColorImageIntoBytes()
      } else {
         finalImage.encodeMonochromeImageIntoBytes()
      }
   }

   override fun convertAppIcon(packageName: String, width: Int, height: Int, colorWatch: Boolean): WatchImage? {
      val drawable = try {
         context.packageManager.getApplicationIcon(packageName)
      } catch (_: PackageManager.NameNotFoundException) {
         return null
      }

      val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
      val canvas = Canvas(bitmap)
      drawable.setBounds(0, 0, width, height)
      val adaptive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && drawable is AdaptiveIconDrawable
      if (adaptive) {
         // Unmasked layers fill the square the launcher crops from; cut to a circle below.
         drawable.background?.draw(canvas)
         drawable.foreground?.draw(canvas)
      } else {
         drawable.draw(canvas)
      }

      val argb = IntArray(width * height)
      bitmap.getPixels(argb, 0, width, 0, 0, width, height)
      bitmap.recycle()
      // Legacy icons with transparency already have their own shape; a circle would clip it.
      if (adaptive || argb.all { Color.alpha(it) == OPAQUE }) {
         WatchImageEncoder.cutToCircle(argb, width, height)
      }
      return WatchImageEncoder.encode(argb, width, height, colorWatch, dither = false)
   }

   override fun convertIconToBitmapBytes(icon: Icon): ByteArray {
      val drawable = icon.loadDrawable(context) ?: error("Drawable cannot be loaded. Icon: $icon")

      val screenWidth = watchMetadata.screenWidth
      val screenHeight = watchMetadata.screenHeight
      val targetWidth: Int
      val targetHeight: Int

      val originalWidth: Int = drawable.intrinsicWidth
      val originalHeight: Int = drawable.intrinsicHeight

      if (screenWidth / originalWidth.toFloat() < screenHeight / originalHeight.toFloat()) {
         targetWidth = screenWidth
         targetHeight = originalHeight * screenWidth / originalWidth
      } else {
         targetWidth = originalWidth * screenHeight / originalHeight
         targetHeight = screenHeight
      }

      val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
      val canvas = Canvas(bitmap)

      drawable.setBounds(0, 0, targetWidth, targetHeight)
      drawable.draw(canvas)

      val finalImage = ImagePixels(bitmap)
         .dither(toColorScreen = watchMetadata.colorWatch)

      return if (watchMetadata.colorWatch) {
         finalImage.encodeColorImageIntoBytes()
      } else {
         finalImage.encodeMonochromeImageIntoBytes()
      }
   }
}

private const val OPAQUE = 255
