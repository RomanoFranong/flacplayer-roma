package dev.flacplayer.ui.screen

import dev.flacplayer.core.signalpath.Band
import dev.flacplayer.core.signalpath.EqPreset
import dev.flacplayer.core.signalpath.Equalizer
import dev.flacplayer.core.signalpath.FilterType
import dev.flacplayer.core.signalpath.safePreampDb
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

/** A value the wheel can turn, once its row has been selected. */
enum class EqParam { Preset, Band, Type, Frequency, Gain, Q, Preamp }

data class EqState(
    val equalizer: Equalizer = Equalizer(),
    /** The ones the user saved. */
    val presets: List<EqPreset> = emptyList(),
    /** Which band the band rows are about. */
    val band: Int = 0,
    /** What the wheel is turning; null while it moves through the rows. */
    val editing: EqParam? = null,
) {
    val index: Int get() = band.coerceIn(0, (equalizer.bands.size - 1).coerceAtLeast(0))
    val current: Band? get() = equalizer.bands.getOrNull(index)
    val all: List<EqPreset> get() = EqPreset.BUILT_IN + presets
}

internal fun hertz(value: Float) =
    if (value < 1_000) "${value.roundToInt()} Hz" else String.format(Locale.ROOT, "%.2f kHz", value / 1_000)

internal fun decibels(value: Float) = String.format(Locale.ROOT, "%+.1f dB", value)

internal fun eqRows(eq: EqState): List<MenuItem> = buildList {
    val e = eq.equalizer
    fun adjust(label: String, param: EqParam, value: String) =
        add(MenuItem(label, MenuAction.Adjust(param), if (eq.editing == param) "‹ $value ›" else value))
    fun run(label: String, command: Command, value: String? = null) = add(MenuItem(label, MenuAction.Run(command), value))
    fun change(label: String, next: Equalizer, value: String? = null) =
        add(MenuItem(label, MenuAction.SetEqualizer(next), value))

    change("Equalizer", e.copy(on = !e.on), if (e.on) "On" else "Off")
    adjust("Preset", EqParam.Preset, e.preset ?: "Custom")
    val band = eq.current
    if (band != null) {
        adjust("Band", EqParam.Band, "${eq.index + 1} of ${e.bands.size}")
        adjust("Type", EqParam.Type, band.type.label)
        adjust("Frequency", EqParam.Frequency, hertz(band.frequency))
        if (band.type.hasGain) adjust("Gain", EqParam.Gain, decibels(band.gainDb))
        adjust("Q (width)", EqParam.Q, String.format(Locale.ROOT, "%.2f", band.q))
        change("Band Enabled", e.withBand(eq.index, band.copy(on = !band.on)), if (band.on) "On" else "Off")
    }
    adjust("Preamp", EqParam.Preamp, decibels(e.preampDb))
    val safe = e.safePreampDb()
    if (e.preampDb > safe + 0.05f) {
        change("Stop Clipping", e.copy(preampDb = safe, preset = null), decibels(safe))
    }
    if (e.bands.size < Band.MAX_BANDS) add(MenuItem("Add Band", MenuAction.AddBand))
    if (band != null) change("Remove Band", e.copy(bands = e.bands.filterIndexed { i, _ -> i != eq.index }, preset = null))
    run("Save Preset…", Command.SavePreset)
    e.preset?.takeIf { name -> eq.presets.any { it.name == name } }?.let { run("Delete Preset", Command.DeletePreset(it), it) }
    run("Paste Preset", Command.PastePreset)
    run("Copy Preset", Command.CopyPreset)
}

/** Changing a value by hand means these are no longer a preset's settings. */
internal fun Equalizer.withBand(index: Int, band: Band) =
    copy(bands = bands.toMutableList().also { it[index] = band.clamped() }, preset = null)

private fun tenth(value: Float) = (value * 10).roundToInt() / 10f

/** One turn of the wheel by [steps] detents while [param] is being edited. */
internal fun turn(eq: EqState, param: EqParam, steps: Int, multiplier: Int): EqState {
    val e = eq.equalizer
    fun <T> step(all: List<T>, from: Int) = all[(from + steps).coerceIn(0, all.size - 1)]
    fun band(change: (Band) -> Band): EqState {
        val now = eq.current ?: return eq
        return eq.copy(equalizer = e.withBand(eq.index, change(now)))
    }
    return when (param) {
        EqParam.Preset -> {
            val at = eq.all.indexOfFirst { it.name == e.preset }
            // From custom settings, the first turn goes to the first preset.
            val preset = if (at < 0) eq.all.first() else step(eq.all, at)
            // Choosing a preset is asking to hear it.
            eq.copy(equalizer = Equalizer(true, preset.preampDb, preset.bands, preset.name))
        }
        EqParam.Band -> eq.copy(band = (eq.index + steps).coerceIn(0, (e.bands.size - 1).coerceAtLeast(0)))
        EqParam.Type -> band { it.copy(type = step(FilterType.entries, it.type.ordinal)) }
        // A twelfth of an octave each detent; faster when spun.
        EqParam.Frequency -> band {
            it.copy(frequency = (it.frequency * 2f.pow(steps * multiplier / 12f)).roundToInt().toFloat())
        }
        EqParam.Gain -> band { it.copy(gainDb = tenth(it.gainDb + steps * 0.5f)) }
        EqParam.Q -> band { it.copy(q = (it.q * 1.1f.pow(steps) * 100).roundToInt() / 100f) }
        EqParam.Preamp -> eq.copy(
            equalizer = e.copy(
                preampDb = tenth(e.preampDb + steps * 0.5f).coerceIn(-Band.MAX_GAIN * 2, Band.MAX_GAIN),
                preset = null,
            ),
        )
    }
}
