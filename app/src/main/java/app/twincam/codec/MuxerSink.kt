package app.twincam.codec

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import app.twincam.core.Tag
import app.twincam.core.logE
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue

/**
 * Satu file MP4. Satu thread penulis (Agent §5.4). muxer.start() setelah semua track terdaftar.
 * Sampel disalin ke array kecil (data terenkode, bukan frame mentah).
 */
class MuxerSink(fd: FileDescriptor, expectedTracksInit: Int, val name: String) {
    @Volatile private var expectedTracks = expectedTracksInit
    private class Sample(val track: Int, val data: ByteArray, val info: MediaCodec.BufferInfo)
    private val muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply { setOrientationHint(0) }
    private val queue = LinkedBlockingQueue<Sample>()
    private val started = CountDownLatch(1)
    private var trackCount = 0
    private val POISON = Sample(-1, ByteArray(0), MediaCodec.BufferInfo())
    @Volatile private var failed = false
    @Volatile var wroteSamples = 0L; private set
    private val writer = Thread({ writeLoop() }, "mux-$name").also { it.start() }

    @Synchronized fun addTrack(format: MediaFormat): Int {
        val idx = muxer.addTrack(format)
        trackCount++
        if (trackCount == expectedTracks) { muxer.start(); started.countDown() }
        return idx
    }

    /** Audio tidak jadi ada: turunkan jumlah track yang ditunggu; start bila video sudah siap. */
    @Synchronized fun addTrackSkipAudio() {
        expectedTracks -= 1
        if (trackCount == expectedTracks && expectedTracks > 0) { muxer.start(); started.countDown() }
    }

    fun write(track: Int, buf: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (failed) return
        val bytes = ByteArray(info.size)
        buf.position(info.offset); buf.limit(info.offset + info.size); buf.get(bytes)
        val i = MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }
        queue.put(Sample(track, bytes, i))
    }

    private fun writeLoop() {
        started.await()
        while (true) {
            val s = queue.take()
            if (s === POISON) break
            try {
                muxer.writeSampleData(s.track, ByteBuffer.wrap(s.data), s.info)
                wroteSamples++
            } catch (e: IllegalStateException) {
                logE(Tag.MUX, "writeSampleData gagal ($name)", e); failed = true
            }
        }
    }

    /** Akhiri file. try/catch per sink agar kegagalan satu tidak membatalkan yang lain (§8.4). */
    fun finish(): Boolean {
        if (trackCount < expectedTracks) started.countDown()   // lepaskan writer bila tidak pernah start
        queue.put(POISON)
        writer.join(5000)
        var ok = trackCount == expectedTracks && !failed && wroteSamples > 0
        try { if (trackCount == expectedTracks) muxer.stop() } catch (e: IllegalStateException) { logE(Tag.MUX, "muxer.stop gagal ($name)", e); ok = false }
        try { muxer.release() } catch (e: Exception) { logE(Tag.MUX, "muxer.release gagal ($name)", e) }
        return ok
    }
}
