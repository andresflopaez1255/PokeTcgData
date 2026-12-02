package com.hefestsoft.poketcgdata.utils

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.roundToInt

/**
 * Maps a guide box laid out inside a center-cropped (fillCenter) preview view
 * onto the corresponding region of a bitmap that already matches display orientation.
 */
internal object GuideCropCalculator {

    data class CropRegion(val left: Int, val top: Int, val width: Int, val height: Int)

    fun compute(
        bitmapWidth: Int,
        bitmapHeight: Int,
        previewWidth: Int,
        previewHeight: Int,
        guideLeft: Int,
        guideTop: Int,
        guideRight: Int,
        guideBottom: Int,
        marginFraction: Float = 0.05f
    ): CropRegion? {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || previewWidth <= 0 || previewHeight <= 0) return null
        val guideWidth = guideRight - guideLeft
        val guideHeight = guideBottom - guideTop
        if (guideWidth <= 0 || guideHeight <= 0) return null

        val scale = maxOf(
            previewWidth.toFloat() / bitmapWidth.toFloat(),
            previewHeight.toFloat() / bitmapHeight.toFloat()
        )
        if (scale <= 0f) return null

        val scaledBitmapWidth = bitmapWidth * scale
        val scaledBitmapHeight = bitmapHeight * scale
        val offsetX = (previewWidth - scaledBitmapWidth) / 2f
        val offsetY = (previewHeight - scaledBitmapHeight) / 2f

        val marginX = guideWidth * marginFraction
        val marginY = guideHeight * marginFraction

        val left = ((guideLeft - marginX - offsetX) / scale).roundToInt().coerceIn(0, bitmapWidth - 1)
        val top = ((guideTop - marginY - offsetY) / scale).roundToInt().coerceIn(0, bitmapHeight - 1)
        val right = ((guideRight + marginX - offsetX) / scale).roundToInt().coerceIn(left + 1, bitmapWidth)
        val bottom = ((guideBottom + marginY - offsetY) / scale).roundToInt().coerceIn(top + 1, bitmapHeight)

        val width = right - left
        val height = bottom - top
        if (width < 32 || height < 32) return null
        return CropRegion(left, top, width, height)
    }

    fun computeHeaderBand(
        guideRegion: CropRegion,
        topFraction: Float = 0.0f,
        bottomFraction: Float = 0.24f
    ): CropRegion? = sliceVerticalBand(guideRegion, topFraction, bottomFraction)

    fun computeCodeMaskBand(
        guideRegion: CropRegion,
        topFraction: Float = 0.72f,
        bottomFraction: Float = 1.0f
    ): CropRegion? = sliceVerticalBand(guideRegion, topFraction, bottomFraction)

    fun computeCodeCornerBand(
        guideRegion: CropRegion,
        leftFraction: Float = 0.0f,
        rightFraction: Float = 0.62f,
        topFraction: Float = 0.75f,
        bottomFraction: Float = 1.0f
    ): CropRegion? {
        if (guideRegion.width < 16 || guideRegion.height < 16) return null
        val xStart = (guideRegion.width * leftFraction).roundToInt().coerceIn(0, guideRegion.width - 1)
        val xEnd = (guideRegion.width * rightFraction).roundToInt().coerceIn(xStart + 1, guideRegion.width)
        val yStart = (guideRegion.height * topFraction).roundToInt().coerceIn(0, guideRegion.height - 1)
        val yEnd = (guideRegion.height * bottomFraction).roundToInt().coerceIn(yStart + 1, guideRegion.height)
        val w = xEnd - xStart
        val h = yEnd - yStart
        if (w < 16 || h < 12) return null
        return CropRegion(
            left = guideRegion.left + xStart,
            top = guideRegion.top + yStart,
            width = w,
            height = h
        )
    }

    private fun sliceVerticalBand(
        region: CropRegion,
        topFraction: Float,
        bottomFraction: Float
    ): CropRegion? {
        if (region.width < 16 || region.height < 16) return null
        val startOffset = (region.height * topFraction).roundToInt().coerceIn(0, region.height - 1)
        val endOffset = (region.height * bottomFraction).roundToInt().coerceIn(startOffset + 1, region.height)
        val height = endOffset - startOffset
        if (height < 12) return null
        return CropRegion(
            left = region.left,
            top = region.top + startOffset,
            width = region.width,
            height = height
        )
    }

    fun cropRegion(bitmap: Bitmap, region: CropRegion, upscaleToMinWidth: Int = 0, maxScale: Float = 2.5f): Bitmap {
        val cropped = Bitmap.createBitmap(
            bitmap,
            region.left.coerceIn(0, bitmap.width - 1),
            region.top.coerceIn(0, bitmap.height - 1),
            region.width.coerceIn(1, bitmap.width - region.left.coerceIn(0, bitmap.width - 1)),
            region.height.coerceIn(1, bitmap.height - region.top.coerceIn(0, bitmap.height - 1))
        )
        if (upscaleToMinWidth <= 0 || cropped.width >= upscaleToMinWidth) return cropped
        val factor = minOf(maxScale, upscaleToMinWidth.toFloat() / cropped.width.toFloat())
        if (factor <= 1.05f) return cropped
        val scaled = Bitmap.createScaledBitmap(
            cropped,
            (cropped.width * factor).roundToInt().coerceAtLeast(1),
            (cropped.height * factor).roundToInt().coerceAtLeast(1),
            true
        )
        if (scaled !== cropped) cropped.recycle()
        return scaled
    }

    fun cropToGuide(
        bitmap: Bitmap,
        previewWidth: Int,
        previewHeight: Int,
        guideRect: Rect?,
        marginFraction: Float = 0.05f
    ): Bitmap {
        if (guideRect == null) return bitmap
        val region = compute(
            bitmapWidth = bitmap.width,
            bitmapHeight = bitmap.height,
            previewWidth = previewWidth,
            previewHeight = previewHeight,
            guideLeft = guideRect.left,
            guideTop = guideRect.top,
            guideRight = guideRect.right,
            guideBottom = guideRect.bottom,
            marginFraction = marginFraction
        ) ?: return bitmap
        if (region.left == 0 && region.top == 0 &&
            region.width == bitmap.width && region.height == bitmap.height
        ) {
            return bitmap
        }
        return Bitmap.createBitmap(bitmap, region.left, region.top, region.width, region.height)
    }
}
