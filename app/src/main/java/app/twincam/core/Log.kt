package app.twincam.core

import android.util.Log

/** Tag modul sesuai Agent.md §3. */
object Tag {
    const val CAMERA = "TWC/Camera"
    const val GL = "TWC/Gl"
    const val CODEC = "TWC/Codec"
    const val MUX = "TWC/Mux"
    const val AUDIO = "TWC/Audio"
}

fun logW(tag: String, msg: String, t: Throwable? = null) { Log.w(tag, msg, t) }
fun logE(tag: String, msg: String, t: Throwable? = null) { Log.e(tag, msg, t) }
fun logI(tag: String, msg: String) { Log.i(tag, msg) }
