package dev.flacplayer.ui.screen

import dev.flacplayer.core.library.Library
import dev.flacplayer.core.library.Song
import dev.flacplayer.core.signalpath.Band
import kotlin.random.Random

private const val SCRUB_STEP_MS = 5_000L
private const val SEEK_STEP_MS = 5_000L
/** Fast-spin acceleration only applies to lists longer than this. */
private const val ACCELERATE_ABOVE = 20

/**
 * All navigation decisions, free of Android so they can be unit tested. Playback itself happens in the
 * player: the reducer only asks for it through [Command]s.
 */
class Reducer(private val library: () -> Library, private val random: Random = Random.Default) {

    fun reduce(state: AppState, event: Event, emit: (Command) -> Unit = {}): AppState = when (event) {
        is Event.Scroll ->
            if (state.level.route.isGame) state.copy(game = state.game.copy(turn = state.game.turn + event.steps * event.multiplier))
            else state.eq.editing
            ?.takeIf { state.level.route == Route.Equalizer }
            ?.let { applyEq(state, turn(state.eq, it, event.steps, event.multiplier), emit) }
            ?: scroll(state, event, emit)
        is Event.EqChanged -> state.copy(eq = state.eq.copy(equalizer = event.equalizer, presets = event.presets))
            .let { if (it.level.route == Route.Equalizer) highlight(it, it.level.selected) else it }
        is Event.EqBand ->
            if (event.index !in state.eq.equalizer.bands.indices) state
            else applyEq(
                state,
                state.eq.copy(equalizer = state.eq.equalizer.withBand(event.index, event.band), band = event.index),
                emit,
            )
        is Event.Highlight -> highlight(stopEditingUnless(state, event.index), event.index)
        is Event.Activate -> activate(highlight(stopEditingUnless(state, event.index), event.index), emit)
        Event.ToggleShuffle -> setShuffle(state, !state.settings.shuffle, emit)
        Event.Select ->
            when {
                state.level.route.isGame -> state.copy(game = state.game.copy(presses = state.game.presses + 1))
                state.level.route == Route.NowPlaying -> cycleMode(state)
                else -> activate(state, emit)
            }
        Event.Menu ->
            // First lets go of the value being turned.
            if (state.eq.editing != null) state.copy(eq = state.eq.copy(editing = null))
            else if (state.stack.size == 1) state
            else state.copy(stack = state.stack.dropLast(1), nowPlayingMode = NowPlayingMode.Progress)
        is Event.Open -> open(state, event.route)
        // Inside the Spotify menus the wheel's buttons work Spotify; elsewhere, this phone's library.
        Event.PlayPause -> when {
            state.inSpotify -> state.also { emit(Command.SpotifyToggle) }
            state.player.count == 0 -> shuffleAll(state, emit)
            else -> state.also { emit(Command.TogglePlay) }
        }
        Event.Next -> state.also { emit(if (it.inSpotify) Command.SpotifyNext else Command.Next) }
        Event.Previous -> state.also { emit(if (it.inSpotify) Command.SpotifyPrevious else Command.Previous) }
        is Event.Seek -> seek(state, event.direction * SEEK_STEP_MS, emit)
        is Event.PlayerChanged -> state.copy(
            player = event.player,
            settings = state.settings.copy(shuffle = event.shuffle, repeat = event.repeat),
            nowPlayingMode =
                if (event.player.current == null) NowPlayingMode.Progress else state.nowPlayingMode,
        )
        is Event.SleepRemaining -> state.copy(sleepRemainingMs = event.ms, sleepAtTrackEnd = event.atTrackEnd)
        is Event.LibraryStatus -> clamp(state.copy(library = event.status))
        Event.LibraryChanged -> clamp(state)
        is Event.SignalChanged ->
            state.copy(signal = event.signal).let { if (it.level.route == Route.SignalPath) clamp(it) else it }
        is Event.SearchChanged -> {
            // New results start at the top.
            val next = state.copy(search = event.search)
            if (next.level.route == Route.SearchResults) highlight(next, 0) else next
        }
        is Event.DownloadsChanged -> {
            val next = state.copy(downloads = event.downloads)
            val route = next.level.route
            when {
                // The download on screen is gone.
                route is Route.DownloadItem && event.downloads.none { it.id == route.id } ->
                    clamp(next.copy(stack = next.stack.dropLast(1)))
                route == Route.Downloads || route is Route.DownloadItem -> clamp(next)
                else -> next
            }
        }
        is Event.SpotifyChanged -> state.copy(spotify = event.spotify).let {
            val route = it.level.route
            if (route == Route.Spotify || route == Route.SpotifyNow || route is Route.SpotifyList) clamp(it) else it
        }
        is Event.ReceiveChanged -> state.copy(receive = event.receive)
            .let { if (it.level.route == Route.Receive) clamp(it) else it }
        is Event.CastChanged -> state.copy(cast = event.cast).let { next ->
            // The list changes length as TVs come and go.
            if (next.level.route != Route.Cast) next
            else highlight(next, next.level.selected)
        }
        is Event.CoversChanged -> state.copy(covers = event.covers).let {
            val route = it.level.route
            if (route == Route.MissingCovers || route is Route.CoverPicker) clamp(it) else it
        }
        // Anything rated while loading wins.
        is Event.RatingsLoaded -> state.copy(ratings = event.ratings + state.ratings)
    }

