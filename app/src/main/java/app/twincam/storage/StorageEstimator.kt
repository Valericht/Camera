package app.twincam.storage

/** Estimasi sisa waktu rekam (PRD §7.3 / Architecture §12). Murni, mudah diuji. */
object StorageEstimator {
    const val AUDIO_KBPS = 192
    const val STOP_BYTES = 300L * 1024 * 1024
    const val WARN_SEC = 5 * 60L

    fun bytesPerSec(videoBitratesBps: List<Long>, fileCount: Int, withAudio: Boolean = true): Double {
        val audio = if (withAudio) fileCount * AUDIO_KBPS * 1000L else 0L
        return (videoBitratesBps.sum() + audio) / 8.0
    }

    fun remainingSec(availableBytes: Long, bytesPerSec: Double): Long =
        if (bytesPerSec <= 0.0) Long.MAX_VALUE else (availableBytes / bytesPerSec).toLong()

    fun shouldWarn(remainingSec: Long) = remainingSec < WARN_SEC
    fun shouldStop(availableBytes: Long) = availableBytes < STOP_BYTES

    /** Bitrate default PRD §7.2. */
    fun defaultBitrateBps(width: Int, height: Int, fps: Int, high: Boolean, h264: Boolean): Long {
        val is4k = maxOf(width, height) >= 3000
        val mbps = when {
            is4k && fps >= 60 -> if (high) 90 else 60
            is4k -> if (high) 60 else 40
            fps >= 60 -> if (high) 32 else 20
            else -> if (high) 24 else 14
        }
        val factor = if (h264) 1.5 else 1.0
        return (mbps * factor * 1_000_000).toLong()
    }
}
