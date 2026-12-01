package app.twincam.domain.model

enum class CaptureMode { PHOTO, VIDEO, PRO, DUAL }
enum class ProSub { FOTO, VIDEO }
enum class Lens { BACK, FRONT }
enum class Codec { HEVC, H264 }
enum class Quality { STANDARD, HIGH }
enum class Aspect { A16x9, A9x16 }
enum class PhotoFormat { JPEG, RAW, BOTH }
enum class FlashMode { OFF, AUTO, ON }
enum class ProField { ISO, SHUTTER, WB, FOCUS }

data class VideoProfile(val width: Int, val height: Int, val fps: Int) {
    val label get() = (if (height >= 2160 || width >= 2160) "4K" else "1080p").let { "$it$fps" }
}

sealed interface RecordingUi {
    data object Idle : RecordingUi
    data class Recording(val elapsedMs: Long) : RecordingUi
    data class Swapping(val elapsedMs: Long) : RecordingUi
    data object Finalizing : RecordingUi
}

enum class ThermalLevel { NORMAL, MODERATE, SEVERE, CRITICAL }

/** Nilai manual per kamera (AC-01.8). null = AUTO. */
data class ProValues(
    val iso: Int? = null,
    val shutterNs: Long? = null,
    val kelvin: Int? = null,
    val focusDiopter: Float? = null,
)

data class ProState(val perCamera: Map<String, ProValues> = emptyMap())

data class StabStatus(val ois: Boolean = false, val eis: Boolean = false)

data class StorageUi(val remainingSec: Long? = null, val low: Boolean = false)

data class OverlayUi(
    val safeZone: Boolean = true,
    val grid: Boolean = false,
    val zebra: Boolean = false,
    val peaking: Boolean = false,
    val histogram: Boolean = false,
)

data class LogUi(val on: Boolean = false, val enabled: Boolean = true)

data class UiState(
    val mode: CaptureMode = CaptureMode.VIDEO,
    val proSub: ProSub = ProSub.VIDEO,
    val lens: Lens = Lens.BACK,
    val recording: RecordingUi = RecordingUi.Idle,
    val formatLabel: String = "",
    val log: LogUi = LogUi(),
    val pro: ProState = ProState(),
    val stab: StabStatus = StabStatus(),
    val storage: StorageUi = StorageUi(),
    val thermal: ThermalLevel = ThermalLevel.NORMAL,
    val overlays: OverlayUi = OverlayUi(),
    val aspect: Aspect = Aspect.A16x9,
    val fps: Int = 30,
    val banner: UiBanner? = null,
    val uhd: Boolean = false,
    val codec: Codec = Codec.HEVC,
    val quality: Quality = Quality.STANDARD,
    val flash: FlashMode = FlashMode.OFF,
    val timerSec: Int = 0,
    val photoRatio43: Boolean = true,
    val photoFormat: PhotoFormat = PhotoFormat.JPEG,
    val rawAvailable: Boolean = false,
    val cameraGranted: Boolean = false,
    val audioGranted: Boolean = false,
    val audioAsked: Boolean = false,
    val proPanel: ProField? = null,
    val activePro: ProValues = ProValues(),
    val proRanges: ProRanges = ProRanges(),
    val proClamped: Boolean = false,
    val uprightW: Int = 1920,
    val uprightH: Int = 2560,
    val sourceUpscale: Boolean = false,
    val settingsOpen: Boolean = false,
    val lastUri: String? = null,
    val battery: Int = 100,
    val locked: Boolean = false,
    val oisAvailable: Boolean = false,
    val eisAvailable: Boolean = false,
    val stabilize: Boolean = true,
    val settings: AppSettings = AppSettings(),
)

data class UiBanner(val resId: Int, val arg: Int? = null, val critical: Boolean = false)

/** Rentang slider Pro dari CameraCharacteristics (AC-09.1). */
data class ProRanges(
    val isoMin: Int = 50, val isoMax: Int = 6400,
    val shutterMinNs: Long = 100_000, val shutterMaxNs: Long = 33_000_000,
    val minFocusDiopter: Float = 10f,
)

data class AppSettings(
    val codec: Codec = Codec.HEVC,
    val quality: Quality = Quality.STANDARD,
    val audioCamcorder: Boolean = true,
    val mirrorFront: Boolean = false,
    val grid: Boolean = false,
    val safeZoneDefault: Boolean = true,
    val shutterSound: Boolean = true,
    val haptic: Boolean = true,
)
