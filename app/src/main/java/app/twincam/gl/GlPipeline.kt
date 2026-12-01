package app.twincam.gl

import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import app.twincam.core.Clock
import app.twincam.core.Tag
import app.twincam.core.logE
import app.twincam.core.logI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch

/** Konfigurasi sumber kamera aktif. Berubah saat swap (ukuran depan ≠ belakang). */
data class SourceConfig(val width: Int, val height: Int, val sensorOrientation: Int, val front: Boolean) {
    /** Ukuran "upright" (portrait efektif) setelah rotasi sensor. */
    val uprightW get() = if (sensorOrientation % 180 == 90) height else width
    val uprightH get() = if (sensorOrientation % 180 == 90) width else height
}

/** Satu target gambar: encoder atau preview. */
class RenderTarget(
    val surface: Surface,
    val outW: Int,
    val outH: Int,
    val isEncoder: Boolean,
    @Volatile var logOn: Boolean = false,
    val mirror: Boolean = false,
    val tenBit: Boolean = false,
) {
    internal var egl: EGLSurface? = null
    internal var lastPtsNs = Long.MIN_VALUE
}

enum class RenderMode { LIVE, HOLD }

/**
 * Satu thread "gl", satu EGLContext, banyak EGLSurface (ADR A-2).
 * Semua panggilan publik aman dari thread lain: dipost ke thread gl.
 */
class GlPipeline(private val fps: Int, private val tenBit: Boolean = false) {
    private val thread = HandlerThread("gl").also { it.start() }
    private val handler = Handler(thread.looper)

    private var egl: EglCore? = null
    private var pbuffer: EGLSurface? = null
    private var progOes = 0
    private var prog2d = 0
    private var oesTex = 0
    private var surfaceTexture: SurfaceTexture? = null
    /** Surface untuk Camera2. TIDAK PERNAH di-release selama swap (Agent §5.2). */
    var cameraSurface: Surface? = null; private set

    private val freeze = FreezeBuffer()
    private val targets = ArrayList<RenderTarget>(3)

