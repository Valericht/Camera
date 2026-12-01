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

    fun safeZone(a: NormRect, b: NormRect) =
        NormRect(maxOf(a.l, b.l), maxOf(a.t, b.t), minOf(a.r, b.r), minOf(a.b, b.b))
}
