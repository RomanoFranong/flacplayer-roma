package dev.flacplayer.core.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import dev.flacplayer.core.signalpath.Biquad
import dev.flacplayer.core.signalpath.EqPreset
import dev.flacplayer.core.signalpath.Equalizer
import dev.flacplayer.core.signalpath.parsePreset
import dev.flacplayer.core.signalpath.presetText
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The equalizer's settings and the user's presets, shared by the screen and the player, which live in
 * one process. Call [load] before anything else.
 */
object EqualizerStore {
    private val _current = MutableStateFlow(Equalizer())
    val current = _current.asStateFlow()
    private val _presets = MutableStateFlow(emptyList<EqPreset>())
    /** The ones the user saved, by name. */
    val presets = _presets.asStateFlow()

    private var loaded = false

    private fun prefs(context: Context) = context.getSharedPreferences("equalizer", Context.MODE_PRIVATE)

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = prefs(context)
        _presets.value = prefs.all.entries
            .filter { it.key.startsWith(PRESET) }
            .mapNotNull { (key, text) -> parsePreset(key.removePrefix(PRESET), text as? String ?: "") }
            .sortedBy { it.name.lowercase() }
        val saved = prefs.getString("current", null)?.let { parsePreset("", it) } ?: return
        _current.value = Equalizer(prefs.getBoolean("on", false), saved.preampDb, saved.bands, prefs.getString("preset", null))
    }

    fun set(context: Context, equalizer: Equalizer) {
        _current.value = equalizer
        prefs(context).edit()
            .putBoolean("on", equalizer.on)
            .putString("current", presetText(equalizer.preampDb, equalizer.bands))
            .putString("preset", equalizer.preset)
            .apply()
    }

    fun save(context: Context, name: String) {
        val now = _current.value
        val preset = EqPreset(name, now.preampDb, now.bands)
        prefs(context).edit().putString(PRESET + name, presetText(preset.preampDb, preset.bands)).apply()
        _presets.value = (_presets.value.filter { it.name != name } + preset).sortedBy { it.name.lowercase() }
        set(context, now.copy(preset = name))
    }

    fun delete(context: Context, name: String) {
        prefs(context).edit().remove(PRESET + name).apply()
        _presets.value = _presets.value.filter { it.name != name }
        if (_current.value.preset == name) set(context, _current.value.copy(preset = null))
    }

    private const val PRESET = "preset:"
}

/**
 * Applies the equalizer to the PCM on its way to the output, at every bit depth; an audio processor
 * would be skipped with float output. While the equalizer changes nothing, buffers pass untouched.
 */
@OptIn(UnstableApi::class)
internal class EqualizerSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    private var encoding = C.ENCODING_INVALID
    private var channels = 0
    private var rate = 0

    private var applied: Equalizer? = null
    private var filters = emptyList<Biquad>()
    private var gain = 1.0
    /** Two delay values for each filter of each channel. */
    private var memory = DoubleArray(0)

    private var out: ByteBuffer = ByteBuffer.allocateDirect(0)
    /** [out] holds a filtered copy the output has not fully taken yet. */
    private var pending = false
    /** The output has taken only part of an untouched buffer. */
    private var passing = false

    override fun configure(config: AudioSink.AudioSinkConfig) {
        encoding = config.format.pcmEncoding
        channels = config.format.channelCount
        rate = config.format.sampleRate
        applied = null
        super.configure(config)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (!pending) {
            val now = EqualizerStore.current.value
            val width = width()
            // A buffer begun untouched must be finished that way, even if the equalizer just came on.
            if (passing || !now.changesSound || width == 0 || channels <= 0 || rate <= 0) {
                applied = null
                passing = !super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
                return !passing
            }
            if (now !== applied) tune(now)
            filter(buffer.duplicate().order(ByteOrder.nativeOrder()), width)
            pending = true
        }
        // The output must be offered the same buffer until it has taken all of it.
        if (!super.handleBuffer(out, presentationTimeUs, encodedAccessUnitCount)) return false
        pending = false
        buffer.position(buffer.limit())
        return true
    }

    override fun flush() {
        pending = false
        passing = false
        memory.fill(0.0)
        super.flush()
    }

    override fun reset() {
        pending = false
        passing = false
        applied = null
        super.reset()
    }

    private fun width() = when (encoding) {
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_24BIT -> 3
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
        else -> 0
    }

    private fun tune(now: Equalizer) {
        filters = now.bands.filter { it.active }.map { Biquad.of(it, rate) }
        gain = 10.0.pow(now.preampDb / 20.0)
        // Kept while only the values change, so dragging a slider does not click.
        val size = filters.size * channels * 2
        if (memory.size != size || applied == null) memory = DoubleArray(size)
        applied = now
    }

    private fun filter(data: ByteBuffer, width: Int) {
        if (out.capacity() < data.remaining()) out = ByteBuffer.allocateDirect(data.remaining())
        out.clear()
        out.order(ByteOrder.nativeOrder())
        var at = data.position()
        var channel = 0
        while (at + width <= data.limit()) {
            var x = when (encoding) {
                C.ENCODING_PCM_16BIT -> data.getShort(at) / 32768.0
                C.ENCODING_PCM_24BIT ->
                    ((data.get(at + 2).toInt() shl 16) or ((data.get(at + 1).toInt() and 0xFF) shl 8) or
                        (data.get(at).toInt() and 0xFF)) / 8388608.0
                C.ENCODING_PCM_32BIT -> data.getInt(at) / 2147483648.0
                else -> data.getFloat(at).toDouble()
            } * gain
            var i = channel * filters.size * 2
            for (f in filters) {
                // Transposed direct form II.
                val y = f.b0 * x + memory[i]
                memory[i] = f.b1 * x - f.a1 * y + memory[i + 1]
                memory[i + 1] = f.b2 * x - f.a2 * y
                x = y
                i += 2
            }
            when (encoding) {
                C.ENCODING_PCM_16BIT -> out.putShort((x * 32768.0).roundToInt().coerceIn(-32768, 32767).toShort())
                C.ENCODING_PCM_24BIT -> {
                    val v = (x * 8388608.0).roundToInt().coerceIn(-8388608, 8388607)
                    out.put(v.toByte()).put((v shr 8).toByte()).put((v shr 16).toByte())
                }
                C.ENCODING_PCM_32BIT ->
                    out.putInt((x * 2147483648.0).coerceIn(-2147483648.0, 2147483647.0).toInt())
                // Float has headroom; the output clips it if it must.
                else -> out.putFloat(x.toFloat())
            }
            at += width
            channel = (channel + 1) % channels
        }
        out.flip()
    }
}
