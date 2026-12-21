package dev.flacplayer.app

import android.app.Application
import android.content.Context
import kotlin.math.roundToInt
import dev.flacplayer.ui.screen.CastInfo
import dev.flacplayer.core.signalpath.kiloHertz
import dev.flacplayer.core.signalpath.Verdict
import dev.flacplayer.core.signalpath.Step
import dev.flacplayer.core.signalpath.parsePreset
import dev.flacplayer.core.signalpath.Equalizer
import dev.flacplayer.core.signalpath.EqPreset
import dev.flacplayer.core.playback.EqualizerStore
import dev.flacplayer.core.playback.cast.Casting
import dev.flacplayer.core.playback.cast.CastPhase
import dev.flacplayer.core.playback.cast.CastDevice
import dev.flacplayer.ui.screen.OutputIcon
import dev.flacplayer.ui.screen.OutputDevice
import dev.flacplayer.core.signalpath.OutputKind
import dev.flacplayer.core.signalpath.Output
import dev.flacplayer.ui.screen.CoverState
import dev.flacplayer.ui.screen.CoverOption
import dev.flacplayer.core.library.FoundCover
import dev.flacplayer.core.library.CoverSearch
import dev.flacplayer.core.library.AlbumKey
import android.widget.Toast
import kotlinx.coroutines.CompletableDeferred
import android.os.Build
import android.content.pm.PackageManager
import android.Manifest
import dev.flacplayer.ui.screen.ReceiveInfo
import dev.flacplayer.core.transfer.Receiver
import dev.flacplayer.core.spotify.Spotify
import dev.flacplayer.core.spotify.SpotifyAuth
import dev.flacplayer.core.spotify.SpotifyException
import dev.flacplayer.ui.screen.SpotifyRow
import dev.flacplayer.ui.screen.SpotifyRows
import dev.flacplayer.ui.screen.SpotifyState
import dev.flacplayer.ui.screen.SpotifyTrack
import dev.flacplayer.core.torrent.Archive
import dev.flacplayer.core.torrent.Download
import dev.flacplayer.core.torrent.DownloadState
import dev.flacplayer.core.torrent.Torrents
import dev.flacplayer.core.torrent.isMagnet
import dev.flacplayer.core.torrent.isTorrent
import dev.flacplayer.core.torrent.readLimited
import dev.flacplayer.ui.screen.DownloadRow
import dev.flacplayer.ui.screen.SearchHit
import dev.flacplayer.ui.screen.SearchState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import android.content.IntentSender
import dev.flacplayer.core.playback.TrackFormat
import dev.flacplayer.core.signalpath.OutputMonitor
import dev.flacplayer.core.signalpath.Pcm
import dev.flacplayer.core.signalpath.signalPath
import dev.flacplayer.ui.screen.Signal
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import android.media.AudioManager
import android.net.Uri
import dev.flacplayer.core.library.LibraryRepository
import dev.flacplayer.core.playback.PlaybackConnection
import dev.flacplayer.core.playback.Repeat
import dev.flacplayer.core.playback.SleepTimer
import dev.flacplayer.ui.screen.Command
import dev.flacplayer.ui.screen.LibraryState
import dev.flacplayer.ui.screen.Player
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.flacplayer.ui.screen.AppState
import dev.flacplayer.ui.screen.Event
import dev.flacplayer.ui.screen.NowPlayingMode
import dev.flacplayer.ui.screen.Reducer
import dev.flacplayer.ui.screen.RepeatMode
import dev.flacplayer.ui.screen.ReplayGain
import dev.flacplayer.ui.screen.Route
import dev.flacplayer.ui.screen.Settings
import dev.flacplayer.ui.screen.ThemeChoice
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

private const val PROGRESS_MS = 1_000L
private const val CAST_VOLUME_STEP = 0.05f

/** Things that need an activity. */
enum class UiRequest {
    GrantAccess, AddFolder, PairHeadphones, DeveloperOptions, Search, Magnet, TorrentFile, Notifications, BadTorrent, LocalNetwork,
    SpotifyHelp, SpotifyClientId, SpotifySignIn, SpotifySearch, SpotifyOpenApp, DeleteSongs, CastAddress, SavePreset, PastePreset, CopyPreset
}

class PlayerViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = LibraryRepository.get(app)
    private val connection = PlaybackConnection(app)
    private val torrents = Torrents.get(app)
    private val spotify = Spotify(app)
    private val receiver = Receiver(
        app,
        MacLibrary(app, { repository.library.value.songs }, ::confirmDelete) { repository.rescan() },
    )
    /** Android's question about deleting, while the computer waits for the answer. */
    var pendingDelete: IntentSender? = null
        private set
    private var deleteAnswer: CompletableDeferred<Boolean>? = null
    private val deleting = MutableStateFlow(false)
    private val foreground = MutableStateFlow(false)
    private val localNetwork = MutableStateFlow(false)
    private var searching: Job? = null
    private val monitor = OutputMonitor(app)
    val library = repository.library
    private val reducer = Reducer({ library.value })
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val audio = app.getSystemService(AudioManager::class.java)

    private val _state = MutableStateFlow(AppState(settings = load()))
    val state = _state.asStateFlow()

    private val requests = Channel<UiRequest>(Channel.BUFFERED)
    val uiRequests = requests.receiveAsFlow()

    init {
        EqualizerStore.load(app)
        viewModelScope.launch {
            combine(EqualizerStore.current, EqualizerStore.presets) { current, saved -> Event.EqChanged(current, saved) }
                .collect(::dispatch)
        }
        castWhileOnItsScreen()
        // A fresh player takes the saved shuffle and repeat; one that is already playing is the truth.
        val saved = _state.value.settings
        connection.applyDefaults(saved.shuffle, saved.repeat.toPlayer())

        viewModelScope.launch {
            combine(connection.state.filterNotNull(), library) { snapshot, index -> snapshot to index }
                .collect { (snapshot, index) ->
                    val player = Player(
                        current = snapshot.songId?.let(index::song),
                        index = snapshot.position,
                        count = snapshot.count,
                        positionMs = snapshot.positionMs,
                        durationMs = snapshot.durationMs,
                        playing = snapshot.playing,
                    )
                    dispatch(Event.PlayerChanged(player, snapshot.shuffle, snapshot.repeat.toUi()))
                }
        }
        viewModelScope.launch { library.collect { dispatch(Event.LibraryChanged) } }
        torrents.wifiOnly = _state.value.settings.wifiOnlyDownloads
        torrents.restore()
        viewModelScope.launch {
            var saved: Set<String>? = null
            torrents.downloads.collect { list ->
                // Newly saved music should show up in the menus.
                val done = list.filter { it.state == DownloadState.Done }.map { it.id }.toSet()
                if (saved?.let { done.minus(it).isNotEmpty() } == true) repository.rescan()
                saved = done
                dispatch(Event.DownloadsChanged(list.map { it.toRow() }))
            }
        }
        viewModelScope.launch {
            // Only what the path depends on, so the progress clock does not rebuild it.
            val song = _state.map { it.player.current }.distinctUntilChanged()
            val equalized = EqualizerStore.current.map { it.changesSound }.distinctUntilChanged()
            val tv = Casting.state.map { it.target?.name?.takeIf { _ -> it.phase == CastPhase.Casting } }
                .distinctUntilChanged()
            combine(song, TrackFormat.current, monitor.output, equalized, tv) { current, track, output, eq, onTv ->
                val source = current?.let { Pcm(it.sampleRate, it.bits) }
                val pcm = track?.let { Pcm(it.sampleRate, it.bits, it.float) }
                if (onTv != null) castSignal(source, onTv)
                else Signal(signalPath(source, pcm, output, eq), output.canPair, output.codec?.name, output.toDevice())
            }.collect { dispatch(Event.SignalChanged(it)) }
        }
        viewModelScope.launch {
            combine(repository.status, repository.folders) { status, folders -> status to folders }
                .collect { publishStatus() }
        }
        viewModelScope.launch { dispatch(Event.RatingsLoaded(repository.ratings())) }
        receiveWhileOnItsScreen()
        publishSpotify(SpotifyState())
        // Nothing here matters unless it can be seen, so it stops with the app in the background.
        viewModelScope.launch {
            foreground.collectLatest { front ->
                if (!front) return@collectLatest
                connection.refresh()
                monitor.refresh()
                var ticks = 0
                var spotifyTicks = 0
                while (true) {
                    delay(PROGRESS_MS)
                    if (_state.value.player.playing) connection.refresh()
                    // Routing and codec changes are not all announced, so look again while they are on screen.
                    val route = _state.value.level.route
                    // Each look is several calls into the system, so not on every tick.
                    if ((route == Route.SignalPath && ++ticks % 2 == 0) || (route == Route.NowPlaying && ++ticks % 3 == 0)) {
                        monitor.refresh()
                    }
                    // Spotify is elsewhere, so ask it now and then while its screen is up.
                    if (route == Route.SpotifyNow && spotify.signedIn && ++spotifyTicks % 5 == 0) refreshSpotify()
                    val left = SleepTimer.remainingMs()
                    val atTrackEnd = SleepTimer.atTrackEnd.value
                    if (left != _state.value.sleepRemainingMs || atTrackEnd != _state.value.sleepAtTrackEnd) {
                        dispatch(Event.SleepRemaining(left, atTrackEnd))
                    }
                }
            }
        }
    }

    fun dispatch(event: Event) {
        val before = _state.value
        if (event is Event.Scroll && before.level.route == Route.NowPlaying &&
            before.nowPlayingMode == NowPlayingMode.Progress
        ) {
            changeVolume(event.steps)
            return
        }
        val commands = ArrayList<Command>()
        _state.value = reducer.reduce(before, event, commands::add)
        val after = _state.value.settings
        if (after != before.settings) save(after)
        commands.forEach(::perform)
    }

    private fun perform(command: Command) {
        when (command) {
            is Command.Play -> connection.play(command.songs, command.index, command.shuffle)
            Command.TogglePlay -> connection.togglePlay()
            Command.Next -> connection.next()
            Command.Previous -> connection.previous()
            is Command.SeekBy -> connection.seekBy(command.deltaMs)
            is Command.SetShuffle -> connection.setShuffle(command.on)
            is Command.SetRepeat -> connection.setRepeat(command.mode.toPlayer())
            is Command.Sleep -> SleepTimer.set(command.minutes)
            is Command.Rate -> repository.rate(command.songId, command.stars)
            Command.GrantAccess -> requests.trySend(UiRequest.GrantAccess)
            Command.AddFolder -> requests.trySend(UiRequest.AddFolder)
            is Command.RemoveFolder -> repository.removeFolder(command.uri)
            Command.Rescan -> repository.rescan()
            Command.PairHeadphones -> requests.trySend(UiRequest.PairHeadphones)
            is Command.ApplyEqualizer -> EqualizerStore.set(getApplication(), command.equalizer)
            Command.SavePreset -> requests.trySend(UiRequest.SavePreset)
            is Command.DeletePreset -> EqualizerStore.delete(getApplication(), command.name)
            Command.PastePreset -> requests.trySend(UiRequest.PastePreset)
            Command.CopyPreset -> requests.trySend(UiRequest.CopyPreset)
            is Command.CastTo -> Casting.state.value.devices.getOrNull(command.index)?.let(Casting::connect)
            Command.CastStop -> Casting.disconnect()
            Command.CastAddress -> requests.trySend(UiRequest.CastAddress)
            is Command.CastVolume -> Casting.changeVolume(command.steps * CAST_VOLUME_STEP)
            Command.DeveloperOptions -> requests.trySend(UiRequest.DeveloperOptions)
            Command.AskSearch -> requests.trySend(UiRequest.Search)
            Command.AskMagnet -> requests.trySend(UiRequest.Magnet)
            Command.OpenTorrentFile -> requests.trySend(UiRequest.TorrentFile)
            is Command.Download -> download(command.id, command.title)
            Command.FindMissingCovers -> findMissingCovers()
            is Command.SearchCovers -> searchCovers(command.key)
            is Command.ChooseCover -> chooseCover(command.key, command.index)
            Command.SpotifyHelp -> requests.trySend(UiRequest.SpotifyHelp)
            Command.SpotifyClientId -> requests.trySend(UiRequest.SpotifyClientId)
            Command.SpotifySignIn -> requests.trySend(UiRequest.SpotifySignIn)
            Command.SpotifySearch -> requests.trySend(UiRequest.SpotifySearch)
            Command.SpotifyOpenApp -> requests.trySend(UiRequest.SpotifyOpenApp)
            Command.SpotifySignOut -> {
                spotify.signOut()
                publishSpotify(SpotifyState())
            }
            is Command.SpotifyLoad -> command.key?.let(::loadSpotify) ?: refreshSpotify()
            is Command.SpotifyPlay -> spotifyControl { it.play(command.uris, command.index, command.context) }
            Command.SpotifyToggle -> spotifyControl { it.toggle() }
            Command.SpotifyNext -> spotifyControl { it.next() }
            Command.SpotifyPrevious -> spotifyControl { it.previous() }
            is Command.PauseDownload -> torrents.pause(command.id)
            is Command.ResumeDownload -> torrents.resume(command.id)
            is Command.RemoveDownload -> torrents.remove(command.id)
        }
    }

    val audioPermission get() = repository.permission
    val hasAudioPermission get() = repository.hasAudioPermission

    /** Picks up changes made while the app was away, including a permission change. */
    fun refreshLibrary() {
        publishStatus()
        repository.rescan()
    }

    fun addFolder(tree: Uri) = repository.addFolder(tree)

    fun search(query: String) {
        if (query.none { it.isLetterOrDigit() }) return
        dispatch(Event.Open(Route.SearchResults))
        dispatch(Event.SearchChanged(SearchState(query, searching = true)))
        searching?.cancel()
        searching = viewModelScope.launch {
            val result = try {
                val items = withContext(Dispatchers.IO) { Archive.search(query) }
                SearchState(query, hits = items.map { SearchHit(it.id, it.title, it.creator, it.sizeBytes) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SearchState(query, error = e.message ?: "No connection")
            }
            // A blocking request outlives cancellation, so check before showing it.
            ensureActive()
            dispatch(Event.SearchChanged(result))
        }
    }

    private fun download(id: String, title: String) {
        showDownloads()
        torrents.addArchiveItem(id, title)
    }

    // --- Spotify ---

    private fun publishSpotify(state: SpotifyState) = dispatch(
        Event.SpotifyChanged(state.copy(hasClientId = spotify.clientId.isNotEmpty(), signedIn = spotify.signedIn)),
    )

    private fun updateSpotify(change: (SpotifyState) -> SpotifyState) = publishSpotify(change(_state.value.spotify))

    /** Runs [work] off the main thread; a failure becomes the message shown in the menus. */
    private fun <T> spotifyCall(work: (Spotify) -> T, failed: (String) -> Unit, done: (T) -> Unit) {
        viewModelScope.launch {
            val result = try {
                Result.success(withContext(Dispatchers.IO) { work(spotify) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            result.fold(done) { failed((it as? SpotifyException)?.message ?: it.message ?: "No connection") }
        }
    }

    private fun loadSpotify(key: String) {
        updateSpotify { it.copy(message = null, lists = it.lists + (key to SpotifyRows(loading = true))) }
        spotifyCall(
            work = { it.list(key).map { e -> SpotifyRow(e.title, e.detail, e.uri, e.opens) } },
            failed = { why -> updateSpotify { it.copy(lists = it.lists + (key to SpotifyRows(error = why))) } },
            done = { rows -> updateSpotify { it.copy(lists = it.lists + (key to SpotifyRows(rows = rows))) } },
        )
    }

    private fun refreshSpotify() = spotifyCall(
        work = { it.playback() },
        failed = { why -> updateSpotify { it.copy(message = why) } },
        done = { now ->
            updateSpotify { it.copy(message = null, now = now?.run { SpotifyTrack(title, artist, device, playing) }) }
        },
    )

    private fun spotifyControl(action: (Spotify) -> Unit) {
        // Spotify takes a moment to report what it was just told to do.
        spotifyCall(
            work = {
                action(it)
                Thread.sleep(500)
                it.playback()
            },
            failed = { why -> updateSpotify { it.copy(message = why) } },
            done = { now ->
                updateSpotify { it.copy(message = null, now = now?.run { SpotifyTrack(title, artist, device, playing) }) }
            },
        )
    }

    fun spotifyClientId(text: String): Boolean {
        val id = text.trim()
        if (!SpotifyAuth.isClientId(id)) return false
        spotify.setClientId(id)
        publishSpotify(SpotifyState())
        return true
    }

    fun spotifySignInPage(): String = spotify.beginSignIn()

    fun spotifyCallback(callback: String) {
        if (_state.value.level.route != Route.Spotify) dispatch(Event.Open(Route.Spotify))
        updateSpotify { it.copy(message = "Signing in…") }
        spotifyCall(
            work = { it.finishSignIn(callback) },
            failed = { why -> updateSpotify { it.copy(message = why) } },
            done = { publishSpotify(SpotifyState()) },
        )
    }

    fun spotifySearch(query: String) {
        val words = query.trim()
        if (words.isEmpty()) return
        dispatch(Event.Open(Route.SpotifyList("search:$words", "Results")))
        loadSpotify("search:$words")
    }

    // --- Album covers ---

    private var coverJob: Job? = null
    private var foundCovers: List<FoundCover> = emptyList()

    private fun updateCovers(change: (CoverState) -> CoverState) =
        dispatch(Event.CoversChanged(change(_state.value.covers)))

    private fun findMissingCovers() {
        updateCovers { it.copy(missing = null) }
        viewModelScope.launch {
            val missing = repository.missingCovers()
            updateCovers { it.copy(missing = missing) }
        }
    }

    private fun searchCovers(key: AlbumKey) {
        coverJob?.cancel()
        foundCovers = emptyList()
        updateCovers { CoverState(missing = it.missing, loading = true) }
        coverJob = viewModelScope.launch {
            try {
                foundCovers = CoverSearch.search(key.name, key.artist)
                val options = foundCovers.map {
                    CoverOption(it.title, "${it.artist} · ${it.source}", it.thumbnail)
                }
                updateCovers { it.copy(loading = false, options = options) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateCovers { it.copy(loading = false, error = e.message) }
            }
        }
    }

    private fun chooseCover(key: AlbumKey, index: Int) {
        val cover = foundCovers.getOrNull(index) ?: return
        coverJob?.cancel()
        // Not cancelled by opening another album's picker.
        viewModelScope.launch {
            try {
                val picture = CoverSearch.download(cover)
                withContext(Dispatchers.IO) { repository.setCover(key, picture) }
                updateCovers { it.copy(missing = it.missing?.minus(key)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(getApplication(), "Could not save the cover", Toast.LENGTH_LONG).show()
            }
        }
    }

    // --- Connect to PC ---

    /** The phone only listens while the Receive screen is in front. */
    private fun receiveWhileOnItsScreen() {
        val onScreen = _state.map { it.level.route == Route.Receive }.distinctUntilChanged()
        viewModelScope.launch {
            onScreen.collect { if (it && !hasLocalNetwork()) requests.trySend(UiRequest.LocalNetwork) }
        }
        viewModelScope.launch {
            // Android's delete question may cover the app; keep listening until it is answered.
            combine(onScreen, foreground, localNetwork, deleting) { screen, front, _, busy -> screen && (front || busy) }
                .collect { wanted -> if (wanted && hasLocalNetwork()) receiver.start() else receiver.stop() }
        }
        viewModelScope.launch {
            var saved = 0
            receiver.status.collect { s ->
                dispatch(
                    Event.ReceiveChanged(
                        ReceiveInfo(s.running, s.code, s.address, s.current, s.saved, s.skipped, s.error),
                    ),
                )
                // Once a file is done and no other is arriving, show the new music.
                if (s.saved != saved && s.current == null) {
                    saved = s.saved
                    repository.rescan()
                }
            }
        }
    }

    /** False if the name cannot be used. */
    fun savePreset(name: String): Boolean {
        val clean = name.trim().take(30)
        if (clean.isEmpty() || EqPreset.BUILT_IN.any { it.name.equals(clean, ignoreCase = true) }) return false
        EqualizerStore.save(getApplication(), clean)
        return true
    }

    /** False if [text] holds no filters. */
    fun pastePreset(text: String): Boolean {
        val preset = parsePreset("", text) ?: return false
        EqualizerStore.set(getApplication(), Equalizer(true, preset.preampDb, preset.bands, null))
        return true
    }

    /** "host" or "host:port", for networks that hide the TV from a search. */
    fun castToAddress(text: String): Boolean {
        val typed = text.trim()
        val host = typed.substringBefore(':')
        val port = if (':' in typed) typed.substringAfter(':').toIntOrNull() ?: return false else 8009
        if (host.isEmpty() || host.any { !(it.isLetterOrDigit() || it == '.' || it == '-') } || port !in 1..65535) return false
        Casting.connect(CastDevice("TV at $host", host, port))
        return true
    }

    private fun castWhileOnItsScreen() {
        val onScreen = _state.map { it.level.route == Route.Cast }.distinctUntilChanged()
        viewModelScope.launch {
            onScreen.collect { if (it && !hasLocalNetwork()) requests.trySend(UiRequest.LocalNetwork) }
        }
        viewModelScope.launch {
            combine(onScreen, foreground, localNetwork) { screen, front, _ -> screen && front }.collect { wanted ->
                if (wanted && hasLocalNetwork()) Casting.search(getApplication()) else Casting.stopSearch()
            }
        }
        viewModelScope.launch {
            Casting.state.collect { s ->
                dispatch(
                    Event.CastChanged(
                        CastInfo(
                            s.devices.map { it.name to it.model }, s.searching, s.target?.name,
                            s.phase == CastPhase.Casting, (s.volume * 100).roundToInt(), s.error,
                        ),
                    ),
                )
            }
        }
    }

    private suspend fun confirmDelete(question: IntentSender): Boolean {
        val answer = CompletableDeferred<Boolean>()
        deleteAnswer = answer
        pendingDelete = question
        deleting.value = true
        requests.trySend(UiRequest.DeleteSongs)
        return try {
            answer.await()
        } finally {
            deleting.value = false
        }
    }

    fun deleteAnswered(agreed: Boolean) {
        deleteAnswer?.complete(agreed)
    }

    private fun hasLocalNetwork() = Build.VERSION.SDK_INT < 37 || getApplication<Application>()
        .checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    /** The activity came to the front, left it, or the permission was answered. */
    fun setForeground(front: Boolean) {
        foreground.value = front
        if (front) localNetwork.value = hasLocalNetwork()
    }

    private fun showDownloads() {
        dispatch(Event.Open(Route.Downloads))
        // So the progress of a download can be seen outside the app.
        requests.trySend(UiRequest.Notifications)
    }

    fun addMagnet(text: String): Boolean {
        val uri = text.trim()
        if (!isMagnet(uri)) return false
        torrents.addMagnet(uri)
        showDownloads()
        return true
    }

    fun addTorrentFile(file: Uri) {
        showDownloads()
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    checkNotNull(getApplication<Application>().contentResolver.openInputStream(file))
                        .use { it.readLimited(10 * 1024 * 1024) }
                }
                check(isTorrent(bytes))
                torrents.addTorrent(bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                requests.trySend(UiRequest.BadTorrent)
            }
        }
    }

    val hasBluetoothPermission get() = monitor.hasBluetoothPermission
    fun refreshOutput() = monitor.refresh()
    fun pairHeadphones(launchDialog: (IntentSender) -> Unit, failed: (String) -> Unit) =
        monitor.pair(launchDialog, failed)

    private fun publishStatus() {
        val status = repository.status.value
        dispatch(
            Event.LibraryStatus(
                LibraryState(hasAudioPermission, status.running, status.done, status.total, repository.folders.value),
            ),
        )
    }

    override fun onCleared() {
        receiver.stop()
        connection.release()
        monitor.close()
    }

    private fun RepeatMode.toPlayer() = Repeat.valueOf(name)
    private fun Repeat.toUi() = RepeatMode.valueOf(name)

    private fun changeVolume(steps: Int) {
        if (Casting.state.value.phase == CastPhase.Casting) return Casting.changeVolume(steps * CAST_VOLUME_STEP)
        val direction = if (steps.sign > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        repeat(abs(steps)) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        }
    }

    private fun load(): Settings {
        val default = Settings()
        fun <T : Enum<T>> read(key: String, all: List<T>, fallback: T) =
            all.firstOrNull { it.name == prefs.getString(key, null) } ?: fallback
        return Settings(
            theme = read("theme", ThemeChoice.entries, default.theme),
            clickSound = prefs.getBoolean("clickSound", default.clickSound),
            haptics = prefs.getBoolean("haptics", default.haptics),
            shuffle = prefs.getBoolean("shuffle", default.shuffle),
            repeat = read("repeat", RepeatMode.entries, default.repeat),
            replayGain = read("replayGain", ReplayGain.entries, default.replayGain),
            volumeKeysScroll = prefs.getBoolean("volumeKeysScroll", default.volumeKeysScroll),
            wifiOnlyDownloads = prefs.getBoolean("wifiOnlyDownloads", default.wifiOnlyDownloads),
        )
    }

    private fun save(s: Settings) = prefs.edit {
        torrents.wifiOnly = s.wifiOnlyDownloads
        putString("theme", s.theme.name)
        putBoolean("clickSound", s.clickSound)
        putBoolean("haptics", s.haptics)
        putBoolean("shuffle", s.shuffle)
        putString("repeat", s.repeat.name)
        putString("replayGain", s.replayGain.name)
        putBoolean("volumeKeysScroll", s.volumeKeysScroll)
        putBoolean("wifiOnlyDownloads", s.wifiOnlyDownloads)
    }
}

private fun Download.toRow(): DownloadRow {
    val percent = "${(progress * 100).toInt()}%"
    val detail = when (state) {
        DownloadState.Starting -> "Looking for the files…"
        DownloadState.Downloading -> "$percent · ${bytesPerSecond / 1000} kB/s · $peers peers"
        DownloadState.WaitingForWifi -> "Waiting for Wi-Fi · $percent"
        DownloadState.Paused -> if (message == null) "Paused · $percent" else "Stopped: $message"
        DownloadState.Saving -> "Saving to Music…"
        DownloadState.Done -> "Saved to Music/FLAC Player"
        DownloadState.Failed -> "Failed: $message"
    }
    val finished = state == DownloadState.Done || state == DownloadState.Failed
    return DownloadRow(id, name, detail, state == DownloadState.Paused, finished)
}

private fun Output.toDevice(): OutputDevice {
    fun named(fallback: String) = name.ifEmpty { fallback }
    return when (kind) {
        OutputKind.Speaker -> OutputDevice("Phone speaker", OutputIcon.Speaker)
        OutputKind.Wired -> OutputDevice("Wired headphones", OutputIcon.Headphones)
        OutputKind.Usb -> OutputDevice("${named("USB audio")} · USB", OutputIcon.Usb)
        OutputKind.Bluetooth, OutputKind.LeAudio ->
            OutputDevice(if (name.isEmpty()) "Bluetooth" else "$name · Bluetooth", OutputIcon.Headphones)
        OutputKind.Other -> OutputDevice(named("Unknown output"), OutputIcon.Speaker)
    }
}

/** While casting the TV gets the file itself, and does with it what it does. */
private fun castSignal(source: Pcm?, tv: String) = Signal(
    steps = listOfNotNull(
        source?.let {
            if (it.bits == 0) Step("Source", "MP3 · ${kiloHertz(it.sampleRate)}", Verdict.Lossy)
            else Step("Source", "FLAC ${it.bits}-bit · ${kiloHertz(it.sampleRate)}", Verdict.Lossless)
        },
        Step("Wi-Fi", "The file itself, unchanged", Verdict.Lossless),
        Step("Device", "$tv · what it does next is not reported", Verdict.Unknown),
    ),
    device = OutputDevice(tv, OutputIcon.Tv),
)

