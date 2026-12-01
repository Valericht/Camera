package app.twincam.codec

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.view.Surface
import app.twincam.core.Tag
import app.twincam.core.logE
import app.twincam.core.logW
import app.twincam.domain.model.Codec

data class VideoSpec(
    val codec: Codec, val width: Int, val height: Int, val fps: Int, val bitrate: Long, val tenBit: Boolean = false,
)

/** Encoder video surface-input + thread drain sendiri (Architecture §14: enc-drain-*). */
class VideoEncoder(val spec: VideoSpec, private val sink: MuxerSink, private val tag: String) {
    private val mime = if (spec.codec == Codec.HEVC) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC
    private val codec: MediaCodec = MediaCodec.createEncoderByType(mime)
    lateinit var inputSurface: Surface; private set
    private var track = -1
    private var drain: Thread? = null
    @Volatile var framesOut = 0L; private set
    @Volatile var error: Throwable? = null; private set

    fun configureAndStart() {
        val f = MediaFormat.createVideoFormat(mime, spec.width, spec.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, spec.bitrate.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            setInteger(MediaFormat.KEY_FRAME_RATE, spec.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            if (spec.codec == Codec.HEVC) {
                setInteger(MediaFormat.KEY_PROFILE,
                    if (spec.tenBit) MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
                    else MediaCodecInfo.CodecProfileLevel.HEVCProfileMain)
            }
            // Metadata tidak mengklaim HDR/HLG (AC-04.6): transfer tidak diset.
        }
        codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = codec.createInputSurface()
        codec.start()
        drain = Thread({ drainLoop() }, "enc-drain-$tag").also { it.start() }
    }

    private fun drainLoop() {
        val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                val idx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    idx == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> track = sink.addTrack(codec.outputFormat)
                    idx >= 0 -> {
                        val buf = codec.getOutputBuffer(idx)
                        val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (buf != null && info.size > 0 && !isConfig && track >= 0) { sink.write(track, buf, info); framesOut++ }
                        codec.releaseOutputBuffer(idx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        } catch (e: MediaCodec.CodecException) {
            if (e.isTransient) logW(Tag.CODEC, "CodecException transient ($tag)", e)
            else { logE(Tag.CODEC, "CodecException ($tag) recoverable=${e.isRecoverable}", e); error = e }
        } catch (e: IllegalStateException) {
            logE(Tag.CODEC, "Encoder state error ($tag)", e); error = e
        }
    }

    fun signalEnd() { try { codec.signalEndOfInputStream() } catch (e: IllegalStateException) { logE(Tag.CODEC, "EOS gagal ($tag)", e) } }
    fun join() { drain?.join(5000) }
    fun release() {
        try { codec.stop() } catch (e: IllegalStateException) { logW(Tag.CODEC, "stop ($tag)", e) }
        codec.release()
    }
}
