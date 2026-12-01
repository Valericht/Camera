package app.twincam.camera.capability

/** Pemilihan ukuran sumber Dual (PRD §7.1, D-05). Murni agar bisa diuji JVM. */
object StreamSelector {
    data class Pick(val width: Int, val height: Int, val upscale: Boolean)

    private fun is43(w: Int, h: Int) = w * 3 == h * 4 || w * 4 == h * 3

    /** [sizes] = pasangan [lebar, tinggi] ukuran sensor yang mendukung >= 30 fps. */
    fun pickDual(sizes: List<IntArray>): Pick? {
        val c43 = sizes.filter { is43(it[0], it[1]) }
        val good = c43.filter { minOf(it[0], it[1]) >= 1920 }
        if (good.isNotEmpty()) {
            val p = good.firstOrNull { maxOf(it[0], it[1]) == 2560 && minOf(it[0], it[1]) == 1920 }
                ?: good.minBy { it[0].toLong() * it[1] }
            return Pick(maxOf(p[0], p[1]), minOf(p[0], p[1]), false)
        }
        return c43.firstOrNull { minOf(it[0], it[1]) == 1440 && maxOf(it[0], it[1]) == 1920 }
            ?.let { Pick(1920, 1440, true) }
    }

    data class SinglePick(val width: Int, val height: Int, val upscale: Boolean)

    /**
     * Video tunggal: pilih ukuran sensor terkecil yang crop-nya (dalam ruang upright) >= ukuran output.
     * Bila tak ada, ambil terbesar dan tandai upscale. [orientation] = SENSOR_ORIENTATION.
     */
    fun pickSingle(sizes: List<IntArray>, orientation: Int, outW: Int, outH: Int): SinglePick? {
        if (sizes.isEmpty()) return null
        val aspect = outW.toFloat() / outH
        fun cropPx(s: IntArray): Pair<Float, Float> {
            val uw = if (orientation % 180 == 90) s[1] else s[0]
            val uh = if (orientation % 180 == 90) s[0] else s[1]
            val r = app.twincam.gl.CropMath.centerCrop(uw, uh, aspect)
            return Pair(r.w * uw, r.h * uh)
        }
        val ok = sizes.filter { val (w, h) = cropPx(it); w >= outW - 1 && h >= outH - 1 }
        val p = ok.minByOrNull { it[0].toLong() * it[1] }
        if (p != null) return SinglePick(p[0], p[1], false)
        val big = sizes.maxBy { it[0].toLong() * it[1] }
        return SinglePick(big[0], big[1], true)
    }
}
