package dev.flacplayer.ui.screen

import dev.flacplayer.core.library.AlbumKey
import dev.flacplayer.core.library.Library
import dev.flacplayer.core.library.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

private fun song(n: Int, title: String, album: String, artist: String, rate: Int = 44_100) = Song(
    id = "song$n", title = title, artist = artist, album = album, albumArtist = artist, genre = "Indie",
    composer = "", track = n, disc = 0, durationMs = 200_000, bits = if (rate > 48_000) 24 else 16,
    sampleRate = rate, folder = "Music/$artist/$album",
)

class ReducerTest {
    private val first = (0 until 6).map { song(it, "Track $it", "Harbour", "Lanterns") }
    private val others = (6 until 30).map { song(it, "Other $it", "Orchard", "Vela", 96_000) }
    private val library = Library(first + others)
    private val reducer = Reducer({ library }, Random(1))
    private val commands = mutableListOf<Command>()
    private val harbour = Route.Album(AlbumKey("Harbour", "Lanterns"))

    private fun run(vararg events: Event, from: AppState = AppState()) =
        events.fold(from) { state, event -> reducer.reduce(state, event, commands::add) }

    private fun playing(position: Long = 0) = run(
        Event.Open(Route.NowPlaying),
        Event.PlayerChanged(Player(first[0], 0, 6, position, 200_000, true), false, RepeatMode.Off),
    )

    @Test fun drillDownAndBackKeepsTheHighlight() {
        val music = run(Event.Select)
        assertEquals(Route.Music, music.level.route)
        val artists = run(Event.Scroll(1), Event.Select, from = music)
        assertEquals(Route.Artists, artists.level.route)
        assertEquals(Level(Route.Music, 1), run(Event.Menu, from = artists).level)
    }

    @Test fun menuAtTheRootDoesNothing() {
        assertEquals(AppState(), run(Event.Menu))
    }

    @Test fun scrollClampsAndShortListsIgnoreAcceleration() {
        assertEquals(0, run(Event.Scroll(-3)).level.selected)
        assertEquals(1, run(Event.Scroll(1, multiplier = 8)).level.selected)
        assertEquals(6, run(Event.Scroll(99)).level.selected)
        assertEquals(8, run(Event.Open(Route.Songs), Event.Scroll(1, multiplier = 8)).level.selected)
    }

    @Test fun selectingASongAsksForItsListAndShowsNowPlaying() {
        val state = run(Event.Open(harbour), Event.Scroll(2), Event.Select)
        assertEquals(Route.NowPlaying, state.level.route)
        assertEquals(listOf<Command>(Command.Play(first, 2, false)), commands)
    }

    @Test fun shuffleSongsPlaysTheWholeLibraryShuffled() {
        val state = run(Event.Scroll(1), Event.Select)
        val play = commands.single() as Command.Play
        assertEquals(30, play.songs.size)
        assertTrue(play.shuffle && state.settings.shuffle)
    }

    @Test fun playPauseWithNothingQueuedShufflesWithoutLeavingTheMenu() {
        val state = run(Event.PlayPause)
        assertEquals(Route.Main, state.level.route)
        assertTrue(commands.single() is Command.Play)
    }

    @Test fun anEmptyLibraryPlaysNothing() {
        val empty = Reducer({ Library(emptyList()) })
        val state = empty.reduce(empty.reduce(AppState(), Event.PlayPause, commands::add), Event.Activate(1), commands::add)
        assertTrue(commands.isEmpty())
        assertEquals(Route.Main, state.level.route)
    }

    @Test fun centreCyclesNowPlayingModes() {
        var state = playing()
        for (mode in listOf(NowPlayingMode.Scrub, NowPlayingMode.Progress)) {
            state = run(Event.Select, from = state)
            assertEquals(mode, state.nowPlayingMode)
        }
    }

    @Test fun gameScreensTakeTheWheelAndTheCentre() {
        val game = run(Event.Open(Route.Rebound))
        val turned = run(Event.Scroll(3, 2), Event.Select, from = game)
        assertEquals(GameInput(turn = 6, presses = 1), turned.game)
        assertEquals(Route.Rebound, turned.level.route)
        assertTrue(commands.isEmpty())
    }

    @Test fun extrasListsTheGames() {
        val labels = menuFor(Route.Extras, library, AppState()).map { it.label }
        assertTrue("Rebound" in labels && "Helm" in labels)
    }

    @Test fun holdingCentreTogglesShuffle() {
        val on = run(Event.ToggleShuffle, from = playing())
        assertEquals(true, on.settings.shuffle)
        val off = run(Event.ToggleShuffle, from = on)
        assertEquals(false, off.settings.shuffle)
        assertEquals(listOf(Command.SetShuffle(true), Command.SetShuffle(false)), commands)
    }

    @Test fun scrubSeeksAndProgressDoesNot() {
        val scrubbed = run(Event.Select, Event.Scroll(3), from = playing())
        assertEquals(15_000, scrubbed.player.positionMs)
        run(Event.Select, Event.Scroll(3), from = scrubbed)
        assertEquals(listOf(Command.SeekBy(15_000)), commands)
    }

    @Test fun ratedSongsBecomeFavourites() {
        val state = run(Event.RatingsLoaded(mapOf("song3" to 4, "song4" to 2)))
        assertEquals(listOf("Track 3"), menuFor(Route.Playlist("Favourites"), library, state).map { it.label })
        assertEquals(24, menuFor(Route.Playlist("Hi-res"), library, state).size)
    }

