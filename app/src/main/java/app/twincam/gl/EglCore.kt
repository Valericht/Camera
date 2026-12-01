package app.twincam.gl

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.view.Surface
import app.twincam.core.Tag
import app.twincam.core.logE

/** Satu konteks EGL ES 3.0, banyak EGLSurface (Architecture §5.3). Dipakai hanya dari thread GL. */
class EglCore(tenBit: Boolean = false) {
    private var display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config8: EGLConfig? = null
    private var config10: EGLConfig? = null
    val hasTenBit get() = config10 != null

    init {
        check(display != EGL14.EGL_NO_DISPLAY) { "EGL display tidak ada" }
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "eglInitialize gagal" }
        config8 = chooseConfig(8, 8, 8, 8)
        if (tenBit) config10 = chooseConfig(10, 10, 10, 2)   // S-02: bisa null → fallback 8-bit
        val attrs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        context = EGL14.eglCreateContext(display, config8, EGL14.EGL_NO_CONTEXT, attrs, 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext gagal" }
    }

    private fun chooseConfig(r: Int, g: Int, b: Int, a: Int): EGLConfig? {
        val attrs = intArrayOf(
            EGL14.EGL_RED_SIZE, r, EGL14.EGL_GREEN_SIZE, g, EGL14.EGL_BLUE_SIZE, b, EGL14.EGL_ALPHA_SIZE, a,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGLExt.EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE,
        )
        val out = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        return if (EGL14.eglChooseConfig(display, attrs, 0, out, 0, 1, n, 0) && n[0] > 0) out[0] else null
    }

    fun createWindowSurface(surface: Surface, useTenBit: Boolean = false): EGLSurface {
        val cfg = if (useTenBit && config10 != null) config10 else config8
        val s = EGL14.eglCreateWindowSurface(display, cfg, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(s != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface gagal" }
        return s
    }

    fun createPbuffer(): EGLSurface {
        val s = EGL14.eglCreatePbufferSurface(display, config8,
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(s != EGL14.EGL_NO_SURFACE) { "eglCreatePbufferSurface gagal" }
        return s
    }

    fun makeCurrent(s: EGLSurface) {
        if (!EGL14.eglMakeCurrent(display, s, s, context)) logE(Tag.GL, "eglMakeCurrent gagal: ${EGL14.eglGetError()}")
    }

    /** Wajib dipanggil sebelum swap pada surface encoder. */
    fun setPresentationTime(s: EGLSurface, ns: Long) { EGLExt.eglPresentationTimeANDROID(display, s, ns) }

    fun swap(s: EGLSurface): Boolean = EGL14.eglSwapBuffers(display, s)

    fun destroySurface(s: EGLSurface) { EGL14.eglDestroySurface(display, s) }

    fun release() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
            EGL14.eglTerminate(display)
        }
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
    }
}
