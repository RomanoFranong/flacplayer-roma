package dev.flacplayer.core.library

import android.content.Context
import android.net.Uri
import android.util.Size
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import okio.Buffer
import okio.FileSystem
import java.io.File

/** Coil model for a song's cover: embedded picture, then the folder image, then the system's thumbnail. */
data class ArtRequest(
    val songUri: String,
    val embedded: Boolean,
    val folderArtUri: String?,
    val stamp: String,
    val customArt: String? = null,
)

val Song.art: ArtRequest get() = ArtRequest(id, hasEmbeddedArt, folderArtUri, stamp, customArt)

private class ArtFetcher(private val request: ArtRequest, private val context: Context) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val resolver = context.contentResolver
        val song = Uri.parse(request.songUri)
        val bytes = attempt {
            request.customArt?.let { File(it).readBytes() }
        } ?: attempt {
            if (request.embedded) resolver.openInputStream(song)?.use { FlacTags.readPicture(it.buffered()) } else null
        } ?: attempt {
            // Not a FLAC picture block, so an MP3's.
            if (request.embedded) Mp3Tags.picture(context, song) else null
        } ?: attempt {
            request.folderArtUri?.let { uri -> resolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() } }
        }
        if (bytes != null) {
            return SourceFetchResult(ImageSource(Buffer().write(bytes), FileSystem.SYSTEM), null, DataSource.DISK)
        }
        // MediaStore also finds folder.jpg for files the app may not list itself.
        val thumbnail = attempt { resolver.loadThumbnail(song, Size(512, 512), null) } ?: return null
        return ImageFetchResult(thumbnail.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    /** A missing or damaged picture just means there is no art. */
    private inline fun <T> attempt(block: () -> T?): T? = try {
        block()
    } catch (e: Exception) {
        null
    }

    class Factory(private val context: Context) : Fetcher.Factory<ArtRequest> {
        override fun create(data: ArtRequest, options: Options, imageLoader: ImageLoader): Fetcher =
            ArtFetcher(data, context)
    }
}

fun artworkImageLoader(context: Context): ImageLoader = ImageLoader.Builder(context)
    .components {
        add(ArtFetcher.Factory(context.applicationContext))
        add(Keyer<ArtRequest> { data, _ -> "${data.songUri}:${data.stamp}:${data.folderArtUri}:${data.customArt}" })
    }
    .build()
