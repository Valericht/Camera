package app.twincam.camera.video

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.util.Range
import android.view.Surface
import app.twincam.camera.capability.CameraCaps
import app.twincam.domain.model.ProValues

/** Parameter request yang bisa berubah saat rekam (zoom, EV, stabilisasi, Pro). */
data class RequestParams(
    val fps: Int,
    val zoom: Float = 1f,
    val evIndex: Int = 0,
    val wantOis: Boolean = true,
    val wantEis: Boolean = true,
    val pro: ProValues = ProValues(),
    val focusPoint: SensorPoint? = null,
    /** LOG aktif: minta ISP sedatar mungkin (tonemap sRGB netral, tanpa efek/NR/edge agresif). */
    val rawLook: Boolean = false,
)

object RequestFactory {
    /** Shutter dibatasi ≤ durasi frame (AC-09.2). Mengembalikan nilai yang dipakai + apakah di-clamp. */
    fun clampShutter(shutterNs: Long, fps: Int, range: LongArray?): Pair<Long, Boolean> {
        val maxFrame = 1_000_000_000L / fps
        var v = shutterNs
        range?.let { v = v.coerceIn(it[0], it[1]) }
        val clamped = v > maxFrame
        return Pair(minOf(v, maxFrame), clamped || v != shutterNs)
    }

    fun build(device: CameraDevice, surface: Surface, caps: CameraCaps, p: RequestParams): CaptureRequest {
        val b = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
        b.addTarget(surface)
        b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(p.fps, p.fps))
        b.set(CaptureRequest.CONTROL_ZOOM_RATIO, p.zoom.coerceIn(caps.zoomMin, caps.zoomMax))
        b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, p.evIndex)
        if (p.wantEis && caps.eis) b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
        if (p.wantOis && caps.ois) b.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)

        if (p.rawLook) {
            b.set(CaptureRequest.CONTROL_EFFECT_MODE, CameraMetadata.CONTROL_EFFECT_MODE_OFF)
            b.set(CaptureRequest.CONTROL_SCENE_MODE, CameraMetadata.CONTROL_SCENE_MODE_DISABLED)
            // sRGB netral: juga membuat srgbToLinear() di shader LOG benar.
            if (caps.tonemapModes.contains(CameraMetadata.TONEMAP_MODE_PRESET_CURVE)) {
                b.set(CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_PRESET_CURVE)
                b.set(CaptureRequest.TONEMAP_PRESET_CURVE, CameraMetadata.TONEMAP_PRESET_CURVE_SRGB)
            }
            if (caps.nrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL))
                b.set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL)
            if (caps.edgeModes.contains(CameraMetadata.EDGE_MODE_OFF))
                b.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_OFF)
        }

        p.focusPoint?.let { f ->
            val half = (minOf(caps.activeW, caps.activeH) * 0.08f).toInt()
            val r = android.hardware.camera2.params.MeteringRectangle(
                (f.x - half).coerceAtLeast(0), (f.y - half).coerceAtLeast(0), half * 2, half * 2,
                android.hardware.camera2.params.MeteringRectangle.METERING_WEIGHT_MAX)
            b.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(r))
            b.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(r))
        }
        val v = p.pro
        // ISO + Shutter: keduanya manual atau keduanya auto (Architecture §10.1)
        if (v.iso != null && v.shutterNs != null && caps.manualSensor) {
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            b.set(CaptureRequest.SENSOR_SENSITIVITY, v.iso)
            val (t, _) = clampShutter(v.shutterNs, p.fps, caps.exposureRangeNs)
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, t)
            b.set(CaptureRequest.SENSOR_FRAME_DURATION, 1_000_000_000L / p.fps)
        }
        if (v.kelvin != null && caps.manualSensor) {
            b.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
            b.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            val g = WhiteBalance.gains(v.kelvin)
            b.set(CaptureRequest.COLOR_CORRECTION_GAINS,
                android.hardware.camera2.params.RggbChannelVector(g[0], g[1], g[2], g[3]))
            // TODO(verify): COLOR_CORRECTION_TRANSFORM identitas sering perlu diset eksplisit di HAL tertentu.
            b.set(CaptureRequest.COLOR_CORRECTION_TRANSFORM, android.hardware.camera2.params.ColorSpaceTransform(
                intArrayOf(1, 1, 0, 1, 0, 1, 0, 1, 1, 1, 0, 1, 0, 1, 0, 1, 1, 1)))
        }
        if (v.focusDiopter != null && caps.minFocusDiopter > 0f) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            b.set(CaptureRequest.LENS_FOCUS_DISTANCE, v.focusDiopter.coerceIn(0f, caps.minFocusDiopter))
        } else {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        }
        return b.build()
    }
}