    private val stMatrix = FloatArray(16)
    private val userMatrix = FloatArray(16)
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        // x, y, u, v
        put(floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f, -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f)); position(0)
    }

    @Volatile var mode = RenderMode.LIVE; private set
    @Volatile private var source: SourceConfig? = null
    @Volatile var startNs: Long = 0L          // basis PTS; diset RecordingSession
    @Volatile var timestampIsBoottime = true   // dari SENSOR_INFO_TIMESTAMP_SOURCE == REALTIME
    @Volatile var zebra = false
    @Volatile var peaking = false
    @Volatile var previewAspect = 3f / 4f
    @Volatile var logK = Shaders.LOG_K
    /** Preview ikut menampilkan kurva LOG (seperti kamera bawaan). */
    @Volatile var previewLog = false
    /** Rotasi konten yang sudah ada di matriks SurfaceTexture (0/90/180/270), dibaca tiap frame. */
    private var stRotation = 0

    // Counter metrik (Architecture §18)
    @Volatile var framesRendered = 0L; private set
    @Volatile var framesDropped = 0L; private set
    @Volatile var holdFrames = 0L; private set
    @Volatile var onFirstLiveFrame: (() -> Unit)? = null
    private var awaitingFirstLive = false

    private val holdTick = object : Runnable {
        override fun run() {
            if (mode != RenderMode.HOLD) return
            drawAll(fromFreeze = true, ptsNs = Clock.nowNs())
            holdFrames++
            handler.postDelayed(this, 1000L / fps)
        }
    }

    fun start() = runBlocking {
        egl = EglCore(tenBit)
        pbuffer = egl!!.createPbuffer().also { egl!!.makeCurrent(it) }
        progOes = Shaders.program(Shaders.VERTEX, Shaders.FRAG_OES)
        prog2d = Shaders.program(Shaders.VERTEX, Shaders.FRAG_2D)
        val t = IntArray(1); GLES30.glGenTextures(1, t, 0); oesTex = t[0]
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        surfaceTexture = SurfaceTexture(oesTex).also {
            it.setOnFrameAvailableListener({ onFrame() }, handler)
        }
        cameraSurface = Surface(surfaceTexture)
        logI(Tag.GL, "GlPipeline siap, 10-bit=${egl!!.hasTenBit}")
    }

    val supportsTenBit get() = egl?.hasTenBit == true

    /** Ukuran buffer kamera; dipanggil sebelum createCaptureSession. */
    fun setSourceSize(cfg: SourceConfig) = post {
        surfaceTexture?.setDefaultBufferSize(cfg.width, cfg.height)
        source = cfg
        freeze.ensure(cfg.uprightW, cfg.uprightH)
    }

    fun addTarget(t: RenderTarget) = runBlocking {
        t.egl = egl!!.createWindowSurface(t.surface, t.tenBit)
        t.lastPtsNs = Long.MIN_VALUE
        targets.add(t)
    }

    fun removeTarget(t: RenderTarget) = runBlocking {
        targets.remove(t)
        t.egl?.let { egl?.makeCurrent(pbuffer!!); egl?.destroySurface(it) }
        t.egl = null
    }

    /** Dipanggil saat swap dimulai: blit frame terakhir ke FreezeBuffer lalu HOLD (D-02). */
    fun beginHold() = post {
        if (mode == RenderMode.HOLD) return@post
        blitToFreeze()
        mode = RenderMode.HOLD
        holdFrames = 0
        handler.post(holdTick)
    }

    /** Kembali LIVE setelah frame pertama kamera baru; hard cut tanpa crossfade. */
    fun endHold(onFirstLive: () -> Unit) = post {
        onFirstLiveFrame = onFirstLive
        awaitingFirstLive = true
    }

    /** Batalkan swap (timeout): kembali LIVE ketika kamera sebelumnya mengirim frame. */
    private fun goLive() {
        mode = RenderMode.LIVE
        handler.removeCallbacks(holdTick)
    }

    private fun onFrame() {
        val st = surfaceTexture ?: return
        try {
            st.updateTexImage()
        } catch (e: RuntimeException) {
            logE(Tag.GL, "updateTexImage gagal", e); return
        }
        st.getTransformMatrix(stMatrix)
        val rot = CropMath.stRotationDeg(stMatrix[0], stMatrix[1])
        if (rot != stRotation) { stRotation = rot; logI(Tag.GL, "stMatrix rotasi=$rot sensor=${source?.sensorOrientation}") }
        if (awaitingFirstLive) {
            awaitingFirstLive = false
            goLive()
            onFirstLiveFrame?.invoke(); onFirstLiveFrame = null
        }
        if (mode == RenderMode.HOLD) return   // frame datang saat HOLD diabaikan sampai endHold
        val ts = if (timestampIsBoottime) st.timestamp else Clock.nowNs()
        drawAll(fromFreeze = false, ptsNs = ts)
    }

    private fun blitToFreeze() {
        val src = source ?: return
        val e = egl ?: return
        e.makeCurrent(pbuffer!!)
        freeze.ensure(src.uprightW, src.uprightH)
        freeze.begin()
        // Seluruh frame upright, tanpa crop/mirror (dilakukan per target saat gambar HOLD).
        setUserMatrix(src, NormRect(0f, 0f, 1f, 1f), mirror = false)
        drawQuad(progOes, oes = true, log = false, zebra = false, peaking = false, stM = stMatrix)
        freeze.end()
    }

    private fun drawAll(fromFreeze: Boolean, ptsNs: Long) {
        val src = source ?: return
        val e = egl ?: return
        for (i in targets.indices) {
            val t = targets[i]
            val s = t.egl ?: continue
            e.makeCurrent(s)
            val aspect = if (t.isEncoder) t.outW.toFloat() / t.outH else previewAspect
            val crop = CropMath.centerCrop(src.uprightW, src.uprightH, aspect)
            // Frame FreezeBuffer sudah upright & tak butuh stMatrix; mirror depan hanya untuk preview/opsi encoder.
            val mirror = if (t.isEncoder) t.mirror && src.front else src.front
            setUserMatrix(src, crop, mirror, upright = fromFreeze)
            GLES30.glViewport(0, 0, t.outW, t.outH)
            drawQuad(
                if (fromFreeze) prog2d else progOes, oes = !fromFreeze,
                log = if (t.isEncoder) t.logOn else previewLog, zebra = !t.isEncoder && zebra, peaking = !t.isEncoder && peaking,
                stM = if (fromFreeze) identity else stMatrix,
            )
            if (t.isEncoder) {
                val pts = ptsNs - startNs
                if (pts <= t.lastPtsNs || pts < 0) { framesDropped++; continue }   // PTS wajib monoton
                t.lastPtsNs = pts
                e.setPresentationTime(s, pts)
            }
            if (!e.swap(s)) logE(Tag.GL, "eglSwapBuffers gagal")
        }
        framesRendered++
    }

    /**
     * userMatrix = Crop ∘ Mirror ∘ Rotate (dalam ruang tekstur).
     * Rotasi = sensorOrientation dikurangi rotasi yang sudah dikandung stMatrix (positif = konten searah jarum jam).
     */
    private fun setUserMatrix(src: SourceConfig, crop: NormRect, mirror: Boolean, upright: Boolean = false) {
        Matrix.setIdentityM(userMatrix, 0)
        if (!upright) {
            Matrix.translateM(userMatrix, 0, 0.5f, 0.5f, 0f)
            Matrix.rotateM(userMatrix, 0, CropMath.extraRotationDeg(src.sensorOrientation, stRotation).toFloat(), 0f, 0f, 1f)
            Matrix.translateM(userMatrix, 0, -0.5f, -0.5f, 0f)
        }
        if (mirror) {
            Matrix.translateM(userMatrix, 0, 0.5f, 0f, 0f)
            Matrix.scaleM(userMatrix, 0, -1f, 1f, 1f)
            Matrix.translateM(userMatrix, 0, -0.5f, 0f, 0f)
        }
        // crop (rect berorigin atas) → koordinat tekstur berorigin bawah
        Matrix.translateM(userMatrix, 0, crop.l, 1f - crop.b, 0f)
        Matrix.scaleM(userMatrix, 0, crop.w, crop.h, 1f)
    }

    private fun drawQuad(prog: Int, oes: Boolean, log: Boolean, zebra: Boolean, peaking: Boolean, stM: FloatArray) {
        GLES30.glUseProgram(prog)
        val aPos = GLES30.glGetAttribLocation(prog, "aPos")
        val aUv = GLES30.glGetAttribLocation(prog, "aUv")
        quad.position(0); GLES30.glVertexAttribPointer(aPos, 2, GLES30.GL_FLOAT, false, 16, quad); GLES30.glEnableVertexAttribArray(aPos)
        quad.position(2); GLES30.glVertexAttribPointer(aUv, 2, GLES30.GL_FLOAT, false, 16, quad); GLES30.glEnableVertexAttribArray(aUv)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(prog, "uTexMatrix"), 1, false, stM, 0)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(prog, "uUserMatrix"), 1, false, userMatrix, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(prog, "uK"), logK)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uLogOn"), if (log) 1 else 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        if (oes) {
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uZebra"), if (zebra) 1 else 0)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uPeaking"), if (peaking) 1 else 0)
            val s = source
            if (s != null) GLES30.glUniform2f(GLES30.glGetUniformLocation(prog, "uTexel"), 1f / s.width, 1f / s.height)
        } else {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, freeze.texId)
        }
        GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uTex"), 0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    fun release() {
        runBlocking {
            handler.removeCallbacksAndMessages(null)
            for (t in targets) t.egl?.let { egl?.destroySurface(it) }
            targets.clear()
            freeze.release()
            surfaceTexture?.setOnFrameAvailableListener(null)
            cameraSurface?.release(); cameraSurface = null
            surfaceTexture?.release(); surfaceTexture = null
            if (progOes != 0) GLES30.glDeleteProgram(progOes)
            if (prog2d != 0) GLES30.glDeleteProgram(prog2d)
            pbuffer?.let { egl?.destroySurface(it) }
            egl?.release(); egl = null
        }
        thread.quitSafely()
    }

    private fun post(block: () -> Unit) { handler.post(block) }

    /** Jalankan di thread gl dan tunggu selesai. */
    private fun <T> runBlocking(block: () -> T): T {
        if (Thread.currentThread() === thread) return block()
        var result: Result<T>? = null
        val latch = CountDownLatch(1)
        handler.post { result = runCatching(block); latch.countDown() }
        latch.await()
        return result!!.getOrThrow()
    }
}
