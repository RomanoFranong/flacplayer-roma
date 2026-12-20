package dev.flacplayer.ui.screen

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import dev.flacplayer.core.library.AlbumKey
import dev.flacplayer.core.library.Library
import dev.flacplayer.core.library.art
import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dev.flacplayer.core.library.ArtRequest
import kotlin.math.roundToInt

/** Sleeves visible behind the front one. */
private const val DEPTH = 4

/**
 * A record crate seen from the front: the chosen sleeve stands upright, the ones still to come peek
 * over its top, and the ones already passed have tipped forward out of the way.
 */
@Composable
internal fun AlbumWallScreen(
    level: Level,
    active: Boolean,
    items: List<MenuItem>,
    library: Library,
    theme: PlayerTheme,
    onEvent: (Event) -> Unit,
) {
    if (items.isEmpty()) {
        Message(theme, "No albums yet.")
        return
    }
    val selected = level.selected.coerceIn(0, items.lastIndex)
    val position by animateFloatAsState(selected.toFloat(), spring(stiffness = 500f), label = "crate")
    val current by rememberUpdatedState(selected)
    val item = items[selected]
    val spoken = "${item.label} by ${item.detail}, ${selected + 1} of ${items.size}"

    val chosen = (item.action as? MenuAction.Open)?.route as? Route.Album
    Box(Modifier.fillMaxSize()) {
    Backdrop(chosen?.key?.let { library.albumSongs(it).firstOrNull()?.art }, theme)
    Column(
        Modifier
            .fillMaxSize()
            .pointerInput(active) {
                if (!active) return@pointerInput
                // Dragging down pulls the next sleeve forward, as if flipping through a crate.
                var travel = 0f
                val step = 36.dp.toPx()
                detectVerticalDragGestures(onDragStart = { travel = 0f }) { change, amount ->
                    change.consume()
                    travel += amount
                    val steps = (travel / step).toInt()
                    if (steps != 0) {
                        travel -= steps * step
                        onEvent(Event.Highlight(current + steps))
                    }
                }
            }
            // One node for screen readers: it says which sleeve is in front and can move through them.
            .clearAndSetSemantics {
                contentDescription = "Album Wall. $spoken"
                onClick("Open album") { onEvent(Event.Activate(current)); true }
                customActions = listOf(
                    CustomAccessibilityAction("Next album") { onEvent(Event.Highlight(current + 1)); true },
                    CustomAccessibilityAction("Previous album") { onEvent(Event.Highlight(current - 1)); true },
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val sleeve = min(maxHeight * 0.64f, maxWidth * 0.55f)
            val first = (position.roundToInt() - 1).coerceAtLeast(0)
            val last = (position.roundToInt() + DEPTH).coerceAtMost(items.lastIndex)
            // Back to front.
            for (index in last downTo first) {
                key(index) {
                    val offset = index - position
                    val route = (items[index].action as? MenuAction.Open)?.route as? Route.Album
                    Sleeve(
                        route?.key,
                        library,
                        theme,
                        offset,
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 6.dp)
                            .size(sleeve)
                            .graphicsLayer {
                                transformOrigin = TransformOrigin(0.5f, 1f)
                                if (offset >= 0f) {
                                    val scale = 1f - 0.09f * offset
                                    scaleX = scale
                                    scaleY = scale
                                    translationY = -offset * size.height * 0.21f
                                    alpha = (DEPTH - offset).coerceIn(0f, 1f)
                                } else {
                                    rotationX = offset * 75f
                                    translationY = -offset * size.height * 0.1f
                                    alpha = (1f + offset).coerceIn(0f, 1f)
                                }
                            }
                            .clickable(enabled = active) {
                                onEvent(if (index == current) Event.Activate(index) else Event.Highlight(index))
                            },
                    )
                }
            }
        }
        val text = TextStyle(theme.lcdText, 14.sp, textAlign = TextAlign.Center, fontFamily = theme.menuFont)
        // A plate of the screen's own colour, so the words read over any cover.
        Column(
            Modifier
                .padding(start = 8.dp, end = 8.dp, bottom = 4.dp)
                .background(theme.lcdBackground.copy(alpha = 0.86f), RoundedCornerShape(6.dp))
                .padding(vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        BasicText(
            item.label,
            Modifier.padding(horizontal = 10.dp),
            text.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        BasicText(
            "${item.detail} · ${selected + 1} of ${items.size}",
            Modifier.padding(horizontal = 10.dp),
            text.copy(fontSize = 11.sp, color = theme.lcdText.copy(alpha = 0.85f)),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        }
    }
    }
}

private const val BACKDROP_SIDE = 48

/** The front sleeve's picture, blurred, filling the screen, with its edges lifted towards white. */
@Composable
private fun Backdrop(art: ArtRequest?, theme: PlayerTheme) {
    val context = LocalContext.current
    var picture by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(art) {
        val result = art?.let {
            val request = ImageRequest.Builder(context).data(it).size(BACKDROP_SIDE).allowHardware(false).build()
            SingletonImageLoader.get(context).execute(request) as? SuccessResult
        }
        // Shrunk to a few pixels it is already soft, on phones too old for a real blur as well.
        picture = result?.image?.toBitmap()
            ?.let { Bitmap.createScaledBitmap(it, BACKDROP_SIDE, BACKDROP_SIDE, true).asImageBitmap() }
    }
    Crossfade(picture, Modifier.fillMaxSize(), label = "backdrop") { shown ->
        // Without a picture the plain screen stays.
        if (shown == null) return@Crossfade
        Box(
            Modifier.fillMaxSize().drawWithContent {
                drawContent()
                drawRect(theme.lcdBackground.copy(alpha = 0.3f))
                drawRect(
                    Brush.radialGradient(
                        0.45f to Color.Transparent,
                        1f to Color.White.copy(alpha = 0.7f),
                        center = center,
                        radius = size.maxDimension * 0.66f,
                    ),
                )
            },
        ) {
            Image(
                shown,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().blur(22.dp),
                contentScale = ContentScale.Crop,
                colorFilter = if (theme.monochrome) {
                    ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
                } else {
                    null
                },
                filterQuality = FilterQuality.High,
            )
        }
    }
}

@Composable
private fun Sleeve(
    album: AlbumKey?,
    library: Library,
    theme: PlayerTheme,
    offset: Float,
    modifier: Modifier,
) {
    Box(
        modifier
            .background(theme.lcdBackground)
            .drawWithContent {
                drawContent()
                // Sleeves further back sit in the crate's shadow.
                if (offset > 0f) drawRect(Color.Black.copy(alpha = (offset * 0.18f).coerceAtMost(0.6f)))
            }
            .padding(1.dp),
    ) {
        val art = album?.let { library.albumSongs(it).firstOrNull()?.art }
        CoverArt(album.hashCode(), theme, Modifier.fillMaxSize(), art)
    }
}
