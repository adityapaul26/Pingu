package com.pingu.image.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EraserInpaintTest {

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun red(c: Int): Int = (c ushr 16) and 0xFF
    private fun green(c: Int): Int = (c ushr 8) and 0xFF
    private fun blue(c: Int): Int = c and 0xFF
    private fun alpha(c: Int): Int = (c ushr 24) and 0xFF

    @Test
    fun emptyMask_returnsUnchangedPixels() {
        val w = 4
        val h = 4
        val pixels = IntArray(w * h) { argb(255, it * 10, 100, 200) }
        val mask = BooleanArray(w * h) { false }

        val result = ImageProcessingRepository.inpaintPixels(pixels, w, h, mask)

        assertTrue(pixels.contentEquals(result))
    }

    @Test
    fun solidBackground_removesMaskedObjectCleanly() {
        val w = 12
        val h = 12
        val bg = argb(255, 60, 120, 200)
        val obj = argb(255, 255, 0, 0)
        val pixels = IntArray(w * h) { bg }
        val mask = BooleanArray(w * h) { false }

        for (y in 4..7) {
            for (x in 4..7) {
                val idx = y * w + x
                pixels[idx] = obj
                mask[idx] = true
            }
        }

        val result = ImageProcessingRepository.inpaintPixels(pixels, w, h, mask)

        for (i in result.indices) {
            assertEquals("Pixel $i should match solid background", bg, result[i])
        }
    }

    @Test
    fun gradientBackground_interpolatesAcrossMask() {
        val w = 15
        val h = 9
        val pixels = IntArray(w * h)
        val mask = BooleanArray(w * h)

        for (y in 0 until h) {
            for (x in 0 until w) {
                val v = x * 16 // 0..224 across width
                pixels[y * w + x] = argb(255, v, v, v)
            }
        }
        // Place a bright red block in the center
        for (y in 3..5) {
            for (x in 6..8) {
                val idx = y * w + x
                pixels[idx] = argb(255, 255, 0, 0)
                mask[idx] = true
            }
        }

        val result = ImageProcessingRepository.inpaintPixels(pixels, w, h, mask, relaxationPasses = 40)

        val center = result[4 * w + 7]
        val expected = 7 * 16 // 112
        assertTrue("Expected red close to $expected, got ${red(center)}", abs(red(center) - expected) <= 6)
        assertTrue("Expected green close to $expected, got ${green(center)}", abs(green(center) - expected) <= 6)
        assertTrue("Expected blue close to $expected, got ${blue(center)}", abs(blue(center) - expected) <= 6)
        assertEquals(255, alpha(center))

        // Unmasked pixels must remain identical
        assertEquals(pixels[0], result[0])
        assertEquals(pixels[w * h - 1], result[w * h - 1])
    }

    @Test
    fun adjacentTransparentPixel_doesNotBleedBlackIntoOpaqueFill() {
        val w = 5
        val h = 5
        val opaqueGreen = argb(255, 40, 200, 80)
        val pixels = IntArray(w * h) { opaqueGreen }
        val mask = BooleanArray(w * h)

        // One transparent neighbor next to masked center
        pixels[2 * w + 1] = argb(0, 0, 0, 0)
        // Masked center pixel (was red object)
        pixels[2 * w + 2] = argb(255, 255, 0, 0)
        mask[2 * w + 2] = true

        val result = ImageProcessingRepository.inpaintPixels(pixels, w, h, mask)
        val filled = result[2 * w + 2]

        // RGB should match the opaque green neighbors without darkening from transparent (0,0,0)
        assertTrue("Expected red ~40, got ${red(filled)}", abs(red(filled) - 40) <= 2)
        assertTrue("Expected green ~200, got ${green(filled)}", abs(green(filled) - 200) <= 2)
        assertTrue("Expected blue ~80, got ${blue(filled)}", abs(blue(filled) - 80) <= 2)
    }

    @Test
    fun fullMask_returnsUnchangedPixels() {
        val w = 3
        val h = 3
        val pixels = IntArray(w * h) { argb(255, 10, 20, 30) }
        val mask = BooleanArray(w * h) { true }

        val result = ImageProcessingRepository.inpaintPixels(pixels, w, h, mask)

        assertTrue(pixels.contentEquals(result))
    }
}
