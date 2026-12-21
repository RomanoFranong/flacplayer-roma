package dev.flacplayer.ui.screen

import dev.flacplayer.core.library.AlbumKey
import dev.flacplayer.core.library.MusicFolder
import dev.flacplayer.core.library.Song
import dev.flacplayer.core.signalpath.Band
import dev.flacplayer.core.signalpath.EqPreset
import dev.flacplayer.core.signalpath.Equalizer
import dev.flacplayer.core.signalpath.Step

enum class ThemeChoice(val label: String) { Silver("Silver"), Black("Black"), Slate("Slate"), Paper("Paper"), Pulse("Pulse"),
    Aurora("Aurora"), Grooves("Grooves"), Halftone("Halftone"),
}
enum class RepeatMode(val label: String) { Off("Off"), All("All"), One("One") }
enum class ReplayGain(val label: String) { Off("Off"), Track("Track"), Album("Album") }

data class Settings(
    val theme: ThemeChoice = ThemeChoice.Silver,
    val clickSound: Boolean = true,
    val haptics: Boolean = true,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.Off,
    val replayGain: ReplayGain = ReplayGain.Off,
    val volumeKeysScroll: Boolean = false,
    val wifiOnlyDownloads: Boolean = true,
)

sealed interface Route {
    data object Main : Route
    data object Music : Route
    data object Playlists : Route
    data class Playlist(val name: String) : Route
    data object Artists : Route
    data class Artist(val name: String) : Route
    data object Albums : Route
    data class Album(val key: AlbumKey) : Route
    data object Songs : Route
    data object Genres : Route
    data class Genre(val name: String) : Route
    data object Composers : Route
    data class Composer(val name: String) : Route
    data object Folders : Route
    /** [path] is a full folder path prefix, e.g. "Music/The Lanterns". */
    data class Folder(val path: String) : Route
    data object AlbumWall : Route
    data object NowPlaying : Route
    data object Settings : Route
    data object Extras : Route
    data object Clock : Route
    data object Rebound : Route
    data object Helm : Route
    data object SleepTimer : Route
    data object SignalPath : Route
    data object About : Route
    data object LibraryFolders : Route
    data object GetMusic : Route
    data object SearchResults : Route
    data object Downloads : Route
    data class DownloadItem(val id: String) : Route
    data object Spotify : Route
    data object Themes : Route
    data object Equalizer : Route
    data object Cast : Route
    data object MissingCovers : Route
    data class CoverPicker(val key: AlbumKey) : Route
    data object Receive : Route
    data object SpotifyNow : Route
    /** [key] names what to fetch, such as "liked" or "playlist:ID". */
    data class SpotifyList(val key: String, val title: String) : Route
}

enum class SettingKey { ClickSound, Haptics, Shuffle, Repeat, ReplayGain, VolumeKeys, WifiOnly }

sealed interface MenuAction {
    data class Open(val route: Route) : MenuAction
    data class Play(val songs: List<Song>, val index: Int) : MenuAction
    data class SetTheme(val theme: ThemeChoice) : MenuAction
    data class Adjust(val param: EqParam) : MenuAction
    data class SetEqualizer(val equalizer: Equalizer) : MenuAction
    data object AddBand : MenuAction
    data object ShuffleAll : MenuAction
    data class Toggle(val key: SettingKey) : MenuAction
    data class Sleep(val minutes: Int) : MenuAction
    /** Something only the app can do: a system dialog or a rescan. */
    data class Run(val command: Command) : MenuAction
    data object None : MenuAction
}

