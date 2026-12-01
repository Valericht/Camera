package app.twincam.camera.video

import kotlin.math.ln
import kotlin.math.pow

/** Kelvin → gain RGGB (aproksimasi Tanner Helland, G dinormalisasi = 1). */
object WhiteBalance {
    data class Rgb(val r: Float, val g: Float, val b: Float)

    fun kelvinToRgb(kelvin: Int): Rgb {
        val t = kelvin.coerceIn(1000, 40000) / 100.0
        val r = if (t <= 66) 255.0 else (329.698727446 * (t - 60).pow(-0.1332047592)).coerceIn(0.0, 255.0)
        val g = if (t <= 66) (99.4708025861 * ln(t) - 161.1195681661).coerceIn(0.0, 255.0)
                else (288.1221695283 * (t - 60).pow(-0.0755148492)).coerceIn(0.0, 255.0)
        val b = if (t >= 66) 255.0 else if (t <= 19) 0.0
                else (138.5177312231 * ln(t - 10) - 305.0447927307).coerceIn(0.0, 255.0)
        return Rgb((r / 255).toFloat(), (g / 255).toFloat(), (b / 255).toFloat())
    }

    /** Gain = kebalikan warna cahaya; urutan RGGB: R, Geven, Godd, B. */
    fun gains(kelvin: Int): FloatArray {
        val c = kelvinToRgb(kelvin)
        return floatArrayOf(c.g / c.r.coerceAtLeast(0.01f), 1f, 1f, c.g / c.b.coerceAtLeast(0.01f))
    }
}
