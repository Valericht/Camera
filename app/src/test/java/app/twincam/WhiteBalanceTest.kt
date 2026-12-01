package app.twincam

import app.twincam.camera.video.WhiteBalance
import org.junit.Assert.*
import org.junit.Test

class WhiteBalanceTest {
    @Test fun warmLight_boostsBlueGain() {
        val g = WhiteBalance.gains(3000)
        assertTrue(g[3] > g[0])            // cahaya hangat → gain biru lebih besar
    }

    @Test fun coolLight_boostsRedGain() {
        val g = WhiteBalance.gains(9000)
        assertTrue(g[0] > g[3])
    }

    @Test fun neutral_near6500_isBalanced() {
        val g = WhiteBalance.gains(6500)
        assertEquals(1f, g[0], 0.15f); assertEquals(1f, g[3], 0.15f)
        assertEquals(1f, g[1], 0f)
    }
}
