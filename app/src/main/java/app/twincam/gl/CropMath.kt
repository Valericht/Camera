package app.twincam.gl

/** Rect ternormalisasi (0..1) di ruang "upright" (portrait efektif). */
data class NormRect(val l: Float, val t: Float, val r: Float, val b: Float) {
    val w get() = r - l
    val h get() = b - t
}

/** Satu-satunya sumber kebenaran geometri (Architecture §5.3). Dipakai GL dan overlay Compose. */
object CropMath {
    fun centerCrop(srcW: Int, srcH: Int, targetAspect: Float): NormRect {
        val srcAspect = srcW.toFloat() / srcH
        return if (srcAspect > targetAspect) {
            val w = targetAspect / srcAspect
            NormRect((1 - w) / 2, 0f, (1 + w) / 2, 1f)
        } else {
            val h = srcAspect / targetAspect
            NormRect(0f, (1 - h) / 2, 1f, (1 + h) / 2)
        }
    }

    /**
     * Rotasi konten (derajat searah jarum jam, kelipatan 90) yang SUDAH dikandung matriks SurfaceTexture.
     * [m0] = stMatrix[0], [m1] = stMatrix[1] (kolom-major). Matriks flip-Y biasa → 0.
     */
    fun stRotationDeg(m0: Float, m1: Float): Int {
        val deg = Math.toDegrees(Math.atan2((-m1).toDouble(), m0.toDouble()))
        return (((Math.round(deg / 90.0).toInt() * 90) % 360) + 360) % 360
    }

    /** Rotasi tambahan yang masih perlu dilakukan shader agar gambar tegak (portrait). */
    fun extraRotationDeg(sensorOrientation: Int, stRotation: Int): Int =
        (((sensorOrientation - stRotation) % 360) + 360) % 360

    fun safeZone(a: NormRect, b: NormRect) =
        NormRect(maxOf(a.l, b.l), maxOf(a.t, b.t), minOf(a.r, b.r), minOf(a.b, b.b))
}
