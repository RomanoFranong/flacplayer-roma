package dev.flacplayer.ui.screen

import dev.flacplayer.core.library.Library
import dev.flacplayer.core.library.Song
import dev.flacplayer.core.signalpath.Verdict
import java.util.WeakHashMap
import kotlin.random.Random

fun titleFor(route: Route): String = when (route) {
    Route.Main -> "Library"
    Route.Music -> "Music"
    Route.Playlists -> "Playlists"
    is Route.Playlist -> route.name
    Route.Artists -> "Artists"
    is Route.Artist -> route.name
    Route.Albums -> "Albums"
    is Route.Album -> route.key.name
    Route.Songs -> "Songs"
    Route.Genres -> "Genres"
    is Route.Genre -> route.name
    Route.Composers -> "Composers"
    is Route.Composer -> route.name
    Route.Folders -> "Folders"
    is Route.Folder -> route.path.substringAfterLast('/')
    Route.AlbumWall -> "Album Wall"
    Route.NowPlaying -> "Now Playing"
    Route.Rebound -> "Rebound"
    Route.Helm -> "Helm"
    Route.Settings -> "Settings"
    Route.Extras -> "Extras"
    Route.GetMusic -> "Get Music"
    Route.SearchResults -> "Search Results"
    Route.Downloads -> "Downloads"
    is Route.DownloadItem -> "Download"
    Route.Spotify -> "Spotify"
    Route.Themes -> "Theme"
    Route.MissingCovers -> "Missing Covers"
    Route.Equalizer -> "Equalizer"
    Route.Cast -> "Cast to TV"
    is Route.CoverPicker -> "Choose Cover"
    Route.Receive -> "Connect to PC"
    Route.SpotifyNow -> "On Spotify"
    is Route.SpotifyList -> route.title
    Route.Clock -> "Clock"
    Route.SleepTimer -> "Sleep Timer"
    Route.SignalPath -> "Signal Path"
    Route.About -> "About"
    Route.LibraryFolders -> "Library Folders"
}

private fun open(label: String, route: Route) = MenuItem(label, MenuAction.Open(route))
private fun songRows(list: List<Song>) = list.mapIndexed { i, s -> MenuItem(s.title, MenuAction.Play(list, i)) }
private fun albumRows(library: Library, match: (Song) -> Boolean) =
    library.albumsWhere(match).map { open(it.name, Route.Album(it)) }

/**
 * Lists that depend only on the library, built once per index so that scrolling a large one stays
 * cheap. Main thread only.
 */
private val cache = WeakHashMap<Library, HashMap<Route, List<MenuItem>>>()

/** The last wall built, so flipping through it does not shuffle the library again at every step. */
private var wall: Triple<Library, Int, List<MenuItem>>? = null

private fun wallRows(library: Library, seed: Int): List<MenuItem> {
    wall?.let { (of, with, rows) -> if (of === library && with == seed) return rows }
    return library.albums.filter { it.name != UNKNOWN_ALBUM }.shuffled(Random(seed))
        .map { MenuItem(it.name, MenuAction.Open(Route.Album(it)), detail = it.artist) }
        .also { wall = Triple(library, seed, it) }
}

