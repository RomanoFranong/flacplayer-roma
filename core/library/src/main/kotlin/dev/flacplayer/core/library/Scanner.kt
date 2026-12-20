package dev.flacplayer.core.library

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import android.util.Log

private const val TAG = "Scanner"
private const val BATCH = 100
private val artNames = listOf("cover.jpg", "folder.jpg", "cover.jpeg", "folder.jpeg", "cover.png", "folder.png")

/** A FLAC or MP3 file found on the device, before its tags are read. */
internal data class Found(
    val uri: Uri,
    val source: String,
    val name: String,
    val folder: String,
    val size: Long,
    val stamp: String,
    val folderArtUri: String? = null,
)

internal val audioPermission: String
    get() = if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO
    else android.Manifest.permission.READ_EXTERNAL_STORAGE

/** Incremental: only new and changed files have their tags read. */
internal class Scanner(private val context: Context, private val dao: LibraryDao) {
    private val resolver = context.contentResolver

    suspend fun scan(progress: (done: Int, total: Int) -> Unit) {
        val found = ArrayList<Found>()
        // Sources that could not be listed keep what they had, e.g. an SD card that is briefly away.
        val unreadable = HashSet<String>()

        if (context.checkSelfPermission(audioPermission) == PackageManager.PERMISSION_GRANTED) {
            try {
                queryMediaStore(found)
            } catch (e: Exception) {
                Log.w(TAG, "MediaStore query failed", e)
                unreadable += ""
            }
        }
        // The same file may be in MediaStore and inside a picked folder.
        val seen = found.mapTo(HashSet()) { Triple(it.folder, it.name, it.size) }
        for (permission in resolver.persistedUriPermissions) {
            if (!permission.isReadPermission) continue
            val tree = permission.uri
            try {
                val files = ArrayList<Found>()
                walk(tree, DocumentsContract.getTreeDocumentId(tree), files)
                files.filterTo(found) { seen.add(Triple(it.folder, it.name, it.size)) }
            } catch (e: Exception) {
                Log.w(TAG, "Folder could not be read", e)
                unreadable += tree.toString()
            }
        }

        val known = dao.stamps().associateBy { it.uri }
        val changed = found.filter {
            val old = known[it.uri.toString()]
            old == null || old.stamp != it.stamp || old.folderArtUri != it.folderArtUri || old.source != it.source
        }
        var done = 0
        progress(0, changed.size)
        for (batch in changed.chunked(BATCH)) {
            dao.upsert(batch.mapNotNull(::read))
            done += batch.size
            progress(done, changed.size)
        }

        val present = found.mapTo(HashSet()) { it.uri.toString() }
        val gone = known.values.filter { it.uri !in present && it.source !in unreadable }.map { it.uri }
        gone.chunked(500).forEach { dao.delete(it) }
    }

    private fun queryMediaStore(into: MutableList<Found>) {
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val columns = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.VOLUME_NAME,
        )
        // Generation numbers catch edits that keep the modification time.
        if (Build.VERSION.SDK_INT >= 30) columns += MediaStore.Audio.Media.GENERATION_MODIFIED
        val cursor = resolver.query(
            collection,
            columns.toTypedArray(),
            // Ringtones and notification sounds are often MP3, so those must be marked as music.
            "${MediaStore.Audio.Media.MIME_TYPE} IN (?, ?) OR " +
                "(${MediaStore.Audio.Media.MIME_TYPE} = ? AND ${MediaStore.Audio.Media.IS_MUSIC} != 0)",
            arrayOf("audio/flac", "audio/x-flac", "audio/mpeg"),
            null,
        ) ?: error("MediaStore is unavailable")
        cursor.use { c ->
            while (c.moveToNext()) {
                val volume = c.getString(5)
                val size = c.getLong(3)
                val generation = if (columns.size > 6) c.getLong(6) else 0
                into += Found(
                    uri = ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri(volume), c.getLong(0)),
                    source = "",
                    name = c.getString(1).orEmpty(),
                    folder = c.getString(2).orEmpty().trimEnd('/'),
                    size = size,
                    stamp = "$generation:${c.getLong(4)}:$size",
                )
            }
        }
    }

    private fun walk(tree: Uri, documentId: String, into: MutableList<Found>) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
        )
        val folders = ArrayList<String>()
        val files = ArrayList<Found>()
        val images = HashMap<String, String>()
        // "primary:Music/Albums" -> "Music/Albums", matching MediaStore's relative paths.
        val folder = documentId.substringAfter(':').trimEnd('/')
        val cursor = resolver.query(children, columns, null, null, null) ?: error("Folder is unavailable")
        cursor.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val name = c.getString(1).orEmpty()
                if (c.getString(2) == Document.MIME_TYPE_DIR) {
                    if (!name.startsWith(".")) folders += id
                    continue
                }
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                val lower = name.lowercase()
                if (lower in artNames) images[lower] = uri.toString()
                if ((lower.endsWith(".flac") || lower.endsWith(".mp3")) && !name.startsWith(".")) {
                    val size = c.getLong(3)
                    files += Found(uri, tree.toString(), name, folder, size, "${c.getLong(4)}:$size")
                }
            }
        }
        val art = artNames.firstNotNullOfOrNull { images[it] }
        files.mapTo(into) { it.copy(folderArtUri = art) }
        for (child in folders) walk(tree, child, into)
    }

    /** Null if the file cannot be opened or is not really what its name says. */
    private fun read(file: Found): TrackEntity? {
        val tags = try {
            if (file.name.endsWith(".mp3", ignoreCase = true)) Mp3Tags.read(context, file.uri)
            else resolver.openInputStream(file.uri)?.use { FlacTags.read(it.buffered()) }
        } catch (e: Exception) {
            Log.w(TAG, "Could not read a file", e)
            null
        } ?: return null
        val artist = tags.joined("ARTIST") ?: "Unknown Artist"
        return TrackEntity(
            uri = file.uri.toString(),
            source = file.source,
            stamp = file.stamp,
            title = tags.tag("TITLE") ?: file.name.substringBeforeLast('.'),
            artist = artist,
            album = tags.tag("ALBUM") ?: "Unknown Album",
            albumArtist = tags.joined("ALBUMARTIST") ?: tags.joined("ALBUM ARTIST") ?: artist,
            genre = tags.tag("GENRE").orEmpty(),
            composer = tags.joined("COMPOSER").orEmpty(),
            track = tags.number("TRACKNUMBER"),
            disc = tags.number("DISCNUMBER"),
            durationMs = tags.durationMs,
            bits = tags.bits,
            sampleRate = tags.sampleRate,
            channels = tags.channels,
            folder = file.folder,
            hasEmbeddedArt = tags.hasPicture,
            folderArtUri = file.folderArtUri,
            trackGain = tags.decibels("REPLAYGAIN_TRACK_GAIN"),
            albumGain = tags.decibels("REPLAYGAIN_ALBUM_GAIN"),
        )
    }
}
