package app.twincam

import app.twincam.gl.CropMath
import org.junit.Assert.assertEquals
import org.junit.Test

class CropMathTest {
    private val eps = 0.0005f

    @Test fun crop16x9_from_1920x2560() {
        val r = CropMath.centerCrop(1920, 2560, 16 / 9f)
        assertEquals(0f, r.l, eps); assertEquals(1f, r.r, eps)
        assertEquals(0.2891f, r.t, eps); assertEquals(0.7109f, r.b, eps)
        assertEquals(0.4219f, r.h, eps)
    }

    @Test fun crop9x16_from_1920x2560() {
        val r = CropMath.centerCrop(1920, 2560, 9 / 16f)
        assertEquals(0.125f, r.l, eps); assertEquals(0.875f, r.r, eps)
        assertEquals(0f, r.t, eps); assertEquals(1f, r.b, eps)
    }

    @Test fun safeZone_is_75x42() {
        val a = CropMath.centerCrop(1920, 2560, 16 / 9f)
        val b = CropMath.centerCrop(1920, 2560, 9 / 16f)
        val s = CropMath.safeZone(a, b)
        assertEquals(0.75f, s.w, eps); assertEquals(0.4219f, s.h, eps)
    }

    @Test fun stRotation_flipOnly_is_zero() {
        assertEquals(0, CropMath.stRotationDeg(1f, 0f))
    }

    @Test fun stRotation_detects_90_and_270() {
        assertEquals(90, CropMath.stRotationDeg(0f, -1f))
        assertEquals(270, CropMath.stRotationDeg(0f, 1f))
        assertEquals(180, CropMath.stRotationDeg(-1f, 0f))
    }

    @Test fun extraRotation_subtracts_whatStMatrixAlreadyDid() {
        assertEquals(90, CropMath.extraRotationDeg(90, 0))
        assertEquals(0, CropMath.extraRotationDeg(90, 90))
        assertEquals(270, CropMath.extraRotationDeg(270, 0))
        assertEquals(180, CropMath.extraRotationDeg(90, 270))
    }
}