/** Work the reducer asks the app to carry out. */
sealed interface Command {
    /** [index] into the TVs found. */
    data class CastTo(val index: Int) : Command
    data object CastStop : Command
    data class ApplyEqualizer(val equalizer: Equalizer) : Command
    data object SavePreset : Command
    data class DeletePreset(val name: String) : Command
    data object PastePreset : Command
    data object CopyPreset : Command
    data object CastAddress : Command
    data class CastVolume(val steps: Int) : Command
    data class Play(val songs: List<Song>, val index: Int, val shuffle: Boolean) : Command
    data object TogglePlay : Command
    data object Next : Command
    data object Previous : Command
    data class SeekBy(val deltaMs: Long) : Command
    data class SetShuffle(val on: Boolean) : Command
    data class SetRepeat(val mode: RepeatMode) : Command
    data class Sleep(val minutes: Int) : Command
    data class Rate(val songId: String, val stars: Int) : Command
    data object GrantAccess : Command
    data object AddFolder : Command
    data class RemoveFolder(val uri: String) : Command
    data object Rescan : Command
    data object PairHeadphones : Command
    data object DeveloperOptions : Command
    data object AskSearch : Command
    data object AskMagnet : Command
    data object OpenTorrentFile : Command
    data class Download(val id: String, val title: String) : Command
    data class PauseDownload(val id: String) : Command
    data class ResumeDownload(val id: String) : Command
    data class RemoveDownload(val id: String) : Command
    data object SpotifyHelp : Command
    data object FindMissingCovers : Command
    data class SearchCovers(val key: AlbumKey) : Command
    data class ChooseCover(val key: AlbumKey, val index: Int) : Command
    data object SpotifyClientId : Command
    data object SpotifySignIn : Command
    data object SpotifySignOut : Command
    data object SpotifyOpenApp : Command
    data object SpotifySearch : Command
    /** Fetch a list, or with a null key, what is playing. */
    data class SpotifyLoad(val key: String?) : Command
    data class SpotifyPlay(val uris: List<String>, val index: Int, val context: String?) : Command
    data object SpotifyToggle : Command
    data object SpotifyNext : Command
    data object SpotifyPrevious : Command
}

data class MenuItem(
    val label: String,
    val action: MenuAction,
    val value: String? = null,
    /** A second, smaller line. */
    val detail: String? = null,
) {
    val chevron get() = action is MenuAction.Open
}

/** The [MenuAction.Sleep] value for stopping when the current track ends. */
const val SLEEP_END_OF_TRACK = -1

data class Level(val route: Route, val selected: Int = 0)

enum class NowPlayingMode { Progress, Scrub }

/** A mirror of the real player; only [Event.PlayerChanged] and scrubbing change it. */
data class Player(
    val current: Song? = null,
    /** Place in play order. */
    val index: Int = 0,
    val count: Int = 0,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val playing: Boolean = false,
)

data class LibraryState(
    val hasAccess: Boolean = true,
    val scanning: Boolean = false,
    val scanned: Int = 0,
    val scanTotal: Int = 0,
    val folders: List<MusicFolder> = emptyList(),
)

/** What the Signal Path screen and the format badge show. */
data class Signal(
    val steps: List<Step> = emptyList(),
    val canPair: Boolean = false,
    /** The Bluetooth codec's name, once known. */
    val codec: String? = null,
    /** Where the sound is going, for Now Playing; null before it is known. */
    val device: OutputDevice? = null,
)

enum class OutputIcon { Speaker, Headphones, Usb, Tv }

data class OutputDevice(val label: String, val icon: OutputIcon)

data class SearchHit(val id: String, val title: String, val creator: String, val sizeBytes: Long)

data class SearchState(
    val query: String = "",
    val searching: Boolean = false,
    val error: String? = null,
    val hits: List<SearchHit> = emptyList(),
)

data class DownloadRow(
    val id: String,
    val name: String,
    val detail: String,
    val paused: Boolean = false,
    /** Saved or failed: nothing left to pause. */
    val finished: Boolean = false,
)

data class SpotifyRow(val title: String, val detail: String, val uri: String, val opens: String? = null)

data class SpotifyRows(val loading: Boolean = false, val error: String? = null, val rows: List<SpotifyRow> = emptyList())

data class SpotifyTrack(val title: String, val artist: String, val device: String, val playing: Boolean)

data class SpotifyState(
    val hasClientId: Boolean = false,
    val signedIn: Boolean = false,
    val lists: Map<String, SpotifyRows> = emptyMap(),
    val now: SpotifyTrack? = null,
    /** Why the last request did not work. */
    val message: String? = null,
)

