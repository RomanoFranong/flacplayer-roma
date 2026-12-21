package dev.flacplayer.core.signalpath

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** [code] is the name in the common "Filter: ON PK Fc 100 Hz …" text format. */
enum class FilterType(val label: String, val code: String, val hasGain: Boolean) {
    Peak("Peak", "PK", true),
    LowShelf("Low shelf", "LSC", true),
    HighShelf("High shelf", "HSC", true),
    LowPass("Low pass", "LPQ", false),
    HighPass("High pass", "HPQ", false),
}

data class Band(
    val type: FilterType = FilterType.Peak,
    val frequency: Float = 1_000f,
    val gainDb: Float = 0f,
    val q: Float = 1f,
    val on: Boolean = true,
) {
    /** Whether it changes the sound at all. */
    val active: Boolean get() = on && (!type.hasGain || abs(gainDb) >= 0.05f)

    fun clamped() = copy(
        frequency = frequency.coerceIn(MIN_HZ, MAX_HZ),
        gainDb = gainDb.coerceIn(-MAX_GAIN, MAX_GAIN),
        q = q.coerceIn(MIN_Q, MAX_Q),
    )

    companion object {
        const val MIN_HZ = 20f
        const val MAX_HZ = 20_000f
        const val MAX_GAIN = 15f
        const val MIN_Q = 0.1f
        const val MAX_Q = 10f
        const val MAX_BANDS = 12
    }
}

data class Equalizer(
    val on: Boolean = false,
    val preampDb: Float = 0f,
    val bands: List<Band> = EqPreset.FLAT.bands,
    /** The preset these settings came from, until something is changed. */
    val preset: String? = EqPreset.FLAT.name,
) {
    /** False means samples can pass untouched. */
    val changesSound: Boolean get() = on && (abs(preampDb) >= 0.05f || bands.any { it.active })
}

data class EqPreset(val name: String, val preampDb: Float, val bands: List<Band>) {
    companion object {
        private fun low(hz: Float, db: Float) = Band(FilterType.LowShelf, hz, db, 0.7f)
        private fun peak(hz: Float, db: Float, q: Float = 1f) = Band(FilterType.Peak, hz, db, q)
        private fun high(hz: Float, db: Float) = Band(FilterType.HighShelf, hz, db, 0.7f)

        val FLAT = EqPreset("Flat", 0f, listOf(low(100f, 0f), peak(400f, 0f), peak(1_500f, 0f), peak(4_000f, 0f), high(10_000f, 0f)))

        /** Each preamp leaves room for the preset's own boost, so none of them clips. */
        val BUILT_IN = listOf(
            FLAT,
            EqPreset("Bass Boost", -6f, listOf(low(105f, 6f), peak(400f, -1f), peak(1_500f, 0f), peak(4_000f, 0f), high(10_000f, 0f))),
            EqPreset("Treble Boost", -5f, listOf(low(100f, 0f), peak(400f, 0f), peak(1_500f, 0f), peak(4_000f, 2f), high(9_000f, 4f))),
            EqPreset("Vocal", -4f, listOf(low(120f, -2f), peak(350f, -1f), peak(1_500f, 2f), peak(3_000f, 3f, 1.2f), high(10_000f, 0f))),
            EqPreset("Loudness", -5.5f, listOf(low(90f, 5f), peak(400f, -1.5f), peak(1_500f, 0f), peak(4_000f, 0f), high(9_000f, 4f))),
        )
    }
}

