package app.twincam

import app.twincam.camera.capability.StreamSelector
import org.junit.Assert.*
import org.junit.Test

class StreamSelectorTest {
    @Test fun prefers_2560x1920() {
        val p = StreamSelector.pickDual(listOf(intArrayOf(4000, 3000), intArrayOf(2560, 1920), intArrayOf(1920, 1080)))!!
        assertEquals(2560, p.width); assertEquals(1920, p.height); assertFalse(p.upscale)
    }

    @Test fun picksSmallest_whenNo2560() {
        val p = StreamSelector.pickDual(listOf(intArrayOf(4000, 3000), intArrayOf(3264, 2448)))!!
        assertEquals(3264, p.width); assertFalse(p.upscale)
    }

    @Test fun fallback_1920x1440_flagsUpscale() {
        val p = StreamSelector.pickDual(listOf(intArrayOf(1920, 1440), intArrayOf(1920, 1080)))!!
        assertTrue(p.upscale)
    }

    @Test fun none_returnsNull() {
        assertNull(StreamSelector.pickDual(listOf(intArrayOf(1920, 1080))))
    }
}

class StreamSelectorSingleTest {
    @Test fun picks1080p_smallestSufficient() {
        val sizes = listOf(intArrayOf(3840, 2160), intArrayOf(1920, 1080), intArrayOf(1280, 720))
        // 16:9 file 1920x1080 dari sumber portrait: butuh upright lebar >= 1920 → 3840x2160 (upright 2160x3840)
        val p = StreamSelector.pickSingle(sizes, 90, 1920, 1080)!!
        assertEquals(3840, p.width); assertFalse(p.upscale)
    }

    @Test fun flagsUpscale_whenTooSmall() {
        val p = StreamSelector.pickSingle(listOf(intArrayOf(1920, 1080)), 90, 1920, 1080)!!
        assertTrue(p.upscale)
    }
}
