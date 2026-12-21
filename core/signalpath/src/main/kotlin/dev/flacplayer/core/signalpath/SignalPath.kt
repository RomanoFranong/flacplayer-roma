package dev.flacplayer.core.signalpath

/** A PCM format. [bits] is 32 with [float] true for float samples, and 0 for a lossy (MP3) source. */
data class Pcm(val sampleRate: Int, val bits: Int, val float: Boolean = false)

enum class OutputKind { Speaker, Wired, Usb, Bluetooth, LeAudio, Other }

data class Codec(
    val name: String,
    val sampleRate: Int,
    val bits: Int,
    val channels: String,
    /** Only set for LDAC: "990 kbps" and so on. */
    val quality: String? = null,
)

data class Output(
    val kind: OutputKind = OutputKind.Other,
    val name: String = "",
    /** The rate Android reports for the route, or null if it offers several. */
    val mixerRate: Int? = null,
    val codec: Codec? = null,
    /** The codec can be read once the user pairs the headphones with the app. */
    val canPair: Boolean = false,
)

enum class Verdict { Lossless, Resampled, Reduced, Lossy, Changed, Unknown }

data class Step(val name: String, val detail: String, val verdict: Verdict? = null)

fun kiloHertz(rate: Int): String = if (rate % 1000 == 0) "${rate / 1000} kHz" else "${rate / 1000.0} kHz"

private fun ceiling(codec: Codec): String? = when (codec.name.lowercase().replace("-", " ")) {
    "sbc" -> "up to about 328 kbps"
    "aac" -> "about 256–320 kbps"
    "aptx" -> "352–384 kbps"
    "aptx hd" -> "529–576 kbps"
    "ldac" -> codec.quality
    else -> null
}

/**
 * Follows the audio from the file to the listener. Each step is judged against the one before it, so
 * a loss is shown where it happens. Anything not reported is left unknown rather than guessed.
 *
 * [source] is the file, [track] what the app hands to Android.
 */
fun signalPath(source: Pcm?, track: Pcm?, output: Output, equalizer: Boolean = false): List<Step> {
    // With nothing playing, the output end is still worth showing.
    if (source == null) return listOfNotNull(
        Step("Source", "Nothing playing"),
        bluetoothStep(output, null),
        deviceStep(output),
    )
    val steps = mutableListOf(
        if (source.bits == 0) Step("Source", "MP3 · ${kiloHertz(source.sampleRate)}", Verdict.Lossy)
        else Step("Source", "FLAC ${source.bits}-bit · ${kiloHertz(source.sampleRate)}", Verdict.Lossless),
    )

    // On purpose, but it is no longer the file's samples.
    if (equalizer) steps += Step("Equalizer", "Parametric EQ", Verdict.Changed)

    if (track == null) {
        steps += Step("App output", "Not playing yet", Verdict.Unknown)
    } else {
        // 32-bit float holds any 24-bit sample exactly.
        val precision = if (track.float) 24 else track.bits
        val format = if (track.float) "32-bit float" else "${track.bits}-bit"
        steps += Step(
            "App output",
            "PCM $format · ${kiloHertz(track.sampleRate)}",
            when {
                track.sampleRate != source.sampleRate -> Verdict.Resampled
                precision < source.bits -> Verdict.Reduced
                else -> Verdict.Lossless
            },
        )
    }

    var rate = track?.sampleRate ?: source.sampleRate
    val mixer = output.mixerRate
    if (mixer == null) {
        steps += Step("Android mixer", "Rate not reported", Verdict.Unknown)
    } else {
        steps += Step(
            "Android mixer",
            kiloHertz(mixer),
            if (mixer == rate) Verdict.Lossless else Verdict.Resampled,
        )
        rate = mixer
    }

    bluetoothStep(output, rate)?.let(steps::add)
    steps += deviceStep(output)
    return steps
}

/** [incoming] is the rate reaching Bluetooth, if something is playing. */
private fun bluetoothStep(output: Output, incoming: Int?): Step? {
    if (output.kind != OutputKind.Bluetooth) return null
    val codec = output.codec ?: return Step("Bluetooth", "Codec not shown yet", Verdict.Unknown)
    val parts = listOfNotNull(
        codec.name,
        kiloHertz(codec.sampleRate),
        "${codec.bits}-bit",
        codec.channels,
        ceiling(codec),
    )
    val again =
        if (incoming != null && codec.sampleRate != incoming) " (resampled from ${kiloHertz(incoming)})" else ""
    return Step("Bluetooth", parts.joinToString(" · ") + again, Verdict.Lossy)
}

private fun deviceStep(output: Output): Step {
    val connection = when (output.kind) {
        OutputKind.Speaker -> "Phone speaker"
        OutputKind.Wired -> "Wired"
        OutputKind.Usb -> "USB audio"
        OutputKind.Bluetooth -> "Classic Bluetooth"
        OutputKind.LeAudio -> "Bluetooth LE Audio"
        OutputKind.Other -> "Unknown output"
    }
    return Step("Device", if (output.name.isEmpty()) connection else "${output.name} · $connection")
}
