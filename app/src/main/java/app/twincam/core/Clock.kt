package app.twincam.core

import android.os.SystemClock

/** Satu timebase BOOTTIME untuk video & audio (Architecture §8.1). */
object Clock {
    fun nowNs(): Long = SystemClock.elapsedRealtimeNanos()
}
