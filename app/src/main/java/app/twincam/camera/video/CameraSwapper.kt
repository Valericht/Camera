package app.twincam.camera.video

import app.twincam.camera.capability.CameraCaps
import app.twincam.core.Clock
import app.twincam.core.Tag
import app.twincam.core.logI
import app.twincam.core.logW
import app.twincam.gl.GlPipeline
import app.twincam.gl.SourceConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

data class SwapMetrics(val ok: Boolean, val swapMs: Long, val closeMs: Long, val openMs: Long, val firstFrameMs: Long, val holdFrames: Long)

/**
 * Urutan swap Architecture §6.1. Encoder/muxer/audio tidak disentuh; Surface OES yang sama dipakai ulang.
 */
class CameraSwapper(private val cam: Camera2Session, private val gl: GlPipeline) {
    companion object { const val TIMEOUT_MS = 3000L }

    private fun ms(from: Long) = (Clock.nowNs() - from) / 1_000_000

    suspend fun swap(
        from: CameraCaps, to: CameraCaps,
        sizeFor: (CameraCaps) -> SourceConfig,
        paramsFor: (CameraCaps) -> RequestParams,
    ): SwapMetrics {
        val t0 = Clock.nowNs()
        gl.beginHold()                                   // t0: freeze (D-02)
        cam.close()                                      // t1
        val closeMs = ms(t0)
        val ok = tryStart(to, sizeFor, paramsFor, TIMEOUT_MS - ms(t0))
        val openMs = ms(t0) - closeMs
        if (ok) {
            val m = SwapMetrics(true, ms(t0), closeMs, openMs, ms(t0) - openMs - closeMs, gl.holdFrames)
            logI(Tag.CAMERA, "swap ok: $m"); return m
        }
        // Gagal/timeout: kembali ke kamera sebelumnya (AC-01.6); rekaman tetap lanjut.
        logW(Tag.CAMERA, "swap ke ${to.id} gagal, kembali ke ${from.id}")
        cam.close()
        tryStart(from, sizeFor, paramsFor, TIMEOUT_MS)
        return SwapMetrics(false, ms(t0), closeMs, openMs, 0, gl.holdFrames)
    }

    private suspend fun tryStart(
        c: CameraCaps, sizeFor: (CameraCaps) -> SourceConfig, paramsFor: (CameraCaps) -> RequestParams, budgetMs: Long,
    ): Boolean {
        val t = Clock.nowNs()
        val budget = budgetMs.coerceAtLeast(500)
        val live = CompletableDeferred<Unit>()
        gl.timestampIsBoottime = c.timestampRealtime
        gl.setSourceSize(sizeFor(c))                     // sebelum createCaptureSession
        gl.endHold { live.complete(Unit) }               // daftar sebelum streaming agar frame pertama tak terlewat
        if (!cam.open(c.id, budget)) return false
        val surface = gl.cameraSurface ?: return false
        if (!cam.startStreaming(surface, c, paramsFor(c))) return false
        val remaining = budget - ms(t)
        val got = withTimeoutOrNull(remaining.coerceAtLeast(200)) { live.await() }
        return got != null
    }
}
