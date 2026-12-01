package app.twincam.camera.video

import app.twincam.gl.CropMath

/** Titik fokus dalam koordinat sensor aktif (piksel). */
data class SensorPoint(val x: Int, val y: Int)

/**
 * Tap pada preview (0..1, origin kiri-atas) → koordinat sensor aktif.
 * Preview = crop pusat berasio [previewAspect] dari frame upright; kamera depan di-mirror di preview.
 * TODO(verify): arah rotasi untuk orientation 90/270 harus dikonfirmasi di perangkat (sama dengan GlPipeline).
 */
object FocusMapper {
    fun toSensor(
        nx: Float, ny: Float, previewAspect: Float,
        uprightW: Int, uprightH: Int, orientation: Int, front: Boolean,
        activeW: Int, activeH: Int,
    ): SensorPoint {
        val crop = CropMath.centerCrop(uprightW, uprightH, previewAspect)
        var ux = crop.l + nx.coerceIn(0f, 1f) * crop.w
        val uy = crop.t + ny.coerceIn(0f, 1f) * crop.h
        if (front) ux = 1f - ux
        val (sx, sy) = when (((orientation % 360) + 360) % 360) {
            90 -> Pair(uy, 1f - ux)
            180 -> Pair(1f - ux, 1f - uy)
            270 -> Pair(1f - uy, ux)
            else -> Pair(ux, uy)
        }
        return SensorPoint((sx * activeW).toInt().coerceIn(0, activeW - 1), (sy * activeH).toInt().coerceIn(0, activeH - 1))
    }
}
