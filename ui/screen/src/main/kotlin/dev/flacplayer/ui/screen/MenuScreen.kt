package dev.flacplayer.ui.screen

import coil3.compose.AsyncImage
import dev.flacplayer.core.library.ArtRequest
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.collectLatest

@Composable
internal fun MenuScreen(
    level: Level,
    active: Boolean,
    items: List<MenuItem>,
    theme: PlayerTheme,
    onEvent: (Event) -> Unit,
    mosaic: List<ArtRequest> = emptyList(),
) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (level.selected - 3).coerceAtLeast(0))
    KeepHighlightVisible(listState, level.selected, active, onEvent)

    Row(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxHeight(), state = listState) {
            itemsIndexed(items) { index, item ->
                MenuRow(item, index == level.selected, theme) { if (active) onEvent(Event.Activate(index)) }
            }
        }
        // The highlighted theme, in miniature.
        if (level.route == Route.Themes) {
            ThemeChoice.entries.getOrNull(level.selected)?.let {
                ThemePreview(it, Modifier.weight(1f).fillMaxHeight().padding(8.dp))
            }
        }
        // Split view with art, on the top level only.
        if (level.route == Route.Main && theme.artPane) {
            if (mosaic.isEmpty()) CoverArt(level.selected, theme, Modifier.weight(0.8f).fillMaxHeight())
            else CoverMosaic(mosaic, theme, active, Modifier.weight(0.8f).fillMaxHeight())
        }
    }
}

/** The wheel drags the list along with the highlight; a swipe drags the highlight along with the list. */
@Composable
private fun KeepHighlightVisible(
    listState: LazyListState,
    selected: Int,
    active: Boolean,
    onEvent: (Event) -> Unit,
) {
    LaunchedEffect(selected) {
        val info = listState.layoutInfo
        val full = info.visibleItemsInfo.filter {
            it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset
        }
        if (full.isEmpty()) return@LaunchedEffect
        when {
            selected < full.first().index -> listState.scrollToItem(selected)
            selected > full.last().index -> listState.scrollToItem((selected - full.size + 1).coerceAtLeast(0))
        }
    }

    val currentSelected by rememberUpdatedState(selected)
    LaunchedEffect(listState, active) {
        if (!active) return@LaunchedEffect
        listState.interactionSource.interactions.collectLatest { interaction ->
            if (interaction !is DragInteraction.Stop && interaction !is DragInteraction.Cancel) return@collectLatest
            // Wait for any fling to finish. A new drag cancels this and starts over.
            snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
                if (scrolling) return@collect
                val info = listState.layoutInfo
                val full = info.visibleItemsInfo.filter {
                    it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset
                }
                if (full.isEmpty()) return@collect
                val clamped = currentSelected.coerceIn(full.first().index, full.last().index)
                if (clamped != currentSelected) onEvent(Event.Highlight(clamped))
            }
        }
    }
}

@Composable
private fun MenuRow(item: MenuItem, highlighted: Boolean, theme: PlayerTheme, onClick: () -> Unit) {
    val color = if (highlighted) theme.highlightText else theme.lcdText
    val style = TextStyle(color, 16.sp, FontWeight.SemiBold, fontFamily = theme.menuFont)
    Row(
        Modifier
            .fillMaxWidth()
            .background(
                if (highlighted) Brush.verticalGradient(listOf(theme.highlightTop, theme.highlightBottom))
                else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)),
            )
            .clickable(onClick = onClick)
            .semantics { selected = highlighted }
            .heightIn(min = 30.dp)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(item.label, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.detail?.let { BasicText(it, style = style.copy(fontSize = 12.sp, fontWeight = FontWeight.Normal)) }
        }
        item.value?.let { BasicText(it, style = style.copy(fontWeight = FontWeight.Normal), maxLines = 1) }
        // Decoration: a screen reader would read it as "greater than".
        if (item.chevron) BasicText(">", Modifier.padding(start = 6.dp).clearAndSetSemantics {}, style)
    }
}

private val coverColors = listOf(
    Color(0xFF2E5E8C) to Color(0xFF9CC7E0),
    Color(0xFF7A3E65) to Color(0xFFE6A6B8),
    Color(0xFF2F6B52) to Color(0xFFB8DCA8),
    Color(0xFF8A5A24) to Color(0xFFF0CB80),
    Color(0xFF3D3B73) to Color(0xFFA9A3E0),
)

/** Original placeholder art: a record sleeve whose colour follows [seed]. */
@Composable
internal fun CoverArt(seed: Int, theme: PlayerTheme, modifier: Modifier, art: ArtRequest? = null) {
    val (dark, light) =
        if (theme.monochrome) theme.lcdDim to theme.lcdBackground else coverColors[seed.mod(coverColors.size)]
    // The drawn sleeve stays underneath for songs without a picture.
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.linearGradient(listOf(light, dark), Offset.Zero, Offset(size.width, size.height)))
        val r = size.minDimension * 0.32f
        drawCircle(dark.copy(alpha = 0.85f), r)
        drawCircle(light, r * 0.3f)
        drawCircle(dark, r * 0.06f)
        drawRoundRect(
            Color.White.copy(alpha = 0.18f),
            Offset(size.width * 0.08f, size.height * 0.08f),
            Size(size.width * 0.3f, size.height * 0.04f),
            CornerRadius(4f),
        )
    }
        if (art != null) {
            AsyncImage(
                model = art,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                colorFilter = if (theme.monochrome) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null,
            )
        }
    }
}