/** The rows of a route; empty for the screens that are not lists. */
fun menuFor(route: Route, library: Library, state: AppState): List<MenuItem> {
    fun onOff(on: Boolean) = if (on) "On" else "Off"
    fun setting(label: String, key: SettingKey, value: String) = MenuItem(label, MenuAction.Toggle(key), value)
    fun run(label: String, command: Command, value: String? = null) = MenuItem(label, MenuAction.Run(command), value)

    val s = state.settings
    val access = if (state.library.hasAccess) emptyList() else listOf(run("Allow Music Access", Command.GrantAccess))
    return when (route) {
        Route.Main -> listOf(
            open("Music", Route.Music),
            MenuItem("Shuffle Songs", MenuAction.ShuffleAll),
            open("Now Playing", Route.NowPlaying),
            open("Get Music", Route.GetMusic),
            open("Spotify", Route.Spotify),
            open("Settings", Route.Settings),
            open("Extras", Route.Extras),
        )
        Route.Music ->
            if (library.songs.isEmpty()) {
                val note = if (state.library.scanning) "Scanning…" else "No music found"
                access + run("Add Folder", Command.AddFolder) + MenuItem(note, MenuAction.None)
            } else {
                listOf(
                    open("Playlists", Route.Playlists),
                    open("Artists", Route.Artists),
                    open("Albums", Route.Albums),
                    open("Songs", Route.Songs),
                    open("Genres", Route.Genres),
                    open("Composers", Route.Composers),
                    open("Folders", Route.Folders),
                    open("Album Wall", Route.AlbumWall),
                    open("Missing Covers", Route.MissingCovers),
                )
            }
        // Smart lists for now; .m3u playlists are milestone 4.
        Route.Playlists -> listOf("Favourites", "Hi-res").map { open(it, Route.Playlist(it)) }
        is Route.Playlist -> songRows(
            library.songsByTitle.filter {
                if (route.name == "Hi-res") it.sampleRate > 48_000 || it.bits > 16
                else (state.ratings[it.id] ?: 0) >= 4
            },
        )
        Route.Settings -> access + listOf(
            setting("Shuffle", SettingKey.Shuffle, onOff(s.shuffle)),
            setting("Repeat", SettingKey.Repeat, s.repeat.label),
            setting("ReplayGain", SettingKey.ReplayGain, s.replayGain.label),
            open("Equalizer", Route.Equalizer),
            open("Cast to TV", Route.Cast),
            setting("Click Sound", SettingKey.ClickSound, onOff(s.clickSound)),
            setting("Haptics", SettingKey.Haptics, onOff(s.haptics)),
            setting("Volume Keys Scroll", SettingKey.VolumeKeys, onOff(s.volumeKeysScroll)),
            MenuItem("Theme", MenuAction.Open(Route.Themes), s.theme.label),
            run("Add Folder", Command.AddFolder),
            open("Library Folders", Route.LibraryFolders),
            run(
                "Rescan",
                Command.Rescan,
                if (state.library.scanning) "${state.library.scanned}/${state.library.scanTotal}"
                else "${library.songs.size} songs",
            ),
            open("Signal Path", Route.SignalPath),
            open("About", Route.About),
        )
        Route.LibraryFolders -> state.library.folders
            .map { run(it.name, Command.RemoveFolder(it.uri), "Remove") }
            .ifEmpty { listOf(run("Add Folder", Command.AddFolder)) }
        Route.Extras -> listOf(
            open("Clock", Route.Clock),
            open("Sleep Timer", Route.SleepTimer),
            open("Rebound", Route.Rebound),
            open("Helm", Route.Helm),
        )
        Route.SleepTimer -> listOf(0, 15, 30, 60, 90, SLEEP_END_OF_TRACK).map { minutes ->
            val left = state.sleepRemainingMs
            MenuItem(
                when (minutes) {
                    0 -> "Off"
                    SLEEP_END_OF_TRACK -> "End of Track"
                    else -> "$minutes minutes"
                },
                MenuAction.Sleep(minutes),
                when {
                    minutes == 0 && left != null -> "${formatTime(left)} left"
                    minutes == 0 && state.sleepAtTrackEnd -> "after this track"
                    else -> null
                },
            )
        }
        Route.GetMusic -> listOf(
            run("Search Internet Archive", Command.AskSearch),
            run("Add Magnet Link", Command.AskMagnet),
            run("Open Torrent File", Command.OpenTorrentFile),
            open("Connect to PC", Route.Receive),
            open("Downloads", Route.Downloads),
            MenuItem(
                "Wi-Fi Only",
                MenuAction.Toggle(SettingKey.WifiOnly),
                if (state.settings.wifiOnlyDownloads) "On" else "Off",
            ),
        )
        Route.Receive -> with(state.receive) {
            fun note(label: String, value: String? = null, detail: String? = null) =
                MenuItem(label, MenuAction.None, value, detail = detail)
            if (!running) {
                listOf(note("Not listening", detail = error ?: "Local network access is needed"))
            } else {
                listOfNotNull(
                    note("Code", code),
                    note("Address", detail = address.ifEmpty { "Connect to Wi-Fi" }),
                    note("Received", "$saved"),
                    if (skipped > 0) note("Already here", "$skipped") else null,
                    current?.let { note("Receiving", detail = it) },
                    error?.let { note("Problem", detail = it) },
                    note("Open Album Drop on your computer", detail = "Stay on this screen while connected"),
                )
            }
        }
        Route.SearchResults -> with(state.search) {
            when {
                searching -> listOf(MenuItem("Searching…", MenuAction.None))
                error != null -> listOf(MenuItem("Search failed", MenuAction.None, detail = error))
                hits.isEmpty() -> listOf(MenuItem("Nothing found", MenuAction.None, detail = query))
                else -> hits.map { hit ->
                    val size = "${(hit.sizeBytes / 1_000_000).coerceAtLeast(1)} MB"
                    MenuItem(
                        hit.title,
                        MenuAction.Run(Command.Download(hit.id, hit.title)),
                        detail = listOf(hit.creator, size).filter { it.isNotEmpty() }.joinToString(" · "),
                    )
                }
            }
        }
        Route.Downloads -> state.downloads
            .map { MenuItem(it.name, MenuAction.Open(Route.DownloadItem(it.id)), detail = it.detail) }
            .ifEmpty { listOf(MenuItem("No downloads", MenuAction.None)) }
        is Route.DownloadItem -> state.downloads.firstOrNull { it.id == route.id }?.let { download ->
            buildList {
                add(MenuItem(download.name, MenuAction.None, detail = download.detail))
                if (!download.finished) {
                    add(
                        if (download.paused) run("Resume", Command.ResumeDownload(download.id))
                        else run("Pause", Command.PauseDownload(download.id)),
                    )
                }
                add(run(if (download.finished) "Clear from List" else "Cancel Download", Command.RemoveDownload(download.id)))
            }
        }.orEmpty()
        Route.Spotify -> with(state.spotify) {
            val problem = listOfNotNull(message?.let { MenuItem("Spotify", MenuAction.None, detail = it) })
            when {
                !hasClientId -> problem + listOf(
                    run("Setup Steps", Command.SpotifyHelp),
                    run("Enter Client ID", Command.SpotifyClientId),
                )
                !signedIn -> problem + listOf(
                    run("Sign In", Command.SpotifySignIn),
                    run("Setup Steps", Command.SpotifyHelp),
                    run("Change Client ID", Command.SpotifyClientId),
                )
                else -> listOf(
                    open("On Spotify Now", Route.SpotifyNow),
                    open("Liked Songs", Route.SpotifyList("liked", "Liked Songs")),
                    open("Playlists", Route.SpotifyList("playlists", "Playlists")),
                    open("Albums", Route.SpotifyList("albums", "Albums")),
                    run("Search", Command.SpotifySearch),
                    run("Open Spotify App", Command.SpotifyOpenApp),
                    run("Sign Out", Command.SpotifySignOut),
                ) + problem
            }
        }
        Route.SpotifyNow -> with(state.spotify) {
            val track = now
            listOf(
                if (track == null) MenuItem("Nothing playing", MenuAction.None, detail = message)
                else MenuItem(
                    track.title,
                    MenuAction.None,
                    detail = message ?: listOf(track.artist, track.device).filter { it.isNotEmpty() }.joinToString(" · "),
                ),
                run(if (track?.playing == true) "Pause" else "Play", Command.SpotifyToggle),
                run("Next", Command.SpotifyNext),
                run("Previous", Command.SpotifyPrevious),
                run("Open Spotify App", Command.SpotifyOpenApp),
            )
        }
        is Route.SpotifyList -> {
            val list = state.spotify.lists[route.key] ?: SpotifyRows(loading = true)
            // A playlist or album plays on from the chosen song.
            val context = route.key.split(':').takeIf { it[0] == "playlist" || it[0] == "album" }
                ?.let { "spotify:${it[0]}:${it[1]}" }
            val songs = list.rows.filter { it.opens == null }.map { it.uri }
            val problem = listOfNotNull(state.spotify.message?.let { MenuItem("Spotify", MenuAction.None, detail = it) })
            when {
                list.loading -> listOf(MenuItem("Loading…", MenuAction.None))
                list.error != null -> listOf(MenuItem("Could not load", MenuAction.None, detail = list.error))
                list.rows.isEmpty() -> listOf(MenuItem("Nothing here", MenuAction.None))
                else -> list.rows.map { row ->
                    MenuItem(
                        row.title,
                        if (row.opens != null) MenuAction.Open(Route.SpotifyList(row.opens, row.title))
                        else MenuAction.Run(Command.SpotifyPlay(songs, songs.indexOf(row.uri), context)),
                        detail = row.detail,
                    )
                } + problem
            }
        }
        Route.Themes -> ThemeChoice.entries.map {
            MenuItem(it.label, MenuAction.SetTheme(it), if (it == s.theme) "✓" else null)
        }
        Route.Cast -> with(state.cast) {
            buildList {
                error?.let { add(MenuItem("Cast", MenuAction.None, detail = it)) }
                if (target != null) {
                    add(MenuItem(target, MenuAction.None, detail = if (connected) "Playing through this TV" else "Connecting…"))
                    if (connected) {
                        add(run("Volume Up", Command.CastVolume(1), "$volumePercent%"))
                        add(run("Volume Down", Command.CastVolume(-1)))
                    }
                    add(run("Stop Casting", Command.CastStop))
                } else {
                    devices.forEachIndexed { i, (name, model) ->
                        add(MenuItem(name, MenuAction.Run(Command.CastTo(i)), detail = model.ifEmpty { null }))
                    }
                    if (devices.isEmpty()) {
                        add(MenuItem(if (searching) "Looking for TVs…" else "Not searching", MenuAction.None,
                            detail = "Phone and TV on the same Wi-Fi"))
                    }
                    add(run("Enter Address", Command.CastAddress))
                }
            }
        }
        Route.SignalPath -> buildList {
            state.signal.steps.forEach { step ->
                val mark = when (step.verdict) {
                    Verdict.Lossless -> "✓ lossless"
                    Verdict.Resampled -> "⚠ resampled"
                    Verdict.Reduced -> "⚠ fewer bits"
                    Verdict.Lossy -> "⚠ lossy"
                    Verdict.Changed -> "⚠ equalized"
                    Verdict.Unknown -> "? unknown"
                    null -> null
                }
                add(MenuItem(step.name, MenuAction.None, mark, step.detail))
            }
            if (state.signal.canPair) add(run("Show Bluetooth Codec", Command.PairHeadphones))
            add(run("Developer Options", Command.DeveloperOptions))
        }
        // The same albums, shuffled, drawn as a crate of sleeves.
        Route.AlbumWall -> wallRows(library, state.wallSeed)
        Route.Equalizer -> eqRows(state.eq)
        Route.NowPlaying, Route.Clock, Route.About, Route.Rebound, Route.Helm -> emptyList()
        Route.MissingCovers -> state.covers.missing.let { missing ->
            when {
                missing == null -> listOf(MenuItem("Checking…", MenuAction.None))
                missing.isEmpty() -> listOf(MenuItem("Every album has a cover", MenuAction.None))
                else -> missing.map { MenuItem(it.name, MenuAction.Open(Route.CoverPicker(it)), detail = it.artist) }
            }
        }
        is Route.CoverPicker -> with(state.covers) {
            when {
                loading -> listOf(MenuItem("Searching…", MenuAction.None, detail = route.key.name))
                saving -> listOf(MenuItem("Saving…", MenuAction.None))
                error != null -> listOf(MenuItem("Could not get covers", MenuAction.None, detail = error))
                options.isEmpty() -> listOf(MenuItem("No covers found", MenuAction.None, detail = route.key.name))
                else -> options.mapIndexed { i, option ->
                    MenuItem(option.title, MenuAction.Run(Command.ChooseCover(route.key, i)), detail = option.detail)
                }
            }
        }
        is Route.Album -> {
            val songs = cache.getOrPut(library) { HashMap() }.getOrPut(route) { libraryRows(route, library) }
            val all = library.albumSongs(route.key)
            val chosen = all.any { it.customArt != null }
            val pictured = all.any { it.hasEmbeddedArt || it.folderArtUri != null }
            // Last, so the songs keep their places.
            if (route.key.name == "Unknown Album" || all.isEmpty() || pictured && !chosen) songs
            else songs + MenuItem(if (chosen) "Change Cover" else "Choose Cover", MenuAction.Open(Route.CoverPicker(route.key)))
        }
        else -> cache.getOrPut(library) { HashMap() }.getOrPut(route) { libraryRows(route, library) }
    }
}