/** One second-order filter, normalised so that a0 is 1. From the Audio EQ Cookbook (R. Bristow-Johnson). */
data class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
    fun gainDb(frequency: Double, sampleRate: Int): Double {
        val w = 2 * PI * frequency / sampleRate
        val c1 = cos(w)
        val c2 = cos(2 * w)
        val s1 = sin(w)
        val s2 = sin(2 * w)
        val numRe = b0 + b1 * c1 + b2 * c2
        val numIm = b1 * s1 + b2 * s2
        val denRe = 1 + a1 * c1 + a2 * c2
        val denIm = a1 * s1 + a2 * s2
        return 10 * log10(((numRe * numRe + numIm * numIm) / (denRe * denRe + denIm * denIm)).coerceAtLeast(1e-12))
    }

    companion object {
        fun of(band: Band, sampleRate: Int): Biquad {
            // A filter at or above half the sample rate is not stable.
            val w = 2 * PI * band.frequency.toDouble().coerceAtMost(sampleRate * 0.49) / sampleRate
            val cosW = cos(w)
            val alpha = sin(w) / (2 * band.q)
            val a = 10.0.pow(band.gainDb / 40.0)
            val shelf = 2 * sqrt(a) * alpha
            fun make(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) =
                Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
            return when (band.type) {
                FilterType.Peak -> make(1 + alpha * a, -2 * cosW, 1 - alpha * a, 1 + alpha / a, -2 * cosW, 1 - alpha / a)
                FilterType.LowShelf -> make(
                    a * ((a + 1) - (a - 1) * cosW + shelf), 2 * a * ((a - 1) - (a + 1) * cosW),
                    a * ((a + 1) - (a - 1) * cosW - shelf),
                    (a + 1) + (a - 1) * cosW + shelf, -2 * ((a - 1) + (a + 1) * cosW), (a + 1) + (a - 1) * cosW - shelf,
                )
                FilterType.HighShelf -> make(
                    a * ((a + 1) + (a - 1) * cosW + shelf), -2 * a * ((a - 1) + (a + 1) * cosW),
                    a * ((a + 1) + (a - 1) * cosW - shelf),
                    (a + 1) - (a - 1) * cosW + shelf, 2 * ((a - 1) - (a + 1) * cosW), (a + 1) - (a - 1) * cosW - shelf,
                )
                FilterType.LowPass -> make((1 - cosW) / 2, 1 - cosW, (1 - cosW) / 2, 1 + alpha, -2 * cosW, 1 - alpha)
                FilterType.HighPass -> make((1 + cosW) / 2, -(1 + cosW), (1 + cosW) / 2, 1 + alpha, -2 * cosW, 1 - alpha)
            }
        }
    }
}

/** The level change at [frequency] with everything applied, for the graph. */
fun Equalizer.responseDb(frequency: Double, sampleRate: Int = 48_000): Double =
    preampDb + bands.filter { it.active }.sumOf { Biquad.of(it, sampleRate).gainDb(frequency, sampleRate) }

/** The preamp that keeps the loudest frequency at or below full scale. */
fun Equalizer.safePreampDb(): Float {
    val flat = copy(preampDb = 0f)
    val peak = (0..200).maxOf { flat.responseDb(20.0 * 1000.0.pow(it / 200.0)) }
    // Rounded down to a tenth.
    return if (peak <= 0.0) 0f else (-kotlin.math.ceil(peak * 10) / 10).toFloat().coerceAtLeast(-Band.MAX_GAIN * 2)
}

// --- Text form: what "Import" accepts and what is saved. ---

private fun number(value: Float) = String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')

fun presetText(preampDb: Float, bands: List<Band>): String = buildString {
    appendLine("Preamp: ${number(preampDb)} dB")
    bands.forEachIndexed { i, b ->
        append("Filter ${i + 1}: ${if (b.on) "ON" else "OFF"} ${b.type.code} Fc ${number(b.frequency)} Hz")
        if (b.type.hasGain) append(" Gain ${number(b.gainDb)} dB")
        appendLine(" Q ${number(b.q)}")
    }
}

private val preampLine = Regex("""^\s*Preamp:\s*(-?[\d.]+)\s*dB""", RegexOption.IGNORE_CASE)
private val filterLine = Regex(
    """^\s*Filter\s*\d*:\s*(ON|OFF)\s+([A-Z]+)\s+Fc\s+([\d.]+)\s*Hz(?:\s+Gain\s+(-?[\d.]+)\s*dB)?(?:\s+Q\s+([\d.]+))?""",
    RegexOption.IGNORE_CASE,
)

/** Reads the text format shared by common headphone EQ tools; null if it holds no filter. */
fun parsePreset(name: String, text: String): EqPreset? {
    var preamp = 0f
    val bands = ArrayList<Band>()
    for (line in text.lineSequence()) {
        preampLine.find(line)?.let { preamp = it.groupValues[1].toFloatOrNull() ?: 0f }
        val match = filterLine.find(line) ?: continue
        val (state, code, hz, gain, q) = match.destructured
        val type = when (code.uppercase()) {
            "PK", "PEQ" -> FilterType.Peak
            "LS", "LSC", "LSQ" -> FilterType.LowShelf
            "HS", "HSC", "HSQ" -> FilterType.HighShelf
            "LP", "LPQ" -> FilterType.LowPass
            "HP", "HPQ" -> FilterType.HighPass
            else -> continue
        }
        bands += Band(
            type,
            hz.toFloatOrNull() ?: continue,
            gain.toFloatOrNull() ?: 0f,
            q.toFloatOrNull() ?: 0.71f,
            state.equals("ON", ignoreCase = true),
        ).clamped()
        if (bands.size == Band.MAX_BANDS) break
    }
    return if (bands.isEmpty()) null else EqPreset(name, preamp.coerceIn(-Band.MAX_GAIN * 2, Band.MAX_GAIN), bands)
}
