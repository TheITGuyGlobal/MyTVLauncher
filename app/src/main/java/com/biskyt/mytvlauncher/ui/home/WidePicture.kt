package com.biskyt.mytvlauncher.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.ScaleFactor
import coil3.size.Size as CoilSize
import coil3.transform.Transformation
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The shape of a landscape card at full size, and of most pictures on one. */
internal const val WIDE_ASPECT = 16f / 9

/**
 * How a picture is scaled on its card. A picture about the shape [aspect] (null: the card's own) is cropped to that
 * shape, and one of another shape shows whole (see [fitsWhole]).
 *
 * A landscape card two posters wide (see WideCards) uses the full size card's shape, [WIDE_ASPECT]. That takes off the
 * bars of a 4:3 video thumbnail, as on a full size card. Then the picture's sides go past the card's, or with
 * [squash] the picture is made narrower to fit.
 */
internal class CardScale(private val aspect: Float? = null, private val squash: Boolean = false) : ContentScale {
    override fun computeScaleFactor(srcSize: Size, dstSize: Size): ScaleFactor {
        if (srcSize.height <= 0f || dstSize.height <= 0f) return ContentScale.Crop.computeScaleFactor(srcSize, dstSize)
        val shape = if (aspect == null) dstSize else Size(dstSize.height * aspect, dstSize.height)
        if (fitsWhole(srcSize.width / srcSize.height, shape.width / shape.height)) {
            return ContentScale.Fit.computeScaleFactor(srcSize, dstSize)
        }
        val scale = ContentScale.Crop.computeScaleFactor(srcSize, shape)
        return if (squash) ScaleFactor(scale.scaleX * dstSize.width / shape.width, scale.scaleY) else scale
    }
}

/**
 * Makes the picture of a landscape card of [width] by [height] pixels, two posters wide: the whole picture across the
 * card, with a blurred copy of it above and below, which its edges fade into (the owner, 2026-12-22). A picture of
 * another shape stays as it is (see [fitsWhole]).
 *
 * The card then draws one bitmap of its own size, as any other card does. The work is done once for each picture, off
 * the main thread, and Coil keeps the result.
 */
internal class BlurredEdges(private val width: Int, private val height: Int) : Transformation() {
    override val cacheKey = "blurred-edges-1-${width}x$height"

    override suspend fun transform(input: Bitmap, size: CoilSize): Bitmap {
        if (fitsWhole(input.width.toFloat() / input.height, WIDE_ASPECT)) return input
        val picture = centre(input.width, input.height, WIDE_ASPECT)
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(blurred(input, picture), null, Rect(0, 0, width, height), smooth)
        canvas.drawColor(DIM)

        val shown = width / WIDE_ASPECT
        val top = (height - shown) / 2
        val area = RectF(0f, top, width.toFloat(), top + shown)
        val layer = canvas.saveLayer(area, null)
        canvas.drawBitmap(input, picture, area, smooth)
        val fade = Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(
                0f,
                area.top,
                0f,
                area.bottom,
                intArrayOf(Color.TRANSPARENT, Color.BLACK, Color.BLACK, Color.TRANSPARENT),
                floatArrayOf(0f, FADE, 1f - FADE, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(area, fade)
        canvas.restoreToCount(layer)
        // It covers the whole card: without this, each frame would blend it with what is behind it.
        out.setHasAlpha(false)
        return out
    }

    /** The part of [input] in [picture] that fills the card, very small and blurred. */
    private fun blurred(input: Bitmap, picture: Rect): Bitmap {
        val part = centre(picture.width(), picture.height(), width.toFloat() / height).apply { offset(picture.left, picture.top) }
        val h = max(1, BLUR_WIDTH * height / width)
        val small = Bitmap.createBitmap(BLUR_WIDTH, h, Bitmap.Config.ARGB_8888)
        Canvas(small).drawBitmap(input, part, Rect(0, 0, BLUR_WIDTH, h), Paint(Paint.FILTER_BITMAP_FLAG))
        return small.boxBlurred(BLUR_RADIUS, BLUR_PASSES)
    }

    private companion object {
        /** The blurred copy is made this many pixels wide, then stretched, which blurs it more. */
        const val BLUR_WIDTH = 48
        const val BLUR_RADIUS = 2
        const val BLUR_PASSES = 3

        /** The blurred copy is a little darker than the picture. */
        const val DIM = 0x33000000

        /** The part of the picture's height that fades at its top, and at its bottom. */
        const val FADE = 0.14f

        /** The largest part of [aspect] in the middle of a [width] by [height] picture. */
        fun centre(width: Int, height: Int, aspect: Float): Rect {
            val w = min(width, (height * aspect).roundToInt()).coerceAtLeast(1)
            val h = min(height, (width / aspect).roundToInt()).coerceAtLeast(1)
            val left = (width - w) / 2
            val top = (height - h) / 2
            return Rect(left, top, left + w, top + h)
        }
    }
}
