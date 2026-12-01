package app.twincam.camera.photo

import android.content.Context
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import app.twincam.core.Tag
import app.twincam.core.logE
import app.twincam.domain.model.FlashMode
import app.twincam.domain.model.Lens
import app.twincam.storage.MediaStoreWriter
import androidx.camera.core.Camera

/**
 * Foto via CameraX (D-01: CameraX hanya untuk foto). JPEG kualitas maksimum.
 * RAW: TODO(verify) S-03 — belum diimplementasikan; UI menyembunyikan RAW/BOTH (AC-05.3) sampai spike lulus.
 */
class PhotoController(private val context: Context, private val store: MediaStoreWriter) {
    private var provider: ProcessCameraProvider? = null
    private var capture: ImageCapture? = null
    private var camera: Camera? = null

    val rawSupported = false   // TODO(verify): aktifkan setelah S-03 (DngCreator + CaptureResult) lulus di perangkat

    fun bind(owner: LifecycleOwner, lens: Lens, ratio43: Boolean, surfaceProvider: Preview.SurfaceProvider, onReady: () -> Unit) {
        val f = ProcessCameraProvider.getInstance(context)
        f.addListener({
            val p = f.get(); provider = p
            val rs = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy(
                    if (ratio43) AspectRatio.RATIO_4_3 else AspectRatio.RATIO_16_9, AspectRatioStrategy.FALLBACK_RULE_AUTO))
                .build()
            val preview = Preview.Builder().setResolutionSelector(rs).build().also { it.setSurfaceProvider(surfaceProvider) }
            val ic = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setResolutionSelector(rs).build()
            val sel = if (lens == Lens.FRONT) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            p.unbindAll()
            camera = p.bindToLifecycle(owner, sel, preview, ic)
            capture = ic
            onReady()
        }, ContextCompat.getMainExecutor(context))
    }

    fun setFlash(m: FlashMode) {
        capture?.flashMode = when (m) { FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF; FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO; FlashMode.ON -> ImageCapture.FLASH_MODE_ON }
    }

    fun setZoom(ratio: Float) { camera?.cameraControl?.setZoomRatio(ratio) }

    fun takePhoto(onDone: (android.net.Uri?) -> Unit) {
        val ic = capture ?: return onDone(null)
        val name = "TWC_${store.timestamp()}.jpg"
        val entry = store.openImage(name, "image/jpeg")
        // CameraX menulis ke OutputStream sehingga pfd dipakai langsung.
        val out = ImageCapture.OutputFileOptions.Builder(java.io.FileOutputStream(entry.pfd.fileDescriptor)).build()
        ic.takePicture(out, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) { store.commit(entry); onDone(entry.uri) }
            override fun onError(e: ImageCaptureException) { logE(Tag.CAMERA, "takePicture gagal", e); store.discard(entry); onDone(null) }
        })
    }

    /** Lepas kamera (CameraOwner.switchTo): tunggu unbind selesai di main sebelum Camera2 membuka. */
    fun unbind() { provider?.unbindAll(); capture = null; camera = null }
}
