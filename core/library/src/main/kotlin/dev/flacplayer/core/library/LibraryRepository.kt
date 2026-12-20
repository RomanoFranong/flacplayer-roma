package dev.flacplayer.core.library

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.combine
import android.util.Size
import android.provider.DocumentsContract
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/** A folder the user picked. */
data class MusicFolder(val uri: String, val name: String)

data class ScanStatus(val running: Boolean = false, val done: Int = 0, val total: Int = 0)

/** The one owner of the index, shared by the UI and the playback service. */
class LibraryRepository private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dao = LibraryDatabase.open(context).dao()
    private val scanner = Scanner(context, dao)
    private val covers = CoverStore(context)

    private val _status = MutableStateFlow(ScanStatus())
    val status = _status.asStateFlow()

    private val _folders = MutableStateFlow(readFolders())
    val folders = _folders.asStateFlow()

    private fun withCover(song: Song, chosen: Map<String, String>): Song =
        if (chosen.isEmpty()) song
        else chosen[CoverStore.id(AlbumKey(song.album, song.albumArtist))]?.let { song.copy(customArt = it) } ?: song

    val library = combine(dao.tracks().conflate(), covers.chosen) { rows, chosen ->
        // One hash per album, not per song.
        val byAlbum = HashMap<AlbumKey, String?>()
        Library(
            rows.map { row ->
                val song = row.toSong()
                val cover = byAlbum.getOrPut(AlbumKey(song.album, song.albumArtist)) { withCover(song, chosen).customArt }
                if (cover == null) song else song.copy(customArt = cover)
            },
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, Library(emptyList()))

    /** Requests made during a scan collapse into one more scan. */
    private val requests = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            for (request in requests) {
                _status.value = ScanStatus(running = true)
                try {
                    scanner.scan { done, total -> _status.value = ScanStatus(true, done, total) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("LibraryRepository", "Scan failed", e)
                }
                _status.value = ScanStatus()
            }
        }
    }

    val permission: String get() = audioPermission
    val hasAudioPermission: Boolean
        get() = context.checkSelfPermission(audioPermission) == PackageManager.PERMISSION_GRANTED

    fun setCover(key: AlbumKey, picture: ByteArray) = covers.save(key, picture)

    /** Albums with no picture anywhere: none chosen, embedded, in the folder or known to Android. */
    suspend fun missingCovers(): List<AlbumKey> = withContext(Dispatchers.IO) {
        val current = library.value
        current.albums.filter { key ->
            val songs = current.albumSongs(key)
            // An unnamed album cannot be searched for.
            key.name != "Unknown Album" &&
                songs.none { it.customArt != null || it.hasEmbeddedArt || it.folderArtUri != null } &&
                runCatching { context.contentResolver.loadThumbnail(Uri.parse(songs.first().id), Size(96, 96), null) }
                    .isFailure
        }
    }

    fun rescan() {
        requests.trySend(Unit)
    }

    fun addFolder(tree: Uri) {
        context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        _folders.value = readFolders()
        rescan()
    }

    fun removeFolder(uri: String) {
        try {
            context.contentResolver.releasePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            Log.w("LibraryRepository", "Folder permission was already gone", e)
        }
        _folders.value = readFolders()
        rescan()
    }

    /** Looks up songs straight from the database, so it works before [library] has loaded. */
    suspend fun songs(ids: List<String>): List<Song> {
        val found = ids.distinct().chunked(500).flatMap { dao.tracksByUri(it) }.associateBy { it.uri }
        return ids.mapNotNull { found[it]?.toSong() }
    }

    suspend fun ratings(): Map<String, Int> = dao.ratings().associate { it.uri to it.stars }

    fun rate(id: String, stars: Int) {
        scope.launch { dao.rate(RatingEntity(id, stars)) }
    }

    private fun readFolders(): List<MusicFolder> =
        context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map {
            val path = DocumentsContract.getTreeDocumentId(it.uri).substringAfter(':')
            MusicFolder(it.uri.toString(), path.ifEmpty { "Storage root" })
        }

    companion object {
        // Holds the application context only.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: LibraryRepository? = null

        fun get(context: Context): LibraryRepository = instance ?: synchronized(this) {
            instance ?: LibraryRepository(context.applicationContext).also { instance = it }
        }
    }
}
