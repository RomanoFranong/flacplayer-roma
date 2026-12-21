package dev.flacplayer.ui.screen

import android.animation.ValueAnimator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.flacplayer.core.library.AlbumKey
import dev.flacplayer.core.library.ArtRequest
import dev.flacplayer.core.library.Library
import dev.flacplayer.core.library.art
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.random.Random

private const val ROWS = 4
/** Slow enough to read as drifting. */
private const val DRIFT_DP_PER_SECOND = 9f

/** The covers worth showing: real pictures, one per album, never the unnamed album. */
internal fun mosaicArt(library: Library): List<ArtRequest> =
    library.albums.filter { it.name != UNKNOWN_ALBUM }
        .mapNotNull { library.albumSongs(it).firstOrNull() }
        .filter { it.customArt != null || it.hasEmbeddedArt || it.folderArtUri != null }
        .map { it.art }

internal const val UNKNOWN_ALBUM = "Unknown Album"

/**
 * Covers laid edge to edge in four rows, in random order, drifting from left to right. Only the covers
 * that scroll in are drawn again; the motion itself is a layer moving, which costs the interface nothing.
 */
@Composable
internal fun CoverMosaic(arts: List<ArtRequest>, theme: PlayerTheme, running: Boolean, modifier: Modifier) {
    BoxWithConstraints(modifier.clipToBounds()) {
        val density = LocalDensity.current
        // Whole pixels, so no hairline shows between covers.
        val tilePx = kotlin.math.floor(with(density) { maxHeight.toPx() } / ROWS)
        val tile = with(density) { tilePx.toDp() }
        val perRow = ceil(maxWidth / tile).toInt() + 2
        val speed = with(density) { DRIFT_DP_PER_SECOND.dp.toPx() }
        // A new shuffle every time the screen appears, dealt out so no cover shows in two rows.
        val rows = remember(arts) {
            val all = arts.shuffled()
            List(ROWS) { r -> all.filterIndexed { i, _ -> i % ROWS == r }.ifEmpty { all } }
        }
        // Starts somewhere along the strip, too.
        var travelled by remember { mutableFloatStateOf(Random.nextInt(1_000) * tilePx) }
        val animating = running && ValueAnimator.areAnimatorsEnabled()
        LaunchedEffect(animating) {
            if (!animating) return@LaunchedEffect
            var last = androidx.compose.runtime.withFrameNanos { it }
            while (true) {
                val now = androidx.compose.runtime.withFrameNanos { it }
                travelled += (now - last) / 1e9f * speed
                last = now
            }
        }
        for (r in 0 until ROWS) {
            // The rows start out of step with one another.
            val start = r * tilePx * 0.37f
            val shift by remember(tilePx) { derivedStateOf { ((travelled + start) / tilePx).toInt() } }
            val covers = rows[r]
            Box(Modifier.offset(y = tile * r).fillMaxWidth()) {
                Box(Modifier.graphicsLayer { translationX = kotlin.math.floor((travelled + start) % tilePx) }) {
                    for (slot in 0 until perRow) {
                        val art = covers[Math.floorMod(slot - shift, covers.size)]
                        CoverArt(art.songUri.hashCode(), theme, Modifier.offset(x = tile * (slot - 1)).size(tile), art)
                    }
                }
            }
        }
    }
}

private const val CELLS = 40

/** A compact disc seen from above, drawn in big pixels, spinning in steps like the rest of the paper look. */
@Composable
internal fun PixelDisc(theme: PlayerTheme, running: Boolean, text: String) {
    var step by remember { mutableLongStateOf(0L) }
    val animating = running && ValueAnimator.areAnimatorsEnabled()
    LaunchedEffect(animating) {
        if (!animating) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(90)
            step++
        }
    }
    // Where each pixel lies on the disc, worked out once.
    val polar = remember {
        Array(CELLS * CELLS) { i ->
            val x = (i % CELLS + 0.5f) / CELLS * 2 - 1
            val y = (i / CELLS + 0.5f) / CELLS * 2 - 1
            floatArrayOf(hypot(x, y), atan2(y, x))
        }
    }
    val ink = theme.lcdText
    val paper = theme.lcdBackground
    val body = lerp(paper, ink, 0.5f)
    val shine = lerp(paper, ink, 0.12f)
    val shade = lerp(paper, ink, 0.78f)
    val hub = lerp(paper, ink, 0.28f)
    Column(
        Modifier.fillMaxSize().padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Canvas(
                Modifier.aspectRatio(1f).fillMaxSize()
                    .semantics { contentDescription = "A compact disc, spinning" },
            ) {
                val cell = size.minDimension / CELLS
                val spin = step * 0.27f
                for (i in polar.indices) {
                    val r = polar[i][0]
                    if (r > 0.96f || r < 0.11f) continue
                    // Two opposite glints sweep round the disc.
                    val glint = cos(2 * (polar[i][1] + spin))
                    val color = when {
                        r > 0.88f -> ink
                        r < 0.3f -> if (r < 0.2f) hub else ink
                        glint > 0.62f -> shine
                        // A checkered edge between light and dark, as pixel art does.
                        glint > 0.4f -> if ((i % CELLS + i / CELLS) % 2 == 0) shine else body
                        glint < -0.7f -> shade
                        else -> body
                    }
                    drawRect(
                        color,
                        Offset(i % CELLS * cell, i / CELLS * cell),
                        Size(cell + 0.6f, cell + 0.6f),
                    )
                }
            }
        }
        BasicText(
            text,
            Modifier.padding(top = 6.dp).clearAndSetSemantics { contentDescription = text.replace("\n", ", ") },
            style = TextStyle(theme.lcdText, 12.sp, textAlign = TextAlign.Center, fontFamily = theme.menuFont),
        )
    }
}