data class ReceiveInfo(
    val running: Boolean = false,
    val code: String = "",
    val address: String = "",
    val current: String? = null,
    val saved: Int = 0,
    val skipped: Int = 0,
    val error: String? = null,
)

data class CastInfo(
    /** Name and model of each TV found. */
    val devices: List<Pair<String, String>> = emptyList(),
    val searching: Boolean = false,
    /** The TV being cast to or connected, if any. */
    val target: String? = null,
    val connected: Boolean = false,
    val volumePercent: Int = 0,
    val error: String? = null,
)

/** One picture on offer; [picture] is the image file itself. */
class CoverOption(val title: String, val detail: String, val picture: ByteArray)

data class CoverState(
    /** Albums with no picture, or null while they are being checked. */
    val missing: List<AlbumKey>? = null,
    val loading: Boolean = false,
    val saving: Boolean = false,
    val options: List<CoverOption> = emptyList(),
    val error: String? = null,
)

data class AppState(
    val stack: List<Level> = listOf(Level(Route.Main)),
    val settings: Settings = Settings(),
    val player: Player = Player(),
    val nowPlayingMode: NowPlayingMode = NowPlayingMode.Progress,
    /** Keyed by song id. */
    val ratings: Map<String, Int> = emptyMap(),
    val sleepRemainingMs: Long? = null,
    val sleepAtTrackEnd: Boolean = false,
    val library: LibraryState = LibraryState(),
    val signal: Signal = Signal(),
    val search: SearchState = SearchState(),
    val downloads: List<DownloadRow> = emptyList(),
    val spotify: SpotifyState = SpotifyState(),
    val covers: CoverState = CoverState(),
    /** The order of the Album Wall, drawn afresh each time it is opened. */
    val wallSeed: Int = 0,
    val receive: ReceiveInfo = ReceiveInfo(),
    val cast: CastInfo = CastInfo(),
    val game: GameInput = GameInput(),
    val eq: EqState = EqState(),
) {
    val level: Level get() = stack.last()
}

sealed interface Event {
    data class Scroll(val steps: Int, val multiplier: Int = 1) : Event
    /** Move the highlight without activating, e.g. after swiping the list. */
    data class Highlight(val index: Int) : Event
    data class Activate(val index: Int) : Event
    /** The centre held down, or the shuffle icon touched. */
    data object ToggleShuffle : Event
    data object Select : Event
    data object Menu : Event
    data object PlayPause : Event
    data object Next : Event
    data object Previous : Event
    data class Seek(val direction: Int) : Event
    data class Open(val route: Route) : Event
    data class PlayerChanged(val player: Player, val shuffle: Boolean, val repeat: RepeatMode) : Event
    data class SleepRemaining(val ms: Long?, val atTrackEnd: Boolean = false) : Event
    data class LibraryStatus(val status: LibraryState) : Event
    /** The index was replaced; highlights may now point past the end. */
    data object LibraryChanged : Event
    data class SignalChanged(val signal: Signal) : Event
    data class SearchChanged(val search: SearchState) : Event
    data class DownloadsChanged(val downloads: List<DownloadRow>) : Event
    data class SpotifyChanged(val spotify: SpotifyState) : Event
    data class ReceiveChanged(val receive: ReceiveInfo) : Event
    data class CoversChanged(val covers: CoverState) : Event
    data class CastChanged(val cast: CastInfo) : Event
    /** The stored settings, whoever changed them. */
    data class EqChanged(val equalizer: Equalizer, val presets: List<EqPreset>) : Event
    /** A band point dragged on the graph. */
    data class EqBand(val index: Int, val band: Band) : Event
    data class RatingsLoaded(val ratings: Map<String, Int>) : Event
}

/** What the wheel has done on a game's screen: running totals, so a game takes the difference since it last looked. */
data class GameInput(val turn: Int = 0, val presses: Int = 0)

internal val Route.isGame get() = this == Route.Rebound || this == Route.Helm
