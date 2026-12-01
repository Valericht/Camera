package app.twincam.codec

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import app.twincam.core.Clock
import app.twincam.core.Tag
import app.twincam.core.logE
import app.twincam.core.logW
import java.nio.ByteBuffer

/** AudioRecord → AAC-LC 48 kHz stereo 192 kbps. Satu thread "audio"; tidak pernah berhenti saat swap. */
class AudioCapture(
    private val useCamcorder: Boolean,
    private val onFormat: (MediaFormat) -> Unit,
    private val onSample: (ByteBuffer, MediaCodec.BufferInfo) -> Unit,
) {
    companion object { const val RATE = 48_000; const val CH = 2; const val BITRATE = 192_000 }

    private val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
    private var rec: AudioRecord? = null
    private var enc: MediaCodec? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile var startNs: Long = 0L
    @Volatile var failed = false; private set

    @SuppressLint("MissingPermission") // izin dicek pemanggil (F-14)
    fun start() {
        val src = if (useCamcorder) MediaRecorder.AudioSource.CAMCORDER else MediaRecorder.AudioSource.MIC
        // Buffer ring kecil ≤ 200 ms (Architecture §8.2)
        val bytes200ms = RATE * CH * 2 / 5
        val r = AudioRecord(src, RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, bytes200ms))
        check(r.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord gagal diinisialisasi" }
        val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, CH).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val e = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        e.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        e.start(); r.startRecording()
        rec = r; enc = e; running = true
        thread = Thread({ loop(r, e) }, "audio").also { it.priority = Thread.MAX_PRIORITY; it.start() }
    }

    private fun loop(r: AudioRecord, e: MediaCodec) {
        val pcm = ByteArray(4096)
        val info = MediaCodec.BufferInfo()
        val ts = AudioTimestamp()
        var anchorFrame = -1L; var anchorNs = 0L
        var framesRead = 0L
        var eosSent = false
        try {
            while (true) {
                if (running) {
                    val n = r.read(pcm, 0, pcm.size)
                    if (n < 0) { logE(Tag.AUDIO, "AudioRecord.read error $n"); failed = true; running = false; continue }
                    if (n > 0) {
                        if (r.getTimestamp(ts, AudioTimestamp.TIMEBASE_BOOTTIME) == AudioRecord.SUCCESS) {
                            anchorFrame = ts.framePosition; anchorNs = ts.nanoTime
                        } else if (anchorFrame < 0) {
                            anchorFrame = framesRead; anchorNs = Clock.nowNs() - n / (CH * 2) * 1_000_000_000L / RATE
                        }
                        val ptsNs = anchorNs + (framesRead - anchorFrame) * 1_000_000_000L / RATE
                        val ptsUs = ((ptsNs - startNs) / 1000).coerceAtLeast(0)
                        val idx = e.dequeueInputBuffer(10_000)
                        if (idx >= 0) {
                            val ib = e.getInputBuffer(idx)!!
                            ib.clear(); ib.put(pcm, 0, n)
                            e.queueInputBuffer(idx, 0, n, ptsUs, 0)
                        } else logW(Tag.AUDIO, "input AAC penuh, sampel dibuang")
                        framesRead += n / (CH * 2)
                    }
                } else if (!eosSent) {
                    val idx = e.dequeueInputBuffer(50_000)
                    if (idx >= 0) { e.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eosSent = true }
                }
                // drain non-blocking
                while (true) {
                    val o = e.dequeueOutputBuffer(info, 0)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) onFormat(e.outputFormat)
                    else if (o >= 0) {
                        val buf = e.getOutputBuffer(o)
                        if (buf != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) onSample(buf, info)
                        e.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    } else break
                }
            }
        } catch (ex: MediaCodec.CodecException) {
            logE(Tag.AUDIO, "CodecException audio", ex); failed = true
        } catch (ex: IllegalStateException) {
            logE(Tag.AUDIO, "Audio state error", ex); failed = true
        }
    }

    /** Hentikan capture; encoder di-drain sampai EOS lalu dirilis. */
    fun stop() {
        running = false
        thread?.join(3000)
        try { rec?.stop() } catch (e: IllegalStateException) { logW(Tag.AUDIO, "rec.stop", e) }
        rec?.release(); rec = null
        try { enc?.stop() } catch (e: IllegalStateException) { logW(Tag.AUDIO, "enc.stop", e) }
        enc?.release(); enc = null
    }
}