    private val AppState.inSpotify
        get() = spotify.signedIn &&
            level.route.let { it == Route.Spotify || it == Route.SpotifyNow || it is Route.SpotifyList }

    private fun highlight(state: AppState, index: Int): AppState {
        val count = menuFor(state.level.route, library(), state).size
        if (count == 0) return state
        val level = state.level.copy(selected = index.coerceIn(0, count - 1))
        return state.copy(stack = state.stack.dropLast(1) + level)
    }

    private fun clamp(state: AppState): AppState = highlight(state, state.level.selected)

    private fun scroll(state: AppState, event: Event.Scroll, emit: (Command) -> Unit): AppState {
        if (state.level.route == Route.NowPlaying) {
            if (state.player.current == null) return state
            return when (state.nowPlayingMode) {
                // Volume is a device effect; the view model handles it.
                NowPlayingMode.Progress -> state
                NowPlayingMode.Scrub -> seek(state, event.steps * SCRUB_STEP_MS, emit)
            }
        }
        val count = menuFor(state.level.route, library(), state).size
        val multiplier = if (count > ACCELERATE_ABOVE) event.multiplier else 1
        return highlight(state, state.level.selected + event.steps * multiplier)
    }

    private fun activate(state: AppState, emit: (Command) -> Unit): AppState {
        val item = menuFor(state.level.route, library(), state).getOrNull(state.level.selected) ?: return state
        return when (val action = item.action) {
            is MenuAction.Open -> {
                when (val route = action.route) {
                    is Route.SpotifyList -> emit(Command.SpotifyLoad(route.key))
                    Route.SpotifyNow -> emit(Command.SpotifyLoad(null))
                    Route.MissingCovers -> emit(Command.FindMissingCovers)
                    is Route.CoverPicker -> emit(Command.SearchCovers(route.key))
                    else -> {}
                }
                open(state, action.route)
            }
            is MenuAction.Play -> {
                emit(Command.Play(action.songs, action.index, state.settings.shuffle))
                open(state, Route.NowPlaying)
            }
            MenuAction.ShuffleAll ->
                if (library().songs.isEmpty()) state else open(shuffleAll(state, emit), Route.NowPlaying)
            is MenuAction.Toggle -> toggle(state, action.key, emit)
            is MenuAction.Sleep -> {
                emit(Command.Sleep(action.minutes))
                state.copy(
                    sleepRemainingMs = if (action.minutes > 0) action.minutes * 60_000L else null,
                    sleepAtTrackEnd = action.minutes == SLEEP_END_OF_TRACK,
                )
            }
            is MenuAction.Run -> {
                emit(action.command)
                // Choosing a Spotify song shows what is playing, as choosing a local one does.
                when (action.command) {
                    is Command.SpotifyPlay -> open(state, Route.SpotifyNow)
                    // Picked: go back to where the picker was opened from.
                    is Command.ChooseCover -> state.copy(stack = state.stack.dropLast(1))
                    else -> state
                }
            }
            // Stays on the list, so the others can be tried.
            is MenuAction.Adjust -> state.copy(
                eq = state.eq.copy(editing = action.param.takeIf { it != state.eq.editing }),
            )
            is MenuAction.SetEqualizer -> applyEq(state, state.eq.copy(equalizer = action.equalizer), emit)
            MenuAction.AddBand -> {
                // A new band starts doing nothing, in the middle.
                val e = state.eq.equalizer
                applyEq(
                    state,
                    state.eq.copy(equalizer = e.copy(bands = e.bands + Band(q = 1.4f), preset = null), band = e.bands.size),
                    emit,
                )
            }
            is MenuAction.SetTheme -> state.copy(settings = state.settings.copy(theme = action.theme))
            MenuAction.None -> state
        }
    }

