package app.twincam.camera.video

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import app.twincam.R
import app.twincam.camera.capability.CameraCaps
import app.twincam.camera.capability.CapabilityProbe
import app.twincam.camera.capability.CapabilityReport
import app.twincam.camera.capability.StreamSelector
import app.twincam.codec.OutputSpec
import app.twincam.codec.RecordingSession
import app.twincam.codec.SessionConfig
import app.twincam.codec.SessionStartException
import app.twincam.codec.VideoSpec
import app.twincam.core.Clock
import app.twincam.core.Tag
import app.twincam.core.logE
import app.twincam.core.logI
import app.twincam.domain.model.*
import app.twincam.gl.GlPipeline
import app.twincam.gl.RenderTarget
import app.twincam.gl.SourceConfig
import app.twincam.storage.LutWriter
import app.twincam.storage.MediaStoreWriter
import app.twincam.storage.StorageEstimator
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

/** Status yang dipantulkan ke UI. */
data class CoordState(
    val rec: RecState = RecState.IDLE,
    val elapsedMs: Long = 0,
    val formatLabel: String = "",
    val stab: StabStatus = StabStatus(),
    val storage: StorageUi = StorageUi(),
    val banner: UiMsg? = null,
    val bannerCritical: Boolean = false,
    val logEnabled: Boolean = true,
    val sourceUpscale: Boolean = false,
    val lastSaved: List<Uri> = emptyList(),
    val proClamped: Boolean = false,
    val uprightW: Int = 1920,
    val uprightH: Int = 2560,
)

/**
 * Orkestrasi + state machine (Architecture §5.5). Semua event lewat satu Channel → diproses berurutan.
 * Satu-satunya jalur berhenti: RecordingSession.finalize().
 */
class RecordingCoordinator(private val context: Context, private val scope: CoroutineScope) {
    private val probe = CapabilityProbe(context)
    private val store = MediaStoreWriter(context)
    private val cam = Camera2Session(context)
    private val cmds = Channel<Cmd>(Channel.UNLIMITED)

    private val _state = MutableStateFlow(CoordState())
    val state: StateFlow<CoordState> = _state
    private val _messages = MutableSharedFlow<UiMsg>(extraBufferCapacity = 8)
    val messages: SharedFlow<UiMsg> = _messages
    val report: CapabilityReport get() = probe.report()

    private var gl: GlPipeline? = null
    private var session: RecordingSession? = null
    private var swapper: CameraSwapper? = null
    private var cfg: VideoConfig? = null
    private var curCaps: CameraCaps? = null
    private var sourceFor: HashMap<String, SourceConfig> = HashMap()
    private var previewTarget: RenderTarget? = null
    private var previewSurface: Cmd.PreviewSurface? = null
    private var recState = RecState.IDLE
    private var evIndex = 0
    private var focusPoint: SensorPoint? = null
    private var zoom = 1f
    private var zebra = false
    private var peaking = false
    private val proByCam = HashMap<String, ProValues>()
    private var lastRecAt = 0L
    private var lastSwapAt = 0L
    private var bitrates: List<Long> = emptyList()
    private var tickJob: Job? = null
    private var thermalJob: Job? = null
    private var thermalCountdown: Job? = null
    private val thermal = app.twincam.thermal.ThermalMonitor(context)

    init {
        scope.launch { for (c in cmds) handle(c) }
        scope.launch { cam.stab.collect { s -> _state.update { it.copy(stab = s) } } }
        scope.launch {
            cam.events.collect { e ->
                if (e is CameraEvent.Disconnected || e is CameraEvent.Error) {
                    if (recState == RecState.RECORDING || recState == RecState.SWAPPING) send(Cmd.Fault(Reason.CAMERA_LOST))
                }
            }
        }
        thermalJob = scope.launch { thermal.levels.collect { onThermal(it) } }
    }

    fun send(c: Cmd) { cmds.trySend(c) }

    private fun transition(e: RecEvent): Boolean {
        val n = RecordingStateMachine.next(recState, e) ?: return false
        recState = n; _state.update { it.copy(rec = n) }; return true
    }

