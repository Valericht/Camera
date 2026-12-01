package app.twincam.codec

import android.media.MediaCodec
import android.media.MediaFormat
import android.net.Uri
import app.twincam.core.Clock
import app.twincam.core.Tag
import app.twincam.core.logE
import app.twincam.core.logI
import app.twincam.domain.model.Codec
import app.twincam.gl.GlPipeline
import app.twincam.gl.RenderTarget
import app.twincam.storage.MediaStoreWriter
import java.nio.ByteBuffer

/** Satu output file (video tunggal = 1, Dual = 2). */
data class OutputSpec(val spec: VideoSpec, val suffix: String, val logOn: Boolean = false, val mirror: Boolean = false)

data class SessionConfig(
    val outputs: List<OutputSpec>,
    val withAudio: Boolean,
    val audioCamcorder: Boolean,
)

class SessionStartException(msg: String, cause: Throwable? = null) : Exception(msg, cause)

/**
 * Memiliki encoder, sink, audio untuk satu rekaman. Satu-satunya jalur berhenti: [finalize] (Architecture §8.4).
 * Encoder/muxer/audio hidup lintas swap; kamera boleh mati.
 */
class RecordingSession(
    private val gl: GlPipeline,
    private val store: MediaStoreWriter,
    private val cfg: SessionConfig,
) {
    private class OutUnit(val entry: MediaStoreWriter.Entry, val sink: MuxerSink, val enc: VideoEncoder, val target: RenderTarget)
    private val units = ArrayList<OutUnit>()
    private var audio: AudioCapture? = null
    private val audioTracks = HashMap<MuxerSink, Int>()
    @Volatile var startNs = 0L; private set
    @Volatile private var finalized = false
    /** Codec yang akhirnya dipakai; bisa berbeda dari permintaan (fallback H.264). */
    var codecUsed: Codec = cfg.outputs.first().spec.codec; private set
    var fellBackToH264 = false; private set
    val hasAudio get() = audio != null

    /** Buat semua encoder; HEVC gagal → ulang semuanya dengan H.264; tetap gagal → tolak (tidak diam-diam satu file). */
    fun start() {
        val ts = store.timestamp()
        var outputs = cfg.outputs
        try { build(ts, outputs) }
        catch (e: Exception) {
            logE(Tag.CODEC, "Build encoder gagal (${codecUsed}), coba H.264", e)
            teardownUnits()
            if (outputs.first().spec.codec == Codec.H264) throw SessionStartException("Encoder tidak dapat dibuat", e)
            outputs = outputs.map { it.copy(spec = it.spec.copy(codec = Codec.H264, tenBit = false,
                bitrate = (it.spec.bitrate * 1.5).toLong())) }
            fellBackToH264 = true; codecUsed = Codec.H264
            try { build(ts, outputs) } catch (e2: Exception) { teardownUnits(); throw SessionStartException("Encoder tidak dapat dibuat", e2) }
        }
        startNs = Clock.nowNs()
        gl.startNs = startNs
        for (u in units) gl.addTarget(u.target)
        startAudio()
        logI(Tag.CODEC, "Sesi rekam mulai: ${units.size} file, audio=$hasAudio, codec=$codecUsed")
    }

    private fun build(ts: String, outputs: List<OutputSpec>) {
        val tracks = if (cfg.withAudio) 2 else 1
        for (o in outputs) {
            val name = store.videoName(ts, o.suffix, o.logOn)
            val entry = store.openVideo(name)
            try {
                val sink = MuxerSink(entry.pfd.fileDescriptor, tracks, name)
                val enc = VideoEncoder(o.spec, sink, name)
                enc.configureAndStart()
                val target = RenderTarget(enc.inputSurface, o.spec.width, o.spec.height, isEncoder = true,
                    logOn = o.logOn, mirror = o.mirror, tenBit = o.spec.tenBit)
                units.add(OutUnit(entry, sink, enc, target))
            } catch (e: Exception) { store.discard(entry); throw e }
        }
    }

    private fun startAudio() {
        if (!cfg.withAudio) return
        try {
            val a = AudioCapture(cfg.audioCamcorder, ::onAudioFormat, ::onAudioSample)
            a.startNs = startNs
            a.start(); audio = a
        } catch (e: Exception) {
            // Izin dicabut / mic dipakai app lain: video tetap jalan tanpa audio (AC-14.2).
            logE(Tag.AUDIO, "Audio gagal, lanjut tanpa audio", e)
            audio = null
            for (u in units) u.sink.addTrackSkipAudio()
        }
    }

    private fun onAudioFormat(f: MediaFormat) { for (u in units) synchronized(audioTracks) { audioTracks[u.sink] = u.sink.addTrack(f) } }
    private fun onAudioSample(buf: ByteBuffer, info: MediaCodec.BufferInfo) {
        // Audio identik di kedua file (AC-02.4): tulis ke semua sink.
        for (u in units) {
            val t = synchronized(audioTracks) { audioTracks[u.sink] } ?: continue
            buf.position(info.offset); buf.limit(info.offset + info.size)
            u.sink.write(t, buf, info)
        }
    }

    val framesDropped get() = gl.framesDropped
    val encoderError get() = units.firstNotNullOfOrNull { it.enc.error } ?: audio?.takeIf { it.failed }?.let { IllegalStateException("audio") }

    /** Hasil: URI yang berhasil disimpan. */
    fun finalize(): List<Uri> {
        if (finalized) return emptyList()
        finalized = true
        // 1. hentikan gambar GL + EOS encoder
        for (u in units) gl.removeTarget(u.target)
        for (u in units) u.enc.signalEnd()
        // 2-3. audio stop + drain semua encoder
        audio?.stop()
        for (u in units) u.enc.join()
        // 4. stop muxer per sink (terisolasi)
        val saved = ArrayList<Uri>()
        for (u in units) {
            val ok = try { u.sink.finish() } catch (e: Exception) { logE(Tag.MUX, "finish sink ${u.sink.name}", e); false }
            try { u.enc.release() } catch (e: Exception) { logE(Tag.CODEC, "release enc", e) }
            // 5. IS_PENDING=0
            if (ok) { store.commit(u.entry); saved.add(u.entry.uri) } else store.discard(u.entry)
        }
        units.clear()
        return saved
    }

    private fun teardownUnits() {
        for (u in units) {
            try { u.enc.release() } catch (e: Exception) { logE(Tag.CODEC, "release enc", e) }
            try { u.sink.finish() } catch (e: Exception) { logE(Tag.MUX, "finish sink", e) }
            store.discard(u.entry)
        }
        units.clear()
    }
}
