package app.twincam.camera.video

import android.view.Surface
import app.twincam.domain.model.*

/** Konfigurasi yang dibutuhkan untuk menyiapkan pipeline video. */
data class VideoConfig(
    val mode: CaptureMode,           // VIDEO, PRO (video), DUAL
    val aspect: Aspect,
    val fps: Int,
    val uhd: Boolean,
    val codec: Codec,
    val quality: Quality,
    val log: Boolean,
    val stabilize: Boolean,
    val front: Boolean,
    val mirrorFront: Boolean,
    val audioCamcorder: Boolean,
    val audioGranted: Boolean,
)

sealed interface Cmd {
    data class Prepare(val cfg: VideoConfig) : Cmd
    data object Rec : Cmd
    data object Stop : Cmd
    data object Swap : Cmd
    data class Fault(val reason: Reason) : Cmd
    data class Zoom(val ratio: Float) : Cmd
    data class Ev(val index: Int) : Cmd
    data class Focus(val nx: Float, val ny: Float) : Cmd
    data class Pro(val values: ProValues) : Cmd
    data class Analysis(val zebra: Boolean, val peaking: Boolean) : Cmd
    data class PreviewSurface(val surface: Surface?, val w: Int, val h: Int) : Cmd
    data object Release : Cmd
}

enum class Reason { BACKGROUND, CAMERA_LOST, STORAGE, THERMAL, ENCODER, USER }

/** Pesan satu kali tampil; id string resource + argumen opsional. */
data class UiMsg(val resId: Int, val arg: Int? = null)
