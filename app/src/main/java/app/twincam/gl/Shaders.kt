package app.twincam.gl

import android.opengl.GLES30
import app.twincam.core.Tag
import app.twincam.core.logE

object Shaders {
    /** Kurva LOG: out = LO + (HI-LO) * log2(1+K*lin)/log2(1+K). Hitam terangkat, putih tidak clip → tampak flat. */
    const val LOG_K = 16f
    const val LOG_LO = 0.09f
    const val LOG_HI = 0.82f

    const val VERTEX = """#version 300 es
in vec4 aPos;
in vec2 aUv;
uniform mat4 uTexMatrix;   // dari SurfaceTexture
uniform mat4 uUserMatrix;  // crop ∘ rotate ∘ mirror
out vec2 vUv;
void main() {
    gl_Position = aPos;
    vUv = (uTexMatrix * uUserMatrix * vec4(aUv, 0.0, 1.0)).xy;
}"""

    /** Sumber OES. uLogOn=1 hanya untuk encoder Video tunggal (Architecture §9). */
    const val FRAG_OES = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
uniform samplerExternalOES uTex;
uniform float uK;
uniform int uLogOn;
uniform int uZebra;
uniform int uPeaking;
uniform vec2 uTexel;
in vec2 vUv;
out vec4 oColor;

vec3 srgbToLinear(vec3 c) {
    return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(vec3(0.04045), c));
}
float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

void main() {
    vec3 c = texture(uTex, vUv).rgb;
    if (uLogOn == 1) {
        vec3 lin = srgbToLinear(c);
        c = vec3(${LOG_LO}) + (${LOG_HI} - ${LOG_LO}) * log2(1.0 + uK * lin) / log2(1.0 + uK);
    }
    if (uZebra == 1 && luma(c) >= 0.95) {
        float stripe = step(0.5, fract((gl_FragCoord.x + gl_FragCoord.y) / 16.0));
        c = mix(c, vec3(0.0), stripe * 0.6);
    }
    if (uPeaking == 1) {
        float l  = luma(c);
        float lx = luma(texture(uTex, vUv + vec2(uTexel.x, 0.0)).rgb) - luma(texture(uTex, vUv - vec2(uTexel.x, 0.0)).rgb);
        float ly = luma(texture(uTex, vUv + vec2(0.0, uTexel.y)).rgb) - luma(texture(uTex, vUv - vec2(0.0, uTexel.y)).rgb);
        if (length(vec2(lx, ly)) > 0.18) c = vec3(1.0, 0.702, 0.0);   // #FFB300
    }
    oColor = vec4(c, 1.0);
}"""

    /** Sumber 2D (FreezeBuffer) — tanpa LOG; encoder LOG saat HOLD memakai uLogOn juga. */
    const val FRAG_2D = """#version 300 es
precision highp float;
uniform sampler2D uTex;
uniform float uK;
uniform int uLogOn;
in vec2 vUv;
out vec4 oColor;
vec3 srgbToLinear(vec3 c) {
    return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(vec3(0.04045), c));
}
void main() {
    vec3 c = texture(uTex, vUv).rgb;
    if (uLogOn == 1) {
        vec3 lin = srgbToLinear(c);
        c = vec3(${LOG_LO}) + (${LOG_HI} - ${LOG_LO}) * log2(1.0 + uK * lin) / log2(1.0 + uK);
    }
    oColor = vec4(c, 1.0);
}"""

    fun program(vs: String, fs: String): Int {
        val v = compile(GLES30.GL_VERTEX_SHADER, vs)
        val f = compile(GLES30.GL_FRAGMENT_SHADER, fs)
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, v); GLES30.glAttachShader(p, f)
        GLES30.glLinkProgram(p)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            logE(Tag.GL, "link gagal: ${GLES30.glGetProgramInfoLog(p)}")
            GLES30.glDeleteProgram(p)
            error("Program GL gagal di-link")
        }
        GLES30.glDeleteShader(v); GLES30.glDeleteShader(f)
        return p
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            logE(Tag.GL, "compile gagal: ${GLES30.glGetShaderInfoLog(s)}")
            GLES30.glDeleteShader(s)
            error("Shader gagal dikompilasi")
        }
        return s
    }
}
