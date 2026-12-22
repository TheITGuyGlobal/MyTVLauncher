package com.biskyt.mytvlauncher.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class BoxBlurTest {
    @Test
    fun `a plain picture stays the same`() {
        val plain = IntArray(12) { 0xFF336699.toInt() }
        assertEquals(plain.toList(), BoxBlur.blur(plain, 4, 3, radius = 2, passes = 3).toList())
    }

    @Test
    fun `one bright pixel spreads over the pixels around it`() {
        val pixels = IntArray(25) { 0xFF000000.toInt() }.also { it[12] = 0xFF5A0000.toInt() }
        val out = BoxBlur.blur(pixels, 5, 5, radius = 1, passes = 1)
        // 90 over the 9 pixels of a 3 by 3 square.
        listOf(6, 7, 8, 11, 12, 13, 16, 17, 18).forEach { assertEquals(0xFF0A0000.toInt(), out[it]) }
        assertEquals(0xFF000000.toInt(), out[0])
    }
}