    @Test fun highlightIsPulledBackWhenTheListShrinks() {
        var current = library
        val changing = Reducer({ current })
        val far = changing.reduce(changing.reduce(AppState(), Event.Open(Route.Songs)), Event.Scroll(29))
        current = Library(first)
        assertEquals(5, changing.reduce(far, Event.LibraryChanged).level.selected)
    }

    @Test fun repeatAndSleepAreSentToThePlayer() {
        run(Event.Open(Route.Settings), Event.Activate(1), Event.Open(Route.SleepTimer), Event.Activate(2))
        assertEquals(listOf(Command.SetRepeat(RepeatMode.All), Command.Sleep(30)), commands)
    }

    @Test fun pairingIsOfferedOnSignalPathOnlyWhenPossible() {
        val path = run(Event.Open(Route.SignalPath), Event.SignalChanged(Signal(canPair = true)), Event.Select)
        assertEquals(listOf<Command>(Command.PairHeadphones), commands)
        val paired = run(Event.SignalChanged(Signal()), from = path)
        assertEquals(listOf("Developer Options"), menuFor(Route.SignalPath, library, paired).map { it.label })
    }

    @Test fun albumWallFlipsAndOpensAnAlbum() {
        val wall = run(Event.Open(Route.AlbumWall), Event.Scroll(1))
        assertEquals(1, wall.level.selected)
        val opened = run(Event.Select, from = wall)
        assertTrue(opened.level.route is Route.Album)
        // Coming back keeps the order; opening the wall again draws a new one.
        assertEquals(wall.wallSeed, run(Event.Menu, from = opened).wallSeed)
        assertNotEquals(wall.wallSeed, run(Event.Menu, Event.Open(Route.AlbumWall), from = wall).wallSeed)
    }

    @Test fun sleepTimerCanWaitForTheTrackToEnd() {
        val timer = run(Event.Open(Route.SleepTimer), Event.Scroll(99), Event.Select)
        assertEquals(listOf<Command>(Command.Sleep(SLEEP_END_OF_TRACK)), commands)
        assertTrue(timer.sleepAtTrackEnd)
        assertEquals(null, timer.sleepRemainingMs)
    }

    @Test fun aSearchResultStartsADownload() {
        val hits = listOf(SearchHit("a", "Show A", "Band", 5_000_000), SearchHit("b", "Show B", "Band", 1))
        val results = run(Event.Open(Route.SearchResults), Event.SearchChanged(SearchState("band", hits = hits)))
        run(Event.Scroll(1), Event.Select, from = results)
        assertEquals(listOf<Command>(Command.Download("b", "Show B")), commands)
    }

    @Test fun removingADownloadLeavesItsScreen() {
        val row = DownloadRow("x", "Show", "10%")
        val screen = run(Event.DownloadsChanged(listOf(row)), Event.Open(Route.Downloads), Event.Select)
        assertEquals(Route.DownloadItem("x"), screen.level.route)
        assertEquals(Route.Downloads, run(Event.DownloadsChanged(emptyList()), from = screen).level.route)
    }

    @Test fun spotifyListsLoadAndPlayFromTheChosenSong() {
        val route = Route.SpotifyList("playlist:p1", "Mix")
        val rows = listOf(SpotifyRow("A", "x", "spotify:track:a"), SpotifyRow("B", "y", "spotify:track:b"))
        val state = run(
            Event.Open(route),
            Event.SpotifyChanged(SpotifyState(true, true, mapOf(route.key to SpotifyRows(rows = rows)))),
            Event.Scroll(1), Event.Select, Event.PlayPause,
        )
        assertEquals(
            listOf(
                Command.SpotifyPlay(listOf("spotify:track:a", "spotify:track:b"), 1, "spotify:playlist:p1"),
                Command.SpotifyToggle,
            ),
            commands,
        )
        assertEquals(Route.SpotifyNow, state.level.route)
    }

    @Test fun themeMenuStartsOnTheCurrentThemeAndStaysOpen() {
        val menu = run(Event.Open(Route.Themes))
        assertEquals(menu.settings.theme.ordinal, menu.level.selected)
        val picked = run(Event.Scroll(1), Event.Select, from = menu)
        assertEquals(ThemeChoice.entries[menu.level.selected + 1], picked.settings.theme)
        assertEquals(Route.Themes, picked.level.route)
    }

    @Test fun wheelTurnsTheSelectedEqualizerValueAndMenuLetsGo() {
        val open = run(Event.Open(Route.Equalizer))
        val row = menuFor(Route.Equalizer, library, open).indexOfFirst { it.label == "Gain" }
        val editing = run(Event.Activate(row), from = open)
        assertEquals(EqParam.Gain, editing.eq.editing)
        val turned = run(Event.Scroll(2), from = editing)
        assertEquals(1f, turned.eq.equalizer.bands[0].gainDb)
        assertEquals(row, turned.level.selected)
        assertEquals(Command.ApplyEqualizer(turned.eq.equalizer), commands.last())
        val let = run(Event.Menu, from = turned)
        assertEquals(null, let.eq.editing)
        assertEquals(Route.Equalizer, let.level.route)
        assertEquals(row + 1, run(Event.Scroll(1), from = let).level.selected)
    }

    @Test fun foldersDrillDownToSongs() {
        run(Event.Open(Route.Folders), Event.Select, Event.Select, Event.Select, Event.Select)
        val play = commands.single() as Command.Play
        assertEquals(first, play.songs)
    }
}
