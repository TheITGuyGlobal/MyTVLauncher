package com.biskyt.mytvlauncher.core.ui

/**
 * A blur for a very small picture that is then stretched. Android has no blur effect before Android 12, and this one
 * needs only some thousands of pixels.
 */
object BoxBlur {
    /** [pixels] (opaque ARGB, [width] by [height]) blurred: each pixel is the average of those within [radius], [passes] times. */
    fun blur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int): IntArray {
        var out = pixels
        repeat(passes) {
            val from = out
            out = IntArray(from.size) { average(from, width, height, it, radius) }
        }
        return out
    }

    private fun average(from: IntArray, width: Int, height: Int, at: Int, radius: Int): Int {
        var red = 0
        var green = 0
        var blue = 0
        for (dy in -radius..radius) {
            val row = (at / width + dy).coerceIn(0, height - 1) * width
            for (dx in -radius..radius) {
                val pixel = from[row + (at % width + dx).coerceIn(0, width - 1)]
                red += pixel shr 16 and 0xFF
                green += pixel shr 8 and 0xFF
                blue += pixel and 0xFF
            }
        }
        val n = (2 * radius + 1) * (2 * radius + 1)
        return (0xFF shl 24) or (red / n shl 16) or (green / n shl 8) or (blue / n)
    }
}