    private fun applyEq(state: AppState, eq: EqState, emit: (Command) -> Unit): AppState {
        if (eq.equalizer != state.eq.equalizer) emit(Command.ApplyEqualizer(eq.equalizer))
        return state.copy(eq = eq)
    }

    private fun stopEditingUnless(state: AppState, row: Int) =
        if (state.eq.editing == null || row == state.level.selected) state
        else state.copy(eq = state.eq.copy(editing = null))

    private fun open(state: AppState, route: Route): AppState =
        if (state.level.route == route) state
        else state.copy(
            // The theme list starts on the one in use.
            stack = state.stack + Level(route, if (route == Route.Themes) state.settings.theme.ordinal else 0),
            nowPlayingMode = NowPlayingMode.Progress,
            eq = state.eq.copy(editing = null),
            // Only on the way in: coming back from an album keeps the order.
            wallSeed = if (route == Route.AlbumWall) random.nextInt() else state.wallSeed,
        )

    private fun shuffleAll(state: AppState, emit: (Command) -> Unit): AppState {
        val songs: List<Song> = library().songs
        if (songs.isEmpty()) return state
        emit(Command.Play(songs, random.nextInt(songs.size), shuffle = true))
        return state.copy(settings = state.settings.copy(shuffle = true))
    }

    private fun setShuffle(state: AppState, on: Boolean, emit: (Command) -> Unit): AppState {
        if (on == state.settings.shuffle) return state
        emit(Command.SetShuffle(on))
        return state.copy(settings = state.settings.copy(shuffle = on))
    }

    private fun toggle(state: AppState, key: SettingKey, emit: (Command) -> Unit): AppState {
        val s = state.settings
        fun <T> next(value: T, all: List<T>) = all[(all.indexOf(value) + 1) % all.size]
        if (key == SettingKey.Shuffle) return setShuffle(state, !s.shuffle, emit)
        val settings = when (key) {
            SettingKey.Repeat -> s.copy(repeat = next(s.repeat, RepeatMode.entries))
            SettingKey.ReplayGain -> s.copy(replayGain = next(s.replayGain, ReplayGain.entries))
            SettingKey.ClickSound -> s.copy(clickSound = !s.clickSound)
            SettingKey.Haptics -> s.copy(haptics = !s.haptics)
            SettingKey.VolumeKeys -> s.copy(volumeKeysScroll = !s.volumeKeysScroll)
            SettingKey.WifiOnly -> s.copy(wifiOnlyDownloads = !s.wifiOnlyDownloads)
            SettingKey.Shuffle -> s
        }
        if (key == SettingKey.Repeat) emit(Command.SetRepeat(settings.repeat))
        return state.copy(settings = settings)
    }

    private fun cycleMode(state: AppState): AppState =
        if (state.player.current == null) state
        else state.copy(
            nowPlayingMode = NowPlayingMode.entries[(state.nowPlayingMode.ordinal + 1) % NowPlayingMode.entries.size],
        )

    private fun seek(state: AppState, deltaMs: Long, emit: (Command) -> Unit): AppState {
        val player = state.player
        if (player.current == null) return state
        emit(Command.SeekBy(deltaMs))
        val position = (player.positionMs + deltaMs).coerceIn(0, player.durationMs.coerceAtLeast(0))
        return state.copy(player = player.copy(positionMs = position))
    }
}