    private suspend fun handle(c: Cmd) {
        try {
            when (c) {
                is Cmd.Prepare -> prepare(c.cfg)
                Cmd.Rec -> startRec()
                Cmd.Stop -> stopRec(Reason.USER)
                Cmd.Swap -> swap()
                is Cmd.Fault -> stopRec(c.reason)
                is Cmd.Zoom -> { zoom = c.ratio; applyParams() }
                is Cmd.Ev -> { evIndex = c.index; applyParams() }
                is Cmd.Focus -> {
                    val k = curCaps; val src = k?.let { sourceFor[it.id] }
                    if (k != null && src != null) {
                        focusPoint = FocusMapper.toSensor(c.nx, c.ny, gl?.previewAspect ?: 0.75f, src.uprightW, src.uprightH,
                            k.sensorOrientation, k.front, k.activeW, k.activeH)
                        applyParams()
                    }
                }
                is Cmd.Pro -> { curCaps?.let { proByCam[it.id] = c.values }; applyParams() }
                is Cmd.Analysis -> { zebra = c.zebra; peaking = c.peaking; gl?.zebra = zebra; gl?.peaking = peaking }
                is Cmd.PreviewSurface -> setPreview(c)
                Cmd.Release -> release()
            }
        } catch (e: Exception) {
            logE(Tag.CAMERA, "Cmd ${c::class.simpleName} gagal", e)
            if (recState == RecState.RECORDING || recState == RecState.SWAPPING) stopRec(Reason.ENCODER)
        }
    }

    // ---------- prepare ----------
    private suspend fun prepare(c: VideoConfig) {
        if (recState != RecState.IDLE && recState != RecState.READY) return    // dilarang saat rekam
        teardown()
        cfg = c
        val rep = probe.report()
        val caps = (if (c.front) rep.front() else rep.back()) ?: rep.cameras.firstOrNull()
        if (caps == null) { emit(R.string.msg_camera_taken); return }
        curCaps = caps; focusPoint = null

        val fps = c.fps
        val tenBit = c.log && c.mode != CaptureMode.DUAL && rep.codecs.hevcMain10
        if (c.log && c.mode != CaptureMode.DUAL && !tenBit) emit(R.string.msg_log_8bit)
        gl = GlPipeline(fps, tenBit).also { it.start(); it.zebra = zebra; it.peaking = peaking
            it.previewLog = c.log && c.mode != CaptureMode.DUAL }
        swapper = CameraSwapper(cam, gl!!)

        // Pilih sumber untuk kedua kamera sekarang (dipakai ulang saat swap).
        sourceFor.clear()
        var upscale = false
        for (k in rep.cameras) {
            val picked = chooseSource(k, c)
            if (picked == null) {
                // Dual wajib punya sumber 4:3 (D-05); untuk kamera lain di Video tunggal cukup dilewati.
                if (c.mode == CaptureMode.DUAL && k.id == caps.id) { emit(R.string.msg_dual_unavailable); return }
                continue
            }
            if (picked.second) upscale = true
            sourceFor[k.id] = picked.first
        }
        val src = sourceFor[caps.id] ?: run { emit(R.string.msg_dual_unavailable); return }
        if (upscale) emit(R.string.msg_upscale)

        gl!!.timestampIsBoottime = caps.timestampRealtime
        gl!!.setSourceSize(src)
        if (!cam.open(caps.id, 3000)) { emit(R.string.msg_camera_taken); return }
        val ok = cam.startStreaming(gl!!.cameraSurface!!, caps, paramsFor(caps))
        if (!ok) { emit(R.string.msg_camera_taken); cam.close(); return }
        previewSurface?.let { setPreview(it) }
        if (c.log && c.mode != CaptureMode.DUAL) LutWriter.writeIfMissing(context)
        recState = RecState.IDLE; transition(RecEvent.PREPARED)
        _state.update { it.copy(formatLabel = label(c), logEnabled = c.mode != CaptureMode.DUAL, sourceUpscale = upscale,
            uprightW = src.uprightW, uprightH = src.uprightH) }
        logI(Tag.CAMERA, "Prepared ${caps.id} src=${src.width}x${src.height}")
    }

    /** @return (SourceConfig, upscale) */
    private fun chooseSource(k: CameraCaps, c: VideoConfig): Pair<SourceConfig, Boolean>? {
        return if (c.mode == CaptureMode.DUAL) {
            val p = StreamSelector.pickDual(k.sizes30) ?: return null
            Pair(SourceConfig(p.width, p.height, k.sensorOrientation, k.front), p.upscale)
        } else {
            val (w, h) = singleOutputSize(c)
            val p = StreamSelector.pickSingle(k.sizes30.ifEmpty { k.sizes }, k.sensorOrientation, w, h) ?: return null
            Pair(SourceConfig(p.width, p.height, k.sensorOrientation, k.front), p.upscale)
        }
    }

