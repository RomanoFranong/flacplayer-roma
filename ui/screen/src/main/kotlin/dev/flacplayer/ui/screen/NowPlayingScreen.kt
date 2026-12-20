package dev.flacplayer.ui.screen

import dev.flacplayer.core.library.Song
import dev.flacplayer.core.library.art
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun NowPlayingScreen(state: AppState, theme: PlayerTheme, onEvent: (Event) -> Unit) {
    val player = state.player
    val song = player.current
    if (song == null) {
        Message(theme, "Nothing is playing.\nTry Shuffle Songs.")
        return
    }
    val text = TextStyle(theme.lcdText, 13.sp)
    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val small = text.copy(color = theme.lcdDim, fontSize = 11.sp)
            BasicText("${player.index + 1} of ${player.count}", style = small)
            Box(Modifier.weight(1f).padding(start = 12.dp), contentAlignment = Alignment.CenterEnd) {
                state.signal.device?.let { OutputIndicator(it, small, theme, onEvent) }
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverArt(
                song.album.hashCode(),
                theme,
                Modifier
                    .fillMaxHeight()
                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                    .fadeEdges(theme.immersive),
                song.art,
            )
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                BasicText(song.title, style = text.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                BasicText(song.artist, style = text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(song.album, style = text.copy(color = theme.lcdDim), maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(
                    state.signal.codec?.let { "${song.format} → $it ›" } ?: "${song.format} ›",
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .border(1.dp, theme.lcdDim, RoundedCornerShape(4.dp))
                        .clickable(onClickLabel = "Open Signal Path", role = Role.Button) {
                            onEvent(Event.Open(Route.SignalPath))
                        }
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    style = text.copy(fontSize = 11.sp),
                )
            }
        }
        BottomControl(state, song, theme)
    }
}

/** The device the sound is going to. Opens Signal Path, which says more. */
@Composable
private fun OutputIndicator(device: OutputDevice, style: TextStyle, theme: PlayerTheme, onEvent: (Event) -> Unit) {
    Row(
        Modifier
            .clickable(onClickLabel = "Open Signal Path", role = Role.Button) {
                onEvent(Event.Open(Route.SignalPath))
            }
            .semantics(mergeDescendants = true) { contentDescription = "Playing on ${device.label}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutputGlyph(device.icon, theme.lcdDim, Modifier.padding(end = 4.dp).size(11.dp))
        BasicText(device.label, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun OutputGlyph(icon: OutputIcon, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val line = Stroke(w * 0.13f)
        when (icon) {
            OutputIcon.Speaker -> {
                drawRoundRect(color, Offset(w * 0.17f, 0f), Size(w * 0.66f, h), CornerRadius(w * 0.14f), line)
                drawCircle(color, w * 0.17f, Offset(w / 2, h * 0.64f), style = line)
                drawCircle(color, w * 0.08f, Offset(w / 2, h * 0.24f))
            }
            OutputIcon.Headphones -> {
                drawArc(color, 180f, 180f, false, Offset(w * 0.1f, h * 0.08f), Size(w * 0.8f, h * 0.84f), style = line)
                val cup = Size(w * 0.26f, h * 0.42f)
                drawRoundRect(color, Offset(0f, h * 0.5f), cup, CornerRadius(w * 0.09f))
                drawRoundRect(color, Offset(w - cup.width, h * 0.5f), cup, CornerRadius(w * 0.09f))
            }
            OutputIcon.Usb -> {
                // A plug: two pins, a body and its cable.
                drawRect(color, Offset(w * 0.3f, 0f), Size(w * 0.13f, h * 0.3f))
                drawRect(color, Offset(w * 0.57f, 0f), Size(w * 0.13f, h * 0.3f))
                drawRoundRect(color, Offset(w * 0.18f, h * 0.28f), Size(w * 0.64f, h * 0.46f), CornerRadius(w * 0.1f))
                drawRect(color, Offset(w * 0.43f, h * 0.7f), Size(w * 0.14f, h * 0.3f))
            }
        }
    }
}

/** Dissolves the artwork into whatever is behind it. */
private fun Modifier.fadeEdges(enabled: Boolean): Modifier =
    if (!enabled) this else graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(Brush.horizontalGradient(0.55f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
            drawRect(Brush.verticalGradient(0.7f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
        }

@Composable
private fun BottomControl(state: AppState, song: Song, theme: PlayerTheme) {
    val text = TextStyle(theme.lcdText, 12.sp)
    val position = state.player.positionMs
    val duration = state.player.durationMs.takeIf { it > 0 } ?: song.durationMs.coerceAtLeast(1)
    when (state.nowPlayingMode) {
        NowPlayingMode.Progress, NowPlayingMode.Scrub -> {
            val scrubbing = state.nowPlayingMode == NowPlayingMode.Scrub
            // The immersive layout puts the times above the bar.
            if (!theme.immersive) Bar(position.toFloat() / duration, scrubbing, theme)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                BasicText(formatTime(position), style = text)
                if (scrubbing) BasicText("Scrub", style = text.copy(color = theme.lcdDim))
                BasicText("-${formatTime((duration - position).coerceAtLeast(0))}", style = text)
            }
            if (theme.immersive) Bar(position.toFloat() / duration, scrubbing, theme)
        }
        NowPlayingMode.Rating -> {
            val rating = state.ratings[song.id] ?: 0
            BasicText(
                "★".repeat(rating) + "☆".repeat(5 - rating),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Rating $rating of 5" },
                style = text.copy(fontSize = 22.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
            )
        }
        NowPlayingMode.Shuffle -> BasicText(
            "Shuffle: ${if (state.settings.shuffle) "On" else "Off"}",
            modifier = Modifier.fillMaxWidth(),
            style = text.copy(fontSize = 18.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
        )
    }
}

@Composable
private fun Bar(fraction: Float, scrubbing: Boolean, theme: PlayerTheme) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.fillMaxWidth().height(if (scrubbing) 12.dp else 8.dp).clip(shape).background(theme.track)
            .semantics {
                contentDescription = "Track position"
                progressBarRangeInfo = ProgressBarRangeInfo(fraction.coerceIn(0f, 1f), 0f..1f)
            },
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(if (scrubbing) theme.scrub else theme.accent),
        )
    }
}
