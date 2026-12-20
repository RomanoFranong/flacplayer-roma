package dev.flacplayer.core.playback

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import dev.flacplayer.core.library.Song
import java.io.File

internal fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id)
    .setUri(id)
    .setMimeType(if (bits == 0) MimeTypes.AUDIO_MPEG else MimeTypes.AUDIO_FLAC)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setAlbumArtist(albumArtist)
            .setTrackNumber(track.takeIf { it > 0 })
            // Embedded pictures reach the notification through the FLAC extractor.
            .setArtworkUri(
                customArt?.let { Uri.fromFile(File(it)) } ?: folderArtUri?.takeUnless { hasEmbeddedArt }?.let(Uri::parse),
            )
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .build(),
    )
    .build()