    private fun singleOutputSize(c: VideoConfig): Pair<Int, Int> = when {
        c.aspect == Aspect.A9x16 -> Pair(1080, 1920)               // F-08: 9:16 dibatasi 1080×1920
        c.uhd -> Pair(3840, 2160)
        else -> Pair(1920, 1080)
    }

    private fun paramsFor(k: CameraCaps) = RequestParams(
        fps = cfg?.fps ?: 30, zoom = zoom, evIndex = evIndex,
        wantOis = cfg?.stabilize ?: true, wantEis = cfg?.stabilize ?: true,
        pro = proByCam[k.id] ?: ProValues(), focusPoint = focusPoint,
        rawLook = cfg?.let { it.log && it.mode != CaptureMode.DUAL } ?: false,
    )

    private fun applyParams() { curCaps?.let { cam.apply(paramsFor(it)) } }

    private fun label(c: VideoConfig): String {
        val codec = if (c.codec == Codec.HEVC) "HEVC" else "H.264"
        return if (c.mode == CaptureMode.DUAL) "DUAL · 1080P${c.fps} · $codec"
        else "${if (c.uhd) "4K" else "1080P"}${c.fps} · $codec · LOG:${if (c.log) "ON" else "OFF"}"
    }

    // ---------- preview ----------
    private fun setPreview(p: Cmd.PreviewSurface) {
        previewSurface = p
        val g = gl ?: return
        previewTarget?.let { g.removeTarget(it) }; previewTarget = null
        val s = p.surface ?: return
        if (!s.isValid) return
        val t = RenderTarget(s, p.w, p.h, isEncoder = false)
        g.previewAspect = p.w.toFloat() / p.h
        g.addTarget(t); previewTarget = t
    }

    // ---------- rec ----------
    private suspend fun startRec() {
        val now = Clock.nowNs() / 1_000_000
        if (now - lastRecAt < 500) return                         // debounce REC 500 ms
        lastRecAt = now
        val c = cfg ?: return; val g = gl ?: return
        if (recState != RecState.READY) return
        val dual = c.mode == CaptureMode.DUAL
        val h264 = c.codec == Codec.H264
        val hi = c.quality == Quality.HIGH
        val outs: List<OutputSpec> = if (dual) listOf(
            OutputSpec(VideoSpec(c.codec, 1920, 1080, c.fps, StorageEstimator.defaultBitrateBps(1920, 1080, c.fps, hi, h264)), "_16x9"),
            OutputSpec(VideoSpec(c.codec, 1080, 1920, c.fps, StorageEstimator.defaultBitrateBps(1080, 1920, c.fps, hi, h264)), "_9x16"),
        ) else {
            val (w, h) = singleOutputSize(c)
            val tenBit = c.log && g.supportsTenBit && report.codecs.hevcMain10 && c.codec == Codec.HEVC
            listOf(OutputSpec(
                VideoSpec(c.codec, w, h, c.fps, StorageEstimator.defaultBitrateBps(w, h, c.fps, hi, h264), tenBit),
                suffix = "", logOn = c.log, mirror = c.mirrorFront))
        }
        val s = RecordingSession(g, store, SessionConfig(outs, c.audioGranted, c.audioCamcorder))
        try { s.start() } catch (e: SessionStartException) {
            logE(Tag.CODEC, "start gagal", e)
            emit(if (dual) R.string.msg_dual_unavailable else R.string.msg_camera_taken); return
        }
        if (s.fellBackToH264 && dual) emit(R.string.msg_dual_fallback)
        session = s
        bitrates = outs.map { if (s.fellBackToH264) (it.spec.bitrate * 1.5).toLong() else it.spec.bitrate }
        transition(RecEvent.REC)
        _state.update { it.copy(banner = if (!s.hasAudio && c.audioGranted.not()) UiMsg(R.string.msg_no_audio) else null) }
        startTicker(s, outs.size)
    }

    private fun startTicker(s: RecordingSession, files: Int) {
        tickJob?.cancel()
        tickJob = scope.launch {
            val bps = StorageEstimator.bytesPerSec(bitrates, files, s.hasAudio)
            while (isActive) {
                _state.update { it.copy(elapsedMs = (Clock.nowNs() - s.startNs) / 1_000_000) }
                val free = StatFs(Environment.getExternalStorageDirectory().path).availableBytes
                val rem = StorageEstimator.remainingSec(free, bps)
                val warn = StorageEstimator.shouldWarn(rem)
                _state.update { it.copy(storage = StorageUi(rem, warn)) }
                if (warn && _state.value.banner == null) _state.update { it.copy(banner = UiMsg(R.string.msg_storage_low), bannerCritical = false) }
                if (StorageEstimator.shouldStop(free)) { emit(R.string.msg_storage_full); send(Cmd.Fault(Reason.STORAGE)); return@launch }
                if (s.encoderError != null) { send(Cmd.Fault(Reason.ENCODER)); return@launch }
                delay(200)
            }
        }
    }

