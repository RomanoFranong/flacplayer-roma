package dev.flacplayer.ui.screen

import dev.flacplayer.core.library.Library
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private data class ScreenKey(val depth: Int, val route: Route)

/**
 * The "LCD" panel: title bar plus the current menu level.
 *
 * [backProgress] is non-null while a predictive back gesture is in flight.
 */
@Composable
fun LcdScreen(
    state: AppState,
    library: Library,
    theme: PlayerTheme,
    backProgress: Float?,
    onEvent: (Event) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(theme.bezelCorner.dp)
    Column(
        modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(theme.lcdBackground, theme.lcdBackgroundBottom)))
            .lcdEffects(theme.monochrome)
            .border(theme.bezelWidth.dp, Color(0xFF15161A), shape)
            .padding(theme.bezelWidth.dp),
    ) {
        TitleBar(titleFor(state.level.route), state, theme)
        Announcer(announcement(state, library))
        Transitions(state, library, theme, backProgress, onEvent, Modifier.weight(1f).fillMaxWidth())
    }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun Transitions(
    state: AppState,
    library: Library,
    theme: PlayerTheme,
    backProgress: Float?,
    onEvent: (Event) -> Unit,
    modifier: Modifier,
) {
    val current = ScreenKey(state.stack.size - 1, state.level.route)
    val previous = state.stack.getOrNull(state.stack.size - 2)?.let { ScreenKey(state.stack.size - 2, it.route) }
    val transitionState = remember { SeekableTransitionState(current) }

    LaunchedEffect(current, backProgress) {
        if (backProgress != null && previous != null) {
            transitionState.seekTo(backProgress, previous)
        } else {
            transitionState.animateTo(current)
        }
    }

    rememberTransition(transitionState, label = "menu").AnimatedContent(
        modifier = modifier,
        transitionSpec = {
            val push = targetState.depth > initialState.depth
            val direction = if (push) 1 else -1
            (slideInHorizontally(tween(220)) { it * direction } togetherWith
                slideOutHorizontally(tween(220)) { -it * direction })
        },
    ) { key ->
        // A level that has just been popped is no longer in the stack; keep showing its last state.
        val live = state.stack.getOrNull(key.depth)?.takeIf { it.route == key.route }
        val last = remember { arrayOf(Level(key.route)) }
        if (live != null) last[0] = live
        ScreenContent(last[0], key == current, state, library, theme, onEvent)
    }
}

@Composable
private fun ScreenContent(
    level: Level,
    active: Boolean,
    state: AppState,
    library: Library,
    theme: PlayerTheme,
    onEvent: (Event) -> Unit,
) {
    Box(Modifier.fillMaxSize().background(screenBrush(theme))) {
        when (level.route) {
            Route.NowPlaying -> NowPlayingScreen(state, theme, onEvent)
            Route.Clock -> ClockScreen(theme)
            Route.Rebound -> ReboundScreen(state.game, theme, active)
            Route.Helm -> HelmScreen(state.game, theme, active)
            Route.About -> PixelDisc(theme, active, "FLAC Player (working title)\nVersion 0.17.0")
            is Route.CoverPicker ->
                if (state.covers.options.isEmpty() || state.covers.loading || state.covers.saving) {
                    MenuScreen(level, active, menuFor(level.route, library, state), theme, onEvent)
                } else {
                    CoverPickerScreen(level, active, state.covers.options, theme, onEvent)
                }
            Route.Equalizer -> Column(Modifier.fillMaxSize()) {
                EqualizerGraph(state.eq, theme, onEvent, Modifier.weight(0.42f).fillMaxWidth())
                Box(Modifier.weight(0.58f)) {
                    MenuScreen(level, active, menuFor(level.route, library, state), theme, onEvent)
                }
            }
            Route.AlbumWall ->
                AlbumWallScreen(level, active, menuFor(level.route, library, state), library, theme, onEvent)
            Route.Main -> {
                val mosaic = remember(library) { mosaicArt(library) }
                MenuScreen(level, active, menuFor(level.route, library, state), theme, onEvent, mosaic)
            }
            else -> MenuScreen(level, active, menuFor(level.route, library, state), theme, onEvent)
        }
    }
}

@Composable
internal fun Message(theme: PlayerTheme, text: String) {
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
        BasicText(text, style = TextStyle(theme.lcdText, 15.sp, textAlign = TextAlign.Center))
    }
}

/** The body of the screen continues the panel gradient below the title bar. */
private fun screenBrush(theme: PlayerTheme) =
    Brush.verticalGradient(listOf(theme.lcdBackground, theme.lcdBackgroundBottom))

/** A faint pixel grid and darkened corners, drawn over the whole panel. */
private fun Modifier.lcdEffects(enabled: Boolean): Modifier =
    if (!enabled) this else drawWithContent {
        drawContent()
        val line = Color.Black.copy(alpha = 0.05f)
        val step = 2.dp.toPx()
        var x = 0f
        while (x < size.width) {
            drawLine(line, Offset(x, 0f), Offset(x, size.height), 1f)
            x += step
        }
        var y = 0f
        while (y < size.height) {
            drawLine(line, Offset(0f, y), Offset(size.width, y), 1f)
            y += step
        }
        drawRect(
            Brush.radialGradient(
                0.6f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.14f),
                radius = size.maxDimension * 0.75f,
            ),
        )
    }

