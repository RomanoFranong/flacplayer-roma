package dev.flacplayer.core.torrent

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

data class ArchiveFile(val name: String, val size: Long, val md5: String)

data class ArchiveItem(val id: String, val title: String, val creator: String, val sizeBytes: Long)

/**
 * Searches the Internet Archive's collections of music that is shared with permission: the Live Music
 * Archive (artists who allow taping and trading) and netlabels (Creative Commons releases).
 * Only FLAC items are listed. Blocking; call off the main thread.
 */
object Archive {
    private const val MAX_ANSWER_BYTES = 10 * 1024 * 1024

    fun searchUrl(query: String): String {
        // Only words reach the query, so nothing typed can widen it beyond these collections.
        val words = query.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
            .joinToString(" AND ") { "\"$it\"" }
        require(words.isNotEmpty()) { "Nothing to search for" }
        val q = "($words) AND collection:(etree OR netlabels) AND format:(Flac)"
        return "https://archive.org/advancedsearch.php?q=${URLEncoder.encode(q, "UTF-8")}" +
            "&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=item_size&sort[]=downloads+desc&rows=40&output=json"
    }

    fun search(query: String): List<ArchiveItem> {
        val docs = JSONObject(String(fetch(searchUrl(query)))).getJSONObject("response").getJSONArray("docs")
        return (0 until docs.length()).map { i ->
            val doc = docs.getJSONObject(i)
            val id = doc.getString("identifier")
            ArchiveItem(
                id,
                doc.optString("title", id),
                // Some items list several creators.
                doc.optJSONArray("creator")?.optString(0) ?: doc.optString("creator"),
                doc.optLong("item_size"),
            )
        }
    }

    /** The FLAC files of an item, with the checksums the archive publishes. */
    fun files(id: String): List<ArchiveFile> {
        requireItem(id)
        val list = JSONObject(String(fetch("https://archive.org/metadata/$id"))).getJSONArray("files")
        return (0 until list.length()).map { list.getJSONObject(it) }
            .filter { isFlac(it.getString("name")) }
            .map { ArchiveFile(it.getString("name"), it.optLong("size"), it.optString("md5")) }
    }

    /**
     * Fetches one file into [target], resuming a partial one, and checks it. [progress] gets the bytes
     * present so far and the bytes just read; it may throw to stop.
     */
    fun download(id: String, file: ArchiveFile, target: File, progress: (Long, Int) -> Unit) {
        requireItem(id)
        if (target.isFile && target.length() == file.size && matches(target, file.md5)) {
            return progress(file.size, 0)
        }
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        var have = if (part.isFile && part.length() < file.size) part.length() else 0L
        val path = file.name.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val connection = open("https://archive.org/download/$id/$path")
        if (have > 0) connection.setRequestProperty("Range", "bytes=$have-")
        try {
            val code = connection.responseCode
            if (code != 200 && code != 206) throw IOException("The server answered $code")
            // A server that ignores the range sends the whole file again.
            if (code == 200) have = 0
            connection.inputStream.use { input ->
                FileOutputStream(part, have > 0).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        have += n
                        if (have > file.size && file.size > 0) throw IOException("File is larger than listed")
                        progress(have, n)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (!matches(part, file.md5)) {
            part.delete()
            throw IOException("A file arrived damaged")
        }
        if (!part.renameTo(target)) throw IOException("Could not store a file")
    }

    private fun matches(file: File, md5: String): Boolean {
        if (md5.isEmpty()) return true
        val digest = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }.equals(md5, ignoreCase = true)
    }

    private fun requireItem(id: String) =
        require(id.matches(Regex("[A-Za-z0-9._-]+"))) { "Unexpected item name" }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 20_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "FlacPlayer")
    }

    private fun fetch(url: String): ByteArray {
        val connection = open(url)
        try {
            if (connection.responseCode != 200) throw IOException("The server answered ${connection.responseCode}")
            return connection.inputStream.use { it.readLimited(MAX_ANSWER_BYTES) }
        } finally {
            connection.disconnect()
        }
    }
}

/** Reads a whole stream, refusing anything implausibly large. */
fun java.io.InputStream.readLimited(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (true) {
        val n = read(buffer)
        if (n < 0) return out.toByteArray()
        if (out.size() + n > limit) throw IOException("File is too large")
        out.write(buffer, 0, n)
    }
}
