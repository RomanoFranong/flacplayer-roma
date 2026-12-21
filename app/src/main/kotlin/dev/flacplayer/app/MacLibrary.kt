package dev.flacplayer.app

import android.content.ContentResolver
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import dev.flacplayer.core.library.Song
import dev.flacplayer.core.transfer.RemoteLibrary
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Android refuses to ask about more than this many files at once. */
private const val MOST_AT_ONCE = 2000
private const val ANSWER_MS = 120_000L

/**
 * The library as the desktop app sees it. Songs can be deleted only when Android lists them: folders added
 * by hand are read-only. [confirm] shows Android's own question on the phone, so nothing is removed
 * on the computer's say alone.
 */
class MacLibrary(
    private val context: Context,
    private val songs: () -> List<Song>,
    private val confirm: suspend (IntentSender) -> Boolean,
    private val changed: () -> Unit,
) : RemoteLibrary {
    private val resolver: ContentResolver get() = context.contentResolver

    private fun deletable(song: Song) = Uri.parse(song.id).authority == MediaStore.AUTHORITY

    private fun storage() = StatFs(Environment.getExternalStorageDirectory().path)

    override fun listing(): String {
        val list = JSONArray()
        for (song in songs()) {
            list.put(
                JSONObject()
                    .put("id", song.id)
                    .put("title", song.title)
                    .put("artist", song.artist)
                    .put("album", song.album)
                    .put("albumArtist", song.albumArtist)
                    .put("disc", song.disc)
                    .put("track", song.track)
                    // The scanner's change stamp ends with the file's size.
                    .put("size", song.stamp.substringAfterLast(':').toLongOrNull() ?: 0)
                    .put("format", song.format)
                    .put("deletable", deletable(song)),
            )
        }
        val storage = storage()
        return JSONObject()
            .put("free", storage.availableBytes)
            .put("total", storage.totalBytes)
            .put("songs", list)
            .toString()
    }

    override fun delete(ids: List<String>): String {
        // Only files that are in the library: the request cannot name anything else.
        val known = songs().filter(::deletable).mapTo(HashSet()) { it.id }
        val chosen = ids.filter { it in known }.distinct().take(MOST_AT_ONCE)
        if (chosen.isEmpty()) throw IOException("Those songs cannot be deleted from here")
        val uris = chosen.map(Uri::parse)
        if (Build.VERSION.SDK_INT >= 30) {
            val question = MediaStore.createDeleteRequest(resolver, uris).intentSender
            val agreed = runBlocking { withTimeoutOrNull(ANSWER_MS) { confirm(question) } }
            if (agreed != true) throw IOException("Not confirmed on the phone. Nothing was deleted.")
        } else {
            // Android 10 only lets an app delete what it saved itself.
            uris.forEach { runCatching { resolver.delete(it, null, null) } }
        }
        val gone = chosen.filterNot { exists(Uri.parse(it)) }
        changed()
        return JSONObject().put("deleted", JSONArray(gone)).put("free", storage().availableBytes).toString()
    }

    private fun exists(uri: Uri) =
        resolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count > 0 } ?: false
}
