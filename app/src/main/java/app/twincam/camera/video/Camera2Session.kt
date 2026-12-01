package app.twincam.camera.video

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import app.twincam.camera.capability.CameraCaps
import app.twincam.core.Tag
import app.twincam.core.logE
import app.twincam.core.logW
import app.twincam.domain.model.StabStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

sealed interface CameraEvent {
    data class Opened(val id: String) : CameraEvent
    data class Disconnected(val id: String) : CameraEvent
    data class Error(val id: String, val code: Int) : CameraEvent
}

/** Satu CameraDevice + satu CameraCaptureSession pada thread "camera" (Architecture §5.2). */
class Camera2Session(context: Context) {
    private val mgr = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val thread = HandlerThread("camera").also { it.start() }
    private val handler = Handler(thread.looper)
    private val executor = java.util.concurrent.Executor { handler.post(it) }

    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var closed: CompletableDeferred<Unit>? = null
    private var surface: Surface? = null
    private var caps: CameraCaps? = null
    @Volatile private var params: RequestParams? = null

    private val _events = MutableSharedFlow<CameraEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<CameraEvent> = _events
    private val _stab = MutableStateFlow(StabStatus())
    /** Status NYATA dari CaptureResult, bukan permintaan (AC-06.2). */
    val stab: StateFlow<StabStatus> = _stab

    val isOpen get() = device != null

    @SuppressLint("MissingPermission") // izin CAMERA dipastikan UI (F-14)
    suspend fun open(id: String, timeoutMs: Long): Boolean {
        val opened = CompletableDeferred<Boolean>()
        try {
            closed = CompletableDeferred()
            mgr.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) { device = d; opened.complete(true); _events.tryEmit(CameraEvent.Opened(id)) }
                override fun onDisconnected(d: CameraDevice) {
                    _events.tryEmit(CameraEvent.Disconnected(id)); opened.complete(false); d.close()
                }
                override fun onError(d: CameraDevice, error: Int) {
                    logE(Tag.CAMERA, "onError $id code=$error")
                    _events.tryEmit(CameraEvent.Error(id, error)); opened.complete(false); d.close()
                }
                override fun onClosed(d: CameraDevice) { if (device === d) device = null; closed?.complete(Unit) }
            }, handler)
        } catch (e: CameraAccessException) {
            logE(Tag.CAMERA, "openCamera gagal", e); return false
        } catch (e: SecurityException) {
            logE(Tag.CAMERA, "izin kamera hilang", e); return false
        }
        return withTimeoutOrNull(timeoutMs) { opened.await() } ?: false
    }

    suspend fun startStreaming(target: Surface, c: CameraCaps, p: RequestParams): Boolean {
        val d = device ?: return false
        surface = target; caps = c; params = p
        val ready = CompletableDeferred<CameraCaptureSession?>()
        try {
            val cfg = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(target)), executor,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) { ready.complete(s) }
                    override fun onConfigureFailed(s: CameraCaptureSession) { logE(Tag.CAMERA, "configure gagal"); ready.complete(null) }
                })
            d.createCaptureSession(cfg)
        } catch (e: CameraAccessException) { logE(Tag.CAMERA, "createCaptureSession", e); return false }
        catch (e: IllegalStateException) { logE(Tag.CAMERA, "createCaptureSession state", e); return false }
        val s = ready.await() ?: return false
        session = s
        return apply(p)
    }

    /** Terapkan ulang request (zoom/EV/Pro). Aman dipanggil dari thread mana pun. */
    fun apply(p: RequestParams): Boolean {
        val s = session ?: return false
        val d = device ?: return false
        val sf = surface ?: return false
        val c = caps ?: return false
        params = p
        return try {
            s.setRepeatingRequest(RequestFactory.build(d, sf, c, p), statusCallback, handler); true
        } catch (e: CameraAccessException) { logE(Tag.CAMERA, "setRepeatingRequest", e); false }
        catch (e: IllegalStateException) { logW(Tag.CAMERA, "session sudah tertutup", e); false }
    }

    private val statusCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, res: TotalCaptureResult) {
            val ois = res.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE) == CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
            val eis = res.get(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE) == CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
            val n = StabStatus(ois, eis)
            if (_stab.value != n) _stab.value = n
        }
    }

    /** stopRepeating → abortCaptures → session.close → device.close; tunggu onClosed (Agent §5.2). */
    suspend fun close() {
        val d = device
        try { session?.stopRepeating(); session?.abortCaptures() } catch (e: Exception) { logW(Tag.CAMERA, "stop/abort", e) }
        try { session?.close() } catch (e: Exception) { logW(Tag.CAMERA, "session.close", e) }
        session = null
        if (d != null) {
            try { d.close() } catch (e: Exception) { logW(Tag.CAMERA, "device.close", e) }
            withTimeoutOrNull(2000) { closed?.await() }
            if (device === d) device = null
        }
    }

    fun shutdown() { thread.quitSafely() }
}
