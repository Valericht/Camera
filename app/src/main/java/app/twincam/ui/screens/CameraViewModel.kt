package app.twincam.ui.screens

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.BatteryManager
import android.view.Surface
import androidx.camera.core.Preview
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import app.twincam.camera.CameraOwner
import app.twincam.camera.Owner
import app.twincam.camera.photo.PhotoController
import app.twincam.camera.video.*
import app.twincam.domain.model.*
import app.twincam.storage.MediaStoreWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/** Hanya menerima intent dan memancarkan StateFlow<UiState> (Architecture §13). */
class CameraViewModel(app: Application) : AndroidViewModel(app) {
    private val coord = RecordingCoordinator(app, viewModelScope)
    private val store = MediaStoreWriter(app)
    private val photo = PhotoController(app, store)
    private val owner = CameraOwner()
    private val prefs = app.getSharedPreferences("twincam", Context.MODE_PRIVATE)

    private val _ui = MutableStateFlow(UiState(settings = loadSettings()).let {
        it.copy(codec = it.settings.codec, quality = it.settings.quality,
            overlays = it.overlays.copy(safeZone = it.settings.safeZoneDefault, grid = it.settings.grid))
    })
    val ui: StateFlow<UiState> = _ui
    private val _toasts = MutableSharedFlow<UiMsg>(extraBufferCapacity = 8)
    val toasts: SharedFlow<UiMsg> = _toasts

    private var lifecycleOwner: LifecycleOwner? = null
    private var photoProvider: Preview.SurfaceProvider? = null

    init {
        viewModelScope.launch { coord.messages.collect { _toasts.tryEmit(it) } }
        viewModelScope.launch {
            coord.state.collect { c ->
                _ui.update { u ->
                    u.copy(
                        recording = when (c.rec) {
                            RecState.RECORDING -> RecordingUi.Recording(c.elapsedMs)
                            RecState.SWAPPING -> RecordingUi.Swapping(c.elapsedMs)
                            RecState.FINALIZING -> RecordingUi.Finalizing
                            else -> RecordingUi.Idle
                        },
                        formatLabel = c.formatLabel.ifEmpty { u.formatLabel },
                        stab = c.stab, storage = c.storage,
                        banner = c.banner?.let { UiBanner(it.resId, it.arg, c.bannerCritical) },
                        log = u.log.copy(enabled = c.logEnabled && u.mode != CaptureMode.PHOTO && c.rec != RecState.RECORDING && c.rec != RecState.SWAPPING),
                        uprightW = c.uprightW, uprightH = c.uprightH, sourceUpscale = c.sourceUpscale,
                        locked = c.rec == RecState.RECORDING || c.rec == RecState.SWAPPING || c.rec == RecState.FINALIZING,
                        lastUri = c.lastSaved.lastOrNull()?.toString() ?: u.lastUri,
                    )
                }
            }
        }
        refreshCapabilities()
        viewModelScope.launch { refreshThumb(); while (true) { updateBattery(); delay(30_000) } }
    }

    private fun refreshCapabilities() = viewModelScope.launch {
        if (!_ui.value.cameraGranted) return@launch
        val rep = withContext(Dispatchers.Default) { coord.report }   // probing tidak di main
        val c = (if (_ui.value.lens == Lens.FRONT) rep.front() else rep.back()) ?: return@launch
        _ui.update { u ->
            u.copy(
                oisAvailable = c.ois, eisAvailable = c.eis, rawAvailable = photo.rawSupported && c.raw,
                proRanges = ProRanges(
                    c.isoRange?.get(0) ?: 50, c.isoRange?.get(1) ?: 6400,
                    c.exposureRangeNs?.get(0) ?: 100_000, c.exposureRangeNs?.get(1) ?: 33_000_000, c.minFocusDiopter),
            )
        }
    }

    // ---------- izin ----------
    fun onPermissions(camera: Boolean, audio: Boolean) {
        _ui.update { it.copy(cameraGranted = camera, audioGranted = audio) }
        if (camera) { refreshCapabilities(); reconfigure() }
    }
    fun onAudioAsked() = _ui.update { it.copy(audioAsked = true) }

