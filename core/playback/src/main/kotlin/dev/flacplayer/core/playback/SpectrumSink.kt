package dev.flacplayer.core.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Listens to the PCM on its way to the output without changing a sample, so the signal path stays as
 * it was. Works at every bit depth, unlike an audio processor, which float output would skip.
 */
@OptIn(UnstableApi::class)
internal class SpectrumSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    private var encoding = C.ENCODING_INVALID
    private var channels = 0
    private var rate = 0
    private var detector: BeatDetector? = null
    private var lastTime = Long.MIN_VALUE

    override fun configure(config: AudioSink.AudioSinkConfig) {
        encoding = config.format.pcmEncoding
        channels = config.format.channelCount
        rate = config.format.sampleRate
        detector = null
        super.configure(config)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        // The same buffer is offered again until the output has room for all of it.
        if (Spectrum.enabled && presentationTimeUs != lastTime) {
            lastTime = presentationTimeUs
            analyse(buffer.duplicate().order(ByteOrder.nativeOrder()), presentationTimeUs)
        }
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val position = super.getCurrentPositionUs(sourceEnded)
        if (position != AudioSink.CURRENT_POSITION_NOT_SET) Spectrum.played(position)
        return position
    }

    override fun flush() {
        Spectrum.clear()
        lastTime = Long.MIN_VALUE
        super.flush()
    }

    private fun analyse(data: ByteBuffer, timeUs: Long) {
        val width = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> return
        }
        if (channels <= 0 || rate <= 0) return
        val detector = detector ?: BeatDetector(rate).also { detector = it }
        var frame = 0
        var at = data.position()
        while (at + width * channels <= data.limit()) {
            // The first channel is enough to move shapes.
            val sample = when (encoding) {
                C.ENCODING_PCM_16BIT -> data.getShort(at) / 32768f
                C.ENCODING_PCM_24BIT ->
                    ((data.get(at + 2).toInt() shl 16) or ((data.get(at + 1).toInt() and 0xFF) shl 8) or
                        (data.get(at).toInt() and 0xFF)) / 8388608f
                C.ENCODING_PCM_32BIT -> data.getInt(at) / 2147483648f
                else -> data.getFloat(at)
            }
            detector.add(sample)?.let { Spectrum.add(timeUs + frame * 1_000_000L / rate, it) }
            at += width * channels
            frame++
        }
    }
}
