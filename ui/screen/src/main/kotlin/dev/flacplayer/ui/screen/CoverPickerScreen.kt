package dev.flacplayer.ui.screen

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage

/** The highlighted cover large, all of them in a row below. The wheel moves; the centre button picks. */
@Composable
internal fun CoverPickerScreen(
    level: Level,
    active: Boolean,
    options: List<CoverOption>,
    theme: PlayerTheme,
    onEvent: (Event) -> Unit,
) {
    val selected = level.selected.coerceIn(0, options.lastIndex)
    val option = options[selected]
    val style = TextStyle(theme.lcdText, 14.sp, FontWeight.SemiBold, fontFamily = theme.menuFont)
    Column(Modifier.fillMaxSize().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).aspectRatio(1f, matchHeightConstraintsFirst = true)) {
            AsyncImage(option.picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        BasicText(option.title, Modifier.padding(top = 4.dp), style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicText(
            "${selected + 1} of ${options.size} · ${option.detail}",
            style = style.copy(fontSize = 11.sp, fontWeight = FontWeight.Normal),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
            options.forEachIndexed { i, other ->
                AsyncImage(
                    other.picture,
                    contentDescription = null,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .aspectRatio(1f)
                        .border(2.dp, if (i == selected) theme.highlightBottom else Color.Transparent)
                        .padding(2.dp)
                        .clickable { if (active) onEvent(Event.Activate(i)) }
                        .semantics {
                            this.selected = i == selected
                            contentDescription = "Cover ${i + 1}: ${other.title}, ${other.detail}"
                        },
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
}