    // ---------- lifecycle ----------
    fun attach(owner: LifecycleOwner) { lifecycleOwner = owner }
    fun onPhotoSurfaceProvider(p: Preview.SurfaceProvider) { photoProvider = p; if (_ui.value.mode == CaptureMode.PHOTO) bindPhoto() }

    /** D-08: rekaman hanya foreground; ke background → finalize aman. */
    fun onBackground() { coord.send(Cmd.Fault(Reason.BACKGROUND)); coord.send(Cmd.Release) }
    fun onForeground() { if (_ui.value.cameraGranted) reconfigure() }

    // ---------- mode & konfigurasi ----------
    fun selectMode(m: CaptureMode) { if (_ui.value.locked || m == _ui.value.mode) return; _ui.update { it.copy(mode = m, proPanel = null) }; reconfigure() }
    fun selectProSub(s: ProSub) { if (_ui.value.locked) return; _ui.update { it.copy(proSub = s, proPanel = null) }; reconfigure() }
    fun setAspect(a: Aspect) { if (_ui.value.locked) return; _ui.update { it.copy(aspect = a) }; reconfigure() }
    fun setFps(f: Int) { if (_ui.value.locked) return; _ui.update { it.copy(fps = f) }; reconfigure() }
    fun toggleUhd() { if (_ui.value.locked) return; _ui.update { it.copy(uhd = !it.uhd) }; reconfigure() }
    fun toggleStabilize() { _ui.update { it.copy(stabilize = !it.stabilize) }; if (!_ui.value.locked) reconfigure() }
    fun toggleLog() {
        val u = _ui.value
        if (!u.log.enabled || u.locked || u.mode == CaptureMode.DUAL || u.mode == CaptureMode.PHOTO) return
        _ui.update { it.copy(log = it.log.copy(on = !it.log.on)) }; reconfigure()
    }

    private fun isVideoPipeline(u: UiState) = u.mode == CaptureMode.VIDEO || u.mode == CaptureMode.DUAL || (u.mode == CaptureMode.PRO && u.proSub == ProSub.VIDEO)

    private fun reconfigure() {
        val u = _ui.value
        if (!u.cameraGranted) return
        viewModelScope.launch {
            if (isVideoPipeline(u)) {
                owner.switchTo(Owner.VIDEO_CAMERA2, { photo.unbind() }, { })
                val s = u.settings
                coord.send(Cmd.Prepare(VideoConfig(
                    mode = u.mode, aspect = u.aspect, fps = u.fps, uhd = u.uhd && u.mode != CaptureMode.DUAL,
                    codec = s.codec, quality = s.quality, log = u.log.on && u.mode != CaptureMode.DUAL,
                    stabilize = u.stabilize, front = u.lens == Lens.FRONT, mirrorFront = s.mirrorFront,
                    audioCamcorder = s.audioCamcorder, audioGranted = u.audioGranted)))
            } else {
                // Camera2 dilepas dulu sebelum CameraX (CameraOwner)
                owner.switchTo(Owner.PHOTO_CAMERAX, { coord.send(Cmd.Release); delay(400) }, { })
                bindPhoto()
            }
        }
    }

    private fun bindPhoto() {
        val lo = lifecycleOwner ?: return; val sp = photoProvider ?: return
        val u = _ui.value
        photo.bind(lo, u.lens, u.photoRatio43, sp) { photo.setFlash(u.flash) }
    }

    // ---------- aksi utama ----------
    fun onShutter() {
        val u = _ui.value
        when {
            !isVideoPipeline(u) -> {
                viewModelScope.launch {
                    if (u.timerSec > 0) delay(u.timerSec * 1000L)
                    photo.takePhoto { uri -> if (uri != null) { _ui.update { it.copy(lastUri = uri.toString()) }; _toasts.tryEmit(UiMsg(app.twincam.R.string.msg_saved_one)) } }
                }
            }
            u.recording is RecordingUi.Idle -> coord.send(Cmd.Rec)
            else -> coord.send(Cmd.Stop)
        }
    }

    /** Swap selalu aktif; tap saat swap berlangsung diabaikan oleh state machine (AC-01.5). */
    fun onSwap() {
        val u = _ui.value
        if (isVideoPipeline(u)) { coord.send(Cmd.Swap); _ui.update { it.copy(lens = if (it.lens == Lens.BACK) Lens.FRONT else Lens.BACK) }; viewModelScope.launch { delay(1500); refreshCapabilities() } }
        else { _ui.update { it.copy(lens = if (it.lens == Lens.BACK) Lens.FRONT else Lens.BACK) }; bindPhoto(); refreshCapabilities() }
    }

