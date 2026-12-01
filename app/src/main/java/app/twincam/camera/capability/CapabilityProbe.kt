package app.twincam.camera.capability

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics as CC
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import org.json.JSONArray
import org.json.JSONObject

data class CameraCaps(
    val id: String, val front: Boolean, val sensorOrientation: Int,
    val sizes: List<IntArray>,                 // PRIVATE (OES) — ukuran sensor
    val sizes30: List<IntArray>,               // yang mendukung >= 30 fps
    val fpsRanges: List<IntArray>,
    val raw: Boolean, val manualSensor: Boolean,
    val ois: Boolean, val eis: Boolean,
    val zoomMin: Float, val zoomMax: Float,
    val timestampRealtime: Boolean,
    val isoRange: IntArray?, val exposureRangeNs: LongArray?, val minFocusDiopter: Float,
    val hlg10: Boolean,
    val activeW: Int = 4000, val activeH: Int = 3000,
    val tonemapModes: List<Int> = emptyList(),
    val nrModes: List<Int> = emptyList(),
    val edgeModes: List<Int> = emptyList(),
)

data class CodecCaps(val hevc: Boolean, val hevcMain10: Boolean, val h264: Boolean)

data class CapabilityReport(val cameras: List<CameraCaps>, val codecs: CodecCaps) {
    fun back() = cameras.firstOrNull { !it.front }
    fun front() = cameras.firstOrNull { it.front }
    fun byId(id: String) = cameras.firstOrNull { it.id == id }

    fun toJson(): String = JSONObject().apply {
        put("codecs", JSONObject().put("hevc", codecs.hevc).put("hevcMain10", codecs.hevcMain10).put("h264", codecs.h264))
        put("cameras", JSONArray().also { arr ->
            for (c in cameras) arr.put(JSONObject().apply {
                put("id", c.id); put("front", c.front); put("sensorOrientation", c.sensorOrientation)
                put("sizesPrivate", JSONArray(c.sizes.map { "${it[0]}x${it[1]}" }))
                put("sizes30fps", JSONArray(c.sizes30.map { "${it[0]}x${it[1]}" }))
                put("fpsRanges", JSONArray(c.fpsRanges.map { "${it[0]}-${it[1]}" }))
                put("raw", c.raw); put("manualSensor", c.manualSensor)
                put("ois", c.ois); put("eis", c.eis)
                put("zoom", "${c.zoomMin}-${c.zoomMax}"); put("timestampRealtime", c.timestampRealtime)
                put("iso", c.isoRange?.joinToString("-")); put("exposureNs", c.exposureRangeNs?.joinToString("-"))
                put("minFocusDiopter", c.minFocusDiopter); put("hlg10", c.hlg10)
            })
        })
        // S-01 ringkas
        put("S01_dual_source", back()?.let { StreamSelector.pickDual(it.sizes30)?.let { p -> "${p.width}x${p.height} upscale=${p.upscale}" } } ?: "TIDAK ADA")
    }.toString(2)
}

/** Fase 0: baca kemampuan perangkat; hasil di-cache. Tidak ada hardcode (Architecture §1.6). */
class CapabilityProbe(private val context: Context) {
    @Volatile private var cached: CapabilityReport? = null

    fun report(): CapabilityReport = cached ?: probe().also { cached = it }

    private fun probe(): CapabilityReport {
        val mgr = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cams = mgr.cameraIdList.mapNotNull { id ->
            val c = mgr.getCameraCharacteristics(id)
            val facing = c.get(CC.LENS_FACING)
            if (facing != CC.LENS_FACING_BACK && facing != CC.LENS_FACING_FRONT) return@mapNotNull null
            // Hanya kamera logis utama per sisi (id dari cameraIdList sudah logis; fisik tersembunyi diabaikan).
            val map = c.get(CC.SCALER_STREAM_CONFIGURATION_MAP) ?: return@mapNotNull null
            val sizes = map.getOutputSizes(SurfaceTexture::class.java)?.map { intArrayOf(it.width, it.height) } ?: emptyList()
            val sizes30 = sizes.filter { s ->
                val d = map.getOutputMinFrameDuration(SurfaceTexture::class.java, android.util.Size(s[0], s[1]))
                d in 1..34_000_000L
            }
            val caps = c.get(CC.REQUEST_AVAILABLE_CAPABILITIES)?.toList() ?: emptyList()
            val ois = c.get(CC.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)?.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) == true
            val eis = c.get(CC.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true
            val zoom = c.get(CC.CONTROL_ZOOM_RATIO_RANGE)
            val profiles = c.get(CC.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
            CameraCaps(
                id = id, front = facing == CC.LENS_FACING_FRONT,
                sensorOrientation = c.get(CC.SENSOR_ORIENTATION) ?: 90,
                sizes = sizes, sizes30 = sizes30,
                fpsRanges = c.get(CC.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.map { intArrayOf(it.lower, it.upper) } ?: emptyList(),
                raw = caps.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW),
                manualSensor = caps.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR),
                ois = ois, eis = eis,
                zoomMin = zoom?.lower ?: 1f, zoomMax = zoom?.upper ?: 1f,
                timestampRealtime = c.get(CC.SENSOR_INFO_TIMESTAMP_SOURCE) == CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME,
                isoRange = c.get(CC.SENSOR_INFO_SENSITIVITY_RANGE)?.let { intArrayOf(it.lower, it.upper) },
                exposureRangeNs = c.get(CC.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.let { longArrayOf(it.lower, it.upper) },
                minFocusDiopter = c.get(CC.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f,
                hlg10 = profiles != null,
                activeW = c.get(CC.SENSOR_INFO_ACTIVE_ARRAY_SIZE)?.width() ?: 4000,
                activeH = c.get(CC.SENSOR_INFO_ACTIVE_ARRAY_SIZE)?.height() ?: 3000,
                tonemapModes = c.get(CC.TONEMAP_AVAILABLE_TONE_MAP_MODES)?.toList() ?: emptyList(),
                nrModes = c.get(CC.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)?.toList() ?: emptyList(),
                edgeModes = c.get(CC.EDGE_AVAILABLE_EDGE_MODES)?.toList() ?: emptyList(),
            )
        }
        // Satu kamera per sisi: ambil id numerik terkecil (biasanya kamera utama).
        val picked = cams.groupBy { it.front }.values.map { g -> g.minBy { it.id.toIntOrNull() ?: Int.MAX_VALUE } }
        return CapabilityReport(picked, probeCodecs())
    }

    private fun probeCodecs(): CodecCaps {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }
        fun has(mime: String) = list.any { i -> i.supportedTypes.any { it.equals(mime, true) } }
        val main10 = list.any { i ->
            i.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, true) } &&
                i.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).profileLevels.any {
                    it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
                }
        }
        return CodecCaps(has(MediaFormat.MIMETYPE_VIDEO_HEVC), main10, has(MediaFormat.MIMETYPE_VIDEO_AVC))
    }
}
