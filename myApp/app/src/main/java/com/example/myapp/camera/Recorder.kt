package com.example.myapp.camera

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.ParcelFileDescriptor
import android.view.Surface
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

// Owns the HEVC encoder and the MP4 file. The camera writes into inputSurface.
class Recorder(
    private val pfd: ParcelFileDescriptor,
    private val orientationHint: Int,
    private val frameRate: Int
) {

    companion object {
        const val WIDTH = 3840
        const val HEIGHT = 2160
        const val BITRATE = 50_000_000
        const val ENCODER = "c2.mtk.hevc.encoder"
    }

    private lateinit var codec: MediaCodec
    private lateinit var muxer: MediaMuxer
    private lateinit var inputSurface: Surface
    private var drain: Thread? = null

    @Volatile private var muxerStarted = false
    val framesWritten = AtomicInteger(0)
    val error = AtomicReference<String?>(null)

    // Sets up the encoder and returns the surface the camera should write into.
    fun prepare(): Surface {
        val format = MediaFormat.createVideoFormat("video/hevc", WIDTH, HEIGHT).apply {
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10)
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        codec = MediaCodec.createByCodecName(ENCODER)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = codec.createInputSurface()

        muxer = MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer.setOrientationHint(orientationHint) // must be set before the muxer starts

        codec.start()
        drain = Thread { drainLoop() }.apply { start() }
        return inputSurface
    }

    // Pulls encoded frames out of the encoder and writes them into the file.
    private fun drainLoop() {
        try {
            val info = MediaCodec.BufferInfo()
            var track = -1
            var done = false
            while (!done) {
                val idx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    idx >= 0 -> {
                        val buf = codec.getOutputBuffer(idx)
                        val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (buf != null && info.size > 0 && !isConfig && muxerStarted) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            muxer.writeSampleData(track, buf, info)
                            framesWritten.incrementAndGet()
                        }
                        codec.releaseOutputBuffer(idx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) done = true
                    }
                }
            }
        } catch (e: Throwable) {
            error.compareAndSet(null, "drain: $e")
        }
    }

    // Call from a background thread. Waits for the encoder to finish, then closes the file.
    fun stop(): String {
        try {
            codec.signalEndOfInputStream()
            drain?.join(60_000)
        } catch (e: Throwable) {
            error.compareAndSet(null, "stop: $e")
        }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { inputSurface.release() }
        if (muxerStarted) runCatching { muxer.stop() }
        runCatching { muxer.release() }
        runCatching { pfd.close() }

        val summary = StringBuilder()
        summary.appendLine("Saved to Movies/camprobe")
        summary.appendLine("Frames: ${framesWritten.get()}")
        error.get()?.let { summary.appendLine("Error: $it") }
        return summary.toString()
    }
}