    fun onFocusTap(nx: Float, ny: Float) { if (isVideoPipeline(_ui.value)) coord.send(Cmd.Focus(nx, ny)) }
    fun onZoom(ratio: Float) { if (isVideoPipeline(_ui.value)) coord.send(Cmd.Zoom(ratio)) else photo.setZoom(ratio) }
    fun onPreviewSurface(s: Surface?, w: Int, h: Int) = coord.send(Cmd.PreviewSurface(s, w, h))

    // ---------- foto ----------
    fun cycleFlash() { _ui.update { it.copy(flash = FlashMode.values()[(it.flash.ordinal + 1) % 3]) }; photo.setFlash(_ui.value.flash) }
    fun cycleTimer() { _ui.update { it.copy(timerSec = when (it.timerSec) { 0 -> 3; 3 -> 10; else -> 0 }) } }
    fun setPhotoRatio(r43: Boolean) { _ui.update { it.copy(photoRatio43 = r43) }; bindPhoto() }
    fun setPhotoFormat(f: PhotoFormat) { _ui.update { it.copy(photoFormat = f) } }

    // ---------- Pro ----------
    fun openProPanel(f: ProField?) = _ui.update { it.copy(proPanel = if (it.proPanel == f) null else f) }
    fun setPro(v: ProValues) {
        _ui.update { it.copy(activePro = v) }
        coord.send(Cmd.Pro(v))
    }
    fun toggleZebra() { _ui.update { it.copy(overlays = it.overlays.copy(zebra = !it.overlays.zebra)) }; pushAnalysis() }
    fun togglePeaking() { _ui.update { it.copy(overlays = it.overlays.copy(peaking = !it.overlays.peaking)) }; pushAnalysis() }
    fun toggleHistogram() { _ui.update { it.copy(overlays = it.overlays.copy(histogram = !it.overlays.histogram)) } }
    private fun pushAnalysis() { val o = _ui.value.overlays; coord.send(Cmd.Analysis(o.zebra, o.peaking)) }
    fun toggleSafeZone() {
        val on = !_ui.value.overlays.safeZone
        _ui.update { it.copy(overlays = it.overlays.copy(safeZone = on)) }
        prefs.edit().putBoolean("safeZone", on).apply()      // diingat antar sesi (AC-03.3)
    }

    // ---------- pengaturan ----------
    fun openSettings(open: Boolean) = _ui.update { it.copy(settingsOpen = open) }
    fun updateSettings(s: AppSettings) {
        if (_ui.value.locked) return
        prefs.edit().putString("codec", s.codec.name).putString("quality", s.quality.name).putBoolean("camcorder", s.audioCamcorder)
            .putBoolean("mirror", s.mirrorFront).putBoolean("grid", s.grid).putBoolean("safeZone", s.safeZoneDefault)
            .putBoolean("shutterSound", s.shutterSound).putBoolean("haptic", s.haptic).apply()
        _ui.update { it.copy(settings = s, overlays = it.overlays.copy(grid = s.grid)) }
        reconfigure()
    }
    private fun loadSettings() = AppSettings(
        codec = Codec.valueOf(prefs.getString("codec", "HEVC")!!), quality = Quality.valueOf(prefs.getString("quality", "STANDARD")!!),
        audioCamcorder = prefs.getBoolean("camcorder", true), mirrorFront = prefs.getBoolean("mirror", false),
        grid = prefs.getBoolean("grid", false), safeZoneDefault = prefs.getBoolean("safeZone", true),
        shutterSound = prefs.getBoolean("shutterSound", true), haptic = prefs.getBoolean("haptic", true),
    )

    // ---------- util ----------
    private fun updateBattery() {
        val bm = getApplication<Application>().getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        _ui.update { it.copy(battery = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)) }
    }
    private suspend fun refreshThumb() { withContext(Dispatchers.IO) { store.latestUri() }?.let { u -> _ui.update { it.copy(lastUri = u.toString()) } } }

    override fun onCleared() { coord.send(Cmd.Release); coord.shutdown() }
}
