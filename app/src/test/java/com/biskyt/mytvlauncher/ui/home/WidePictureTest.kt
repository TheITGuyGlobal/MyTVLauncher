package com.biskyt.mytvlauncher.ui.home

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.size.Size as CoilSize
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** The pictures of Continue watching's smaller landscape cards (the owner, 2026-12-22). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidePictureTest {
    private val card = Size(262f, 186f)

    private fun drawn(picture: Size, squash: Boolean): Size = CardScale(WIDE_ASPECT, squash).computeScaleFactor(picture, card).let {
        Size(picture.width * it.scaleX, picture.height * it.scaleY)
    }

    private fun assertSize(width: Float, height: Float, size: Size) {
        assertEquals(width, size.width, 1f)
        assertEquals(height, size.height, 1f)
    }

    private fun blurredEdges(input: Bitmap) = runBlocking { BlurredEdges(262, 186).transform(input, CoilSize.ORIGINAL) }

    @Test
    fun `cropped keeps the picture's shape, and squashed makes it as wide as the card`() {
        assertSize(331f, 186f, drawn(Size(1920f, 1080f), squash = false))
        assertSize(262f, 186f, drawn(Size(1920f, 1080f), squash = true))
    }

    @Test
    fun `a 4 to 3 thumbnail loses its top and bottom, as on a full size card`() {
        assertSize(331f, 248f, drawn(Size(480f, 360f), squash = false))
        assertSize(262f, 248f, drawn(Size(480f, 360f), squash = true))
    }

    @Test
    fun `a square picture shows whole`() {
        assertSize(186f, 186f, drawn(Size(500f, 500f), squash = false))
        assertSize(186f, 186f, drawn(Size(500f, 500f), squash = true))
        val square = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        assertSame(square, blurredEdges(square))
    }

    @Test
    fun `blurred edges show the picture's whole width, with its own colours above and below`() {
        // Green, with a red left edge and a blue right edge that a crop to the card would cut off.
        val input = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.GREEN)
            for (y in 0 until 360) {
                for (x in 0 until 40) {
                    setPixel(x, y, Color.RED)
                    setPixel(639 - x, y, Color.BLUE)
                }
            }
        }
        val out = blurredEdges(input)
        assertFalse(out.hasAlpha())
        assertEquals(262, out.width)
        assertEquals(186, out.height)
        assertEquals(Color.RED, out.getPixel(4, 93))
        assertEquals(Color.GREEN, out.getPixel(131, 93))
        assertEquals(Color.BLUE, out.getPixel(257, 93))
        listOf(2, 183).forEach { y ->
            val border = out.getPixel(131, y)
            assertEquals(0xFF, Color.alpha(border))
            assertTrue("dimmed green at $y", Color.green(border) in 180..220 && Color.red(border) < 10 && Color.blue(border) < 10)
        }
    }
}