@Composable
private fun TitleBar(title: String, state: AppState, theme: PlayerTheme) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(theme.barTop, theme.barBottom)))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayStateIcon(state.player, theme)
        BasicText(
            title,
            modifier = Modifier.weight(1f).padding(horizontal = 6.dp).semantics { heading() },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                theme.lcdText, 14.sp, FontWeight.Bold,
                fontFamily = theme.menuFont, textAlign = TextAlign.Center,
            ),
        )
        SleepBadge(state, theme)
        BatteryIcon(theme)
    }
}

/** A crescent and the minutes left, while the sleep timer runs. */
@Composable
private fun SleepBadge(state: AppState, theme: PlayerTheme) {
    val minutes = state.sleepRemainingMs?.let { (it + 59_999) / 60_000 }
    if (minutes == null && !state.sleepAtTrackEnd) return
    val spoken = if (minutes == null) "Sleep after this track" else "Sleep in $minutes minutes"
    Row(
        Modifier.padding(end = 6.dp).clearAndSetSemantics { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(10.dp).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            drawCircle(theme.lcdText)
            drawCircle(Color.Black, center = Offset(size.width * 0.75f, size.height * 0.3f), blendMode = BlendMode.Clear)
        }
        if (minutes != null) {
            BasicText("$minutes", Modifier.padding(start = 2.dp), TextStyle(theme.lcdText, 11.sp, FontWeight.Bold))
        }
    }
}

/**
 * The wheel moves a highlight that screen-reader focus does not follow, so what changed is spoken
 * through an invisible live region.
 */
@Composable
private fun Announcer(text: String) {
    Box(
        Modifier.size(1.dp).semantics {
            contentDescription = text
            liveRegion = LiveRegionMode.Polite
        },
    )
}

private fun announcement(state: AppState, library: Library): String = when (state.level.route) {
    // Only the mode and what the wheel changes: the running time would never stop talking.
    Route.NowPlaying -> when (state.nowPlayingMode) {
        NowPlayingMode.Progress -> ""
        NowPlayingMode.Scrub -> "Scrub"
    }
    // The wall describes itself.
    Route.AlbumWall -> menuFor(Route.AlbumWall, library, state).getOrNull(state.level.selected)
        ?.let { "${it.label} by ${it.detail}" }.orEmpty()
    else -> {
        val items = menuFor(state.level.route, library, state)
        items.getOrNull(state.level.selected)?.let { item ->
            // Countdowns and signal values change on their own; only settings are worth repeating.
            val value = item.value.takeIf {
                item.action is MenuAction.Toggle || item.action is MenuAction.Adjust || item.action is MenuAction.SetEqualizer
            }
            listOfNotNull(item.label, value, "${state.level.selected + 1} of ${items.size}").joinToString(", ")
        }.orEmpty()
    }
}

@Composable
private fun PlayStateIcon(player: Player, theme: PlayerTheme) {
    val name = when {
        player.current == null -> "Stopped"
        player.playing -> "Playing"
        else -> "Paused"
    }
    Canvas(Modifier.size(width = 22.dp, height = 12.dp).semantics { contentDescription = name }) {
        if (player.current == null) return@Canvas
        val h = size.height
        if (player.playing) {
            drawPath(
                Path().apply { moveTo(0f, 0f); lineTo(h, h / 2); lineTo(0f, h); close() },
                theme.accent,
            )
        } else {
            drawRect(theme.accent, size = Size(h / 3, h))
            drawRect(theme.accent, Offset(h / 1.6f, 0f), Size(h / 3, h))
        }
    }
}

@Composable
private fun BatteryIcon(theme: PlayerTheme) {
    val context = LocalContext.current
    val level by produceState(batteryPercent(context)) {
        while (true) {
            delay(60_000)
            value = batteryPercent(context)
        }
    }
    Canvas(Modifier.size(width = 22.dp, height = 11.dp).semantics { contentDescription = "Battery $level percent" }) {
        val body = Size(size.width - 3.dp.toPx(), size.height)
        drawRect(theme.batteryOutline, size = body, style = Stroke(1.dp.toPx()))
        drawRect(theme.batteryOutline, Offset(body.width, size.height * 0.3f), Size(2.dp.toPx(), size.height * 0.4f))
        val inset = 2.dp.toPx()
        drawRect(
            if (level <= 20 && !theme.monochrome) Color(0xFFD0342C) else theme.batteryFill,
            Offset(inset, inset),
            Size((body.width - inset * 2) * level / 100f, body.height - inset * 2),
        )
    }
}

private fun batteryPercent(context: Context): Int {
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return 100
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 100)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
    return level * 100 / scale
}
