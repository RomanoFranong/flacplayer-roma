package dev.flacplayer.core.library

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri

/**
 * MP3 tags as Android reads them, in the same shape as FLAC's. A bit depth of zero marks a lossy file.
 * ReplayGain tags are not available this way.
 */
internal object Mp3Tags {
    private val keys = mapOf(
        "TITLE" to MediaMetadataRetriever.METADATA_KEY_TITLE,
        "ARTIST" to MediaMetadataRetriever.METADATA_KEY_ARTIST,
        "ALBUM" to MediaMetadataRetriever.METADATA_KEY_ALBUM,
        "ALBUMARTIST" to MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST,
        "GENRE" to MediaMetadataRetriever.METADATA_KEY_GENRE,
        "COMPOSER" to MediaMetadataRetriever.METADATA_KEY_COMPOSER,
        "TRACKNUMBER" to MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER,
        "DISCNUMBER" to MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER,
    )

    fun read(context: Context, uri: Uri): FlacInfo? {
        var rate = 0
        var channels = 2
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            if (extractor.trackCount == 0) return null
            val format = extractor.getTrackFormat(0)
            rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        } finally {
            extractor.release()
        }
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            return FlacInfo(
                sampleRate = rate,
                bits = 0,
                channels = channels,
                totalSamples = duration * rate / 1000,
                comments = keys.mapNotNull { (name, key) -> retriever.extractMetadata(key)?.let { name to listOf(it) } }
                    .toMap(),
                hasPicture = retriever.embeddedPicture != null,
            )
        } finally {
            retriever.release()
        }
    }

    fun picture(context: Context, uri: Uri): ByteArray? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.embeddedPicture
        } finally {
            retriever.release()
        }
    }
}
