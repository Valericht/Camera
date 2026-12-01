package app.twincam.gl

import android.opengl.GLES30

/**
 * FBO + tekstur 2D seukuran sumber efektif. Mode HOLD menggambar dari sini, bukan dari OES,
 * sehingga tidak bergantung pada SurfaceTexture saat kamera ditutup (ADR A-3).
 */
class FreezeBuffer {
    var width = 0; private set
    var height = 0; private set
    var texId = 0; private set
    var fbo = 0; private set
    var hasFrame = false; private set

    /** Alokasi hanya bila ukuran berubah (tidak ada alokasi per frame). */
    fun ensure(w: Int, h: Int) {
        if (w == width && h == height && texId != 0) return
        release()
        val t = IntArray(1); GLES30.glGenTextures(1, t, 0); texId = t[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        val f = IntArray(1); GLES30.glGenFramebuffers(1, f, 0); fbo = f[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texId, 0)
        check(GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) { "FBO tidak lengkap" }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        width = w; height = h; hasFrame = false
    }

    fun begin() { GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo); GLES30.glViewport(0, 0, width, height) }
    fun end() { GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0); hasFrame = true }

    fun release() {
        if (texId != 0) GLES30.glDeleteTextures(1, intArrayOf(texId), 0)
        if (fbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        texId = 0; fbo = 0; width = 0; height = 0; hasFrame = false
    }
}
