package dev.flacplayer.core.library

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** One picture on offer. [thumbnail] is the image itself; [url] is where the large one is. */
class FoundCover(
    val title: String,
    val artist: String,
    val source: String,
    val thumbnail: ByteArray,
    val url: String,
)

private data class Candidate(
    val title: String,
    val artist: String,
    val source: String,
    val small: String,
    val large: String,
)

private const val AGENT = "FLACPlayer/1.0 (personal Android music player)"
private const val MOST_BYTES = 10 shl 20

/**
 * Looks for an album's cover in two large, free databases that need no account: MusicBrainz with the
 * Cover Art Archive, and Deezer. Only the album and artist names are sent.
 */
object CoverSearch {
    const val OPTIONS = 5

    suspend fun search(album: String, artist: String): List<FoundCover> = withContext(Dispatchers.IO) {
        val by = artist.takeUnless { it == "Unknown Artist" }.orEmpty()
        coroutineScope {
            val archive = async { runCatching { musicBrainz(album, by) } }
            val deezer = async { runCatching { deezer(album, by) } }
            val results = listOf(archive.await(), deezer.await())
            // One source being down is no reason to show nothing.
            if (results.all { it.isFailure }) throw IOException("No connection to the cover databases")
            val lists = results.map { it.getOrDefault(emptyList()) }
            // Take turns, so both sources are on offer.
            val queue = (0 until lists.maxOf { it.size }).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }
            val found = mutableListOf<FoundCover>()
            for (batch in queue.chunked(OPTIONS)) {
                val pictures = batch.map { async { it to runCatching { get(it.small) }.getOrNull() } }
                for ((candidate, picture) in pictures.map { it.await() }) {
                    // Many releases in the archive have no picture at all.
                    if (picture == null || found.any { it.thumbnail.contentEquals(picture) }) continue
                    found += with(candidate) { FoundCover(title, this.artist, source, picture, large) }
                    if (found.size == OPTIONS) break
                }
                if (found.size == OPTIONS) break
            }
            found
        }
    }

    /** The full-size picture, or the thumbnail if that cannot be had. */
    suspend fun download(cover: FoundCover): ByteArray = withContext(Dispatchers.IO) {
        runCatching { get(cover.url) }.getOrDefault(cover.thumbnail)
    }

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")

    private fun quoted(text: String) = "\"" + text.replace("\\", " ").replace("\"", " ") + "\""

    private fun musicBrainz(album: String, artist: String): List<Candidate> {
        val query = "releasegroup:${quoted(album)}" + if (artist.isEmpty()) "" else " AND artist:${quoted(artist)}"
        val answer = JSONObject(
            get("https://musicbrainz.org/ws/2/release-group/?fmt=json&limit=10&query=${encode(query)}").decodeToString(),
        )
        val groups = answer.optJSONArray("release-groups") ?: return emptyList()
        return (0 until groups.length()).map { i ->
            val group = groups.getJSONObject(i)
            val id = group.getString("id")
            Candidate(
                group.optString("title"),
                group.optJSONArray("artist-credit")?.optJSONObject(0)?.optString("name").orEmpty(),
                "Cover Art Archive",
                "https://coverartarchive.org/release-group/$id/front-250",
                "https://coverartarchive.org/release-group/$id/front-1200",
            )
        }
    }

    private fun deezer(album: String, artist: String): List<Candidate> {
        fun ask(query: String): List<Candidate> {
            val answer = JSONObject(
                get("https://api.deezer.com/search/album?limit=8&q=${encode(query)}").decodeToString(),
            )
            val albums = answer.optJSONArray("data") ?: return emptyList()
            return (0 until albums.length()).mapNotNull { i ->
                val item = albums.getJSONObject(i)
                val small = item.optString("cover_medium")
                val large = item.optString("cover_xl")
                if (!small.startsWith("https://") || !large.startsWith("https://")) null
                else Candidate(
                    item.optString("title"),
                    item.optJSONObject("artist")?.optString("name").orEmpty(),
                    "Deezer",
                    small,
                    large,
                )
            }
        }
        // The exact fields first; plain words if that finds nothing.
        val exact = if (artist.isEmpty()) "album:${quoted(album)}" else "artist:${quoted(artist)} album:${quoted(album)}"
        return ask(exact).ifEmpty { ask("$artist $album".trim()) }
    }

    /** HTTPS only, following redirects by hand: the archive sometimes points to a plain HTTP address. */
    private fun get(address: String): ByteArray {
        var url = URL(address)
        repeat(6) {
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", AGENT)
            try {
                val code = connection.responseCode
                if (code in 301..308) {
                    val next = URL(url, connection.getHeaderField("Location") ?: throw IOException("Bad redirect"))
                    url = URL("https", next.host, next.file)
                } else {
                    if (code != 200) throw IOException("The server answered $code")
                    val out = ByteArrayOutputStream()
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            if (out.size() > MOST_BYTES) throw IOException("Picture too large")
                        }
                    }
                    return out.toByteArray()
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }
}