    private suspend fun stopRec(reason: Reason) {
        if (recState != RecState.RECORDING && recState != RecState.SWAPPING) return
        transition(if (reason == Reason.USER) RecEvent.STOP else RecEvent.FAULT)
        tickJob?.cancel(); thermalCountdown?.cancel()
        val s = session ?: run { transition(RecEvent.FINALIZED); return }
        val uris = withContext(Dispatchers.IO) { s.finalize() }          // satu-satunya jalur henti
        session = null
        transition(RecEvent.FINALIZED)
        _state.update { it.copy(lastSaved = uris, banner = null, elapsedMs = 0) }
        emit(if (uris.size >= 2) R.string.msg_saved_dual else R.string.msg_saved_one)
        if (reason == Reason.CAMERA_LOST) emit(R.string.msg_camera_taken)
    }

    // ---------- swap ----------
    private suspend fun swap() {
        val now = Clock.nowNs() / 1_000_000
        if (now - lastSwapAt < 700) return                        // debounce 700 ms
        val from = curCaps ?: return; val sw = swapper ?: return
        if (recState == RecState.RECORDING) { if (!transition(RecEvent.SWAP)) return }
        else if (recState != RecState.READY) return              // SWAP ganda diabaikan (AC-01.5)
        lastSwapAt = now
        val rep = probe.report()
        val to = (if (from.front) rep.back() else rep.front()) ?: return
        val m = sw.swap(from, to, { sourceFor[it.id] ?: sourceFor.values.first() }, ::paramsFor)
        if (m.ok) {
            curCaps = to; focusPoint = null
            cfg = cfg?.copy(front = to.front)
            if (m.swapMs > 800) logI(Tag.CAMERA, "swap lambat ${m.swapMs} ms (AC-01.3 p95 800)")
        } else emit(R.string.msg_swap_fail)
        if (recState == RecState.SWAPPING) transition(if (m.ok) RecEvent.SWAP_DONE else RecEvent.SWAP_TIMEOUT)
    }

    // ---------- thermal ----------
    private fun onThermal(l: ThermalLevel) {
        when (l) {
            ThermalLevel.NORMAL -> { thermalCountdown?.cancel(); _state.update { if (it.banner?.resId == R.string.msg_thermal_warm) it.copy(banner = null) else it } }
            ThermalLevel.MODERATE -> { emit(R.string.msg_thermal_warm); _state.update { it.copy(banner = UiMsg(R.string.msg_thermal_warm), bannerCritical = false) } }
            ThermalLevel.SEVERE -> if (recState == RecState.RECORDING || recState == RecState.SWAPPING) {
                thermalCountdown?.cancel()
                thermalCountdown = scope.launch {
                    for (n in 30 downTo 1) {
                        _state.update { it.copy(banner = UiMsg(R.string.msg_thermal_severe, n), bannerCritical = true) }
                        delay(1000)
                    }
                    send(Cmd.Fault(Reason.THERMAL))
                }
            } else _state.update { it.copy(banner = UiMsg(R.string.msg_thermal_warm)) }
            ThermalLevel.CRITICAL -> send(Cmd.Fault(Reason.THERMAL))   // tanpa penurunan kualitas diam-diam
        }
    }

    // ---------- lifecycle ----------
    private suspend fun teardown() {
        previewTarget?.let { gl?.removeTarget(it) }; previewTarget = null
        cam.close()
        gl?.release(); gl = null; swapper = null
    }

    private suspend fun release() {
        if (recState == RecState.RECORDING || recState == RecState.SWAPPING) stopRec(Reason.BACKGROUND)
        teardown()
        recState = RecState.IDLE; _state.update { it.copy(rec = RecState.IDLE) }
    }

    fun latestUri(): Uri? = store.latestUri()
    fun shutdown() { thermalJob?.cancel(); cam.shutdown(); cmds.close() }
    private fun emit(res: Int, arg: Int? = null) { _messages.tryEmit(UiMsg(res, arg)) }
}
