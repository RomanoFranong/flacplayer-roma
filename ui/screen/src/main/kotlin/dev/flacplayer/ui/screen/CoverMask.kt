package dev.flacplayer.ui.screen

/** Side of the square picture the cover is read at. */
internal const val MASK_SIDE = 96

/**
 * The cover reduced to what the face needs: its commonest colour, up to three others, and a picture
 * whose red, green and blue say how much of each of those three is at that spot.
 */
internal class CoverMask(val background: Int, val accents: IntArray, val pixels: IntArray)

private fun channel(color: Int, shift: Int) = (color shr shift) and 0xFF

private fun distance(a: Int, b: Int): Int {
    val r = channel(a, 16) - channel(b, 16)
    val g = channel(a, 8) - channel(b, 8)
    val bl = channel(a, 0) - channel(b, 0)
    return r * r + g * g + bl * bl
}

internal fun coverMask(cover: IntArray, side: Int): CoverMask {
    require(cover.size == side * side && side > 0)
    // Sixty-four coarse colours, commonest first, each as the average of its pixels.
    val bins = cover.indices.groupBy { i ->
        val p = cover[i]
        (channel(p, 16) / 64) * 16 + (channel(p, 8) / 64) * 4 + channel(p, 0) / 64
    }.values.sortedByDescending { it.size }
    val colors = mutableListOf<Int>()
    for (bin in bins) {
        var color = 0xFF shl 24
        for (s in listOf(16, 8, 0)) color = color or ((bin.sumOf { channel(cover[it], s) } / bin.size) shl s)
        if (colors.none { distance(it, color) < 48 * 48 }) colors += color
        if (colors.size == 4) break
    }
    val nearest = IntArray(cover.size) { i -> colors.indices.minBy { distance(colors[it], cover[i]) } }
    val layers = Array(3) { layer ->
        val plane = FloatArray(cover.size) { if (nearest[it] == layer + 1) 1f else 0f }
        // Twice over gives a soft slope around each patch, which the face turns into ripples.
        blur(blur(plane, side, side / 24), side, side / 24)
    }
    val pixels = IntArray(cover.size) { i ->
        var p = 0xFF shl 24
        for (layer in 0..2) p = p or ((layers[layer][i] * 255f).toInt().coerceIn(0, 255) shl (16 - 8 * layer))
        p
    }
    // A plain cover borrows shades of its one colour, so there is still something to draw.
    val accents = IntArray(3) { colors.getOrElse(it + 1) { colors[0] } }
    return CoverMask(colors[0], accents, pixels)
}

/** A box blur, across then down, repeating the edge pixels. */
private fun blur(source: FloatArray, side: Int, radius: Int): FloatArray {
    fun pass(from: FloatArray, step: Int, line: Int): FloatArray {
        val to = FloatArray(from.size)
        for (l in 0 until side) {
            val start = l * line
            var sum = 0f
            for (o in -radius..radius) sum += from[start + o.coerceIn(0, side - 1) * step]
            for (i in 0 until side) {
                to[start + i * step] = sum / (2 * radius + 1)
                sum += from[start + (i + radius + 1).coerceAtMost(side - 1) * step] -
                    from[start + (i - radius).coerceAtLeast(0) * step]
            }
        }
        return to
    }
    return pass(pass(source, 1, side), side, 1)
}
