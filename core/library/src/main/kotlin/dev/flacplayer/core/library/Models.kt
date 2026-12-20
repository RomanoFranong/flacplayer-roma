package dev.flacplayer.core.library

data class Song(
    /** The content URI; also the media id used by the player. */
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val genre: String,
    val composer: String,
    val track: Int,
    val disc: Int,
    val durationMs: Long,
    /** Zero for MP3, which has no bit depth. */
    val bits: Int,
    val sampleRate: Int,
    /** Folder path relative to the storage root, without a trailing slash. */
    val folder: String,
    val hasEmbeddedArt: Boolean = false,
    /** A cover.jpg or folder.jpg beside the file, when it is in a user-picked folder. */
    val folderArtUri: String? = null,
    /** Changes whenever the file does. */
    val stamp: String = "",
    /** A picture the user chose for this album; it wins over any other. */
    val customArt: String? = null,
) {
    val format: String
        get() {
            val rate = if (sampleRate % 1000 == 0) "${sampleRate / 1000}" else "${sampleRate / 1000.0}"
            return if (bits == 0) "MP3 $rate" else "FLAC $bits/$rate"
        }
}

/** Two artists can each have a "Greatest Hits", so an album is its name plus its album artist. */
data class AlbumKey(val name: String, val artist: String)

private val albumOrder = compareBy<Song>({ it.disc }, { it.track }, { it.title.lowercase() })

/** An immutable in-memory view of the index. */
class Library(val songs: List<Song>) {
    private val byId by lazy { songs.associateBy { it.id } }
    private val byAlbum by lazy {
        songs.groupBy { AlbumKey(it.album, it.albumArtist) }.mapValues { it.value.sortedWith(albumOrder) }
    }

    val artists by lazy { distinctSorted { it.artist } }
    val albums by lazy {
        byAlbum.keys.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, AlbumKey::name).thenBy { it.artist })
    }
    val genres by lazy { distinctSorted { it.genre } }
    val composers by lazy { distinctSorted { it.composer } }
    val folders by lazy { distinctSorted { it.folder } }
    val songsByTitle by lazy { songs.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }) }

    fun song(id: String): Song? = byId[id]

    fun albumSongs(key: AlbumKey): List<Song> = byAlbum[key].orEmpty()

    fun albumsWhere(match: (Song) -> Boolean): List<AlbumKey> =
        albums.filter { key -> byAlbum.getValue(key).any(match) }

    private fun distinctSorted(field: (Song) -> String): List<String> =
        songs.map(field).filter { it.isNotEmpty() }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
}