private fun libraryRows(route: Route, library: Library): List<MenuItem> = when (route) {
    Route.Artists -> library.artists.map { open(it, Route.Artist(it)) }
    is Route.Artist -> albumRows(library) { it.artist == route.name }
    Route.Albums -> library.albums.map { open(it.name, Route.Album(it)) }
    is Route.Album -> songRows(library.albumSongs(route.key))
    Route.Songs -> songRows(library.songsByTitle)
    Route.Genres -> library.genres.map { open(it, Route.Genre(it)) }
    is Route.Genre -> albumRows(library) { it.genre == route.name }
    Route.Composers -> library.composers.map { open(it, Route.Composer(it)) }
    is Route.Composer -> albumRows(library) { it.composer == route.name }
    Route.Folders -> folderRows("", library)
    is Route.Folder -> folderRows(route.path + "/", library)
    else -> emptyList()
}

private fun folderRows(prefix: String, library: Library): List<MenuItem> {
    val children = library.folders
        .filter { it.startsWith(prefix) }
        .map { it.removePrefix(prefix).substringBefore('/') }
        .filter { it.isNotEmpty() }
        .distinct()
        .map { MenuItem(it, MenuAction.Open(Route.Folder(prefix + it))) }
    val here = library.songs.filter { it.folder == prefix.removeSuffix("/") }.sortedWith(compareBy({ it.disc }, { it.track }, { it.title }))
    return children + here.mapIndexed { i, s -> MenuItem(s.title, MenuAction.Play(here, i)) }
}

fun formatTime(ms: Long): String {
    val seconds = ms / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
