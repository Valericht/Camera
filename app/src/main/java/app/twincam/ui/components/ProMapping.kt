package app.twincam.ui.components

import kotlin.math.pow

/** Pemetaan slider 0..1 ↔ nilai Pro. ISO & Shutter logaritmik (Design §5.2). */
object ProMapping {
    fun logFromT(t: Float, min: Double, max: Double): Double = min * (max / min).pow(t.toDouble().coerceIn(0.0, 1.0))
    fun tFromLog(v: Double, min: Double, max: Double): Float =
        (Math.log(v.coerceIn(min, max) / min) / Math.log(max / min)).toFloat()

    fun kelvinFromT(t: Float, min: Int = 2500, max: Int = 10000) = (min + (max - min) * t).toInt()
    fun tFromKelvin(k: Int, min: Int = 2500, max: Int = 10000) = ((k - min).toFloat() / (max - min)).coerceIn(0f, 1f)

    /** t=0 → ∞ (0 diopter), t=1 → MACRO (minFocusDiopter). */
    fun focusFromT(t: Float, minFocus: Float) = t.coerceIn(0f, 1f) * minFocus

    /** "1/250" atau "0.5s". */
    fun shutterLabel(ns: Long): String {
        val s = ns / 1e9
        return if (s >= 0.5) String.format(java.util.Locale.US, "%.1fs", s) else "1/${Math.round(1.0 / s)}"
    }

    /** Nilai standar untuk haptik tipis (ISO 100/200/400…). */
    fun nearestStandardIso(iso: Int): Int? = listOf(50, 100, 200, 400, 800, 1600, 3200, 6400).firstOrNull { kotlin.math.abs(it - iso) <= iso * 0.04 }
}
