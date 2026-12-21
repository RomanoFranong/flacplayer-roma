package dev.flacplayer.app

import android.animation.ValueAnimator
import android.os.PowerManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.flacplayer.core.library.art
import dev.flacplayer.core.playback.Spectrum
import dev.flacplayer.ui.screen.ReactiveFace
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import dev.flacplayer.ui.screen.Fold
import dev.flacplayer.ui.screen.placement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import dev.flacplayer.ui.screen.AppState
import dev.flacplayer.ui.screen.Event
import dev.flacplayer.ui.screen.LcdScreen
import dev.flacplayer.core.library.Library
import dev.flacplayer.ui.screen.themeFor
import dev.flacplayer.ui.wheel.ClickWheel
import dev.flacplayer.ui.wheel.WheelColors
import dev.flacplayer.ui.wheel.WheelListener
import dev.flacplayer.ui.wheel.WheelStyle
import dev.flacplayer.ui.wheel.WheelZone

/** Screen above the wheel on phones; side by side in landscape and on 600dp+ windows. */
@Composable
fun PlayerScaffold(state: AppState, library: Library, backProgress: Float?, onEvent: (Event) -> Unit) {
    val theme = themeFor(state.settings.theme)
    val listener = remember(onEvent) {
        object : WheelListener {
            override fun onScroll(detents: Int, multiplier: Int) = onEvent(Event.Scroll(detents, multiplier))
            override fun onSeek(direction: Int) = onEvent(Event.Seek(direction))
            override fun onHoldCenter() = onEvent(Event.ToggleShuffle)
            override fun onPress(zone: WheelZone) = onEvent(
                when (zone) {
                    WheelZone.Center -> Event.Select
                    WheelZone.Menu -> Event.Menu
                    WheelZone.Next -> Event.Next
                    WheelZone.Previous -> Event.Previous
                    WheelZone.PlayPause -> Event.PlayPause
                },
            )
        }
    }
    val colors = WheelColors(theme.wheelRing, theme.wheelLabel, theme.wheelCenter, theme.wheelOutline, theme.wheelInner)
    val wheelStyle = WheelStyle(theme.segmentedWheel, theme.outlineWheel)

    // Fold positions come in window coordinates, so remember where the content starts.
    var origin by remember { mutableStateOf(Offset.Zero) }
    val folding = foldingFeature()
    val density = LocalDensity.current

    // The face fills the window, behind the insets and everything on the device.
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(theme.faceTop, theme.faceBottom)))) {
        if (theme.reactive) MovingFace(state)
    }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(16.dp)
            .onGloballyPositioned { origin = it.positionInWindow() },
    ) {
        val fold = folding?.let {
            val vertical = it.orientation == FoldingFeature.Orientation.VERTICAL
            val from = if (vertical) it.bounds.left - origin.x else it.bounds.top - origin.y
            val to = if (vertical) it.bounds.right - origin.x else it.bounds.bottom - origin.y
            with(density) {
                Fold(vertical, from.toDp().value, to.toDp().value,
                    it.isSeparating || it.state == FoldingFeature.State.HALF_OPENED)
            }
        }
        val place = placement(maxWidth.value, maxHeight.value, fold)

        @Composable
        fun Screen(modifier: Modifier) =
            BoxWithConstraints(modifier.aspectRatio(4f / 3f)) {
                // The panel is one piece of hardware: its contents grow and shrink with it.
                val zoom = (maxWidth / 380.dp).coerceIn(0.85f, 1.8f)
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density * zoom, density.fontScale),
                ) {
                    LcdScreen(state, library, theme, backProgress, onEvent, Modifier.fillMaxSize())
                }
            }

        @Composable
        fun Wheel(modifier: Modifier) =
            Box(modifier, contentAlignment = Alignment.Center) {
                ClickWheel(
                    listener, colors, wheelStyle, state.settings.haptics, state.settings.clickSound,
                    Modifier.widthIn(max = 380.dp),
                )
            }

        if (place.sideBySide) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                val pane = place.split?.let { Modifier.width(it.dp) } ?: Modifier.weight(1f)
                Box(pane, contentAlignment = Alignment.Center) { Screen(Modifier) }
                Spacer(Modifier.width(place.gap.dp))
                Wheel(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                val top = place.split?.let { Modifier.height(it.dp) } ?: Modifier
                Box(top, contentAlignment = Alignment.Center) {
                    Screen(Modifier.widthIn(max = 480.dp).fillMaxWidth())
                }
                Spacer(Modifier.height(place.gap.dp))
                Wheel(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

/** Runs the reactive face only while the app is in front, music plays and the phone is not saving power. */
@Composable
private fun MovingFace(state: AppState) {
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    val context = LocalContext.current
    val song = state.player.current
    // Looked at again whenever playback starts.
    val saving = remember(resumed, state.player.playing) {
        context.getSystemService(PowerManager::class.java).isPowerSaveMode || !ValueAnimator.areAnimatorsEnabled()
    }
    val animate = resumed && state.player.playing && !saving
    // Audio is only analysed while something is there to see it.
    DisposableEffect(animate) {
        Spectrum.enabled = animate
        onDispose { Spectrum.enabled = false }
    }
    val beat = remember { { Spectrum.now().let { it.bass to it.treble } } }
    ReactiveFace(song?.art, themeFor(state.settings.theme).visual ?: return, animate, beat)
}

/** The fold or hinge crossing this window, if any. */
@Composable
private fun foldingFeature(): FoldingFeature? {
    val activity = LocalActivity.current ?: return null
    val tracker = remember(activity) { WindowInfoTracker.getOrCreate(activity) }
    val layout = remember(activity) { tracker.windowLayoutInfo(activity) }.collectAsState(null)
    return layout.value?.displayFeatures?.filterIsInstance<FoldingFeature>()?.firstOrNull()
}
