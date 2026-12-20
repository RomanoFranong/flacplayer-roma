package dev.flacplayer.core.library

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tracks")
internal data class TrackEntity(
    @PrimaryKey val uri: String,
    /** Empty for MediaStore, else the tree URI of the picked folder. */
    val source: String,
    val stamp: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val genre: String,
    val composer: String,
    val track: Int,
    val disc: Int,
    val durationMs: Long,
    val bits: Int,
    val sampleRate: Int,
    val channels: Int,
    val folder: String,
    val hasEmbeddedArt: Boolean,
    val folderArtUri: String?,
    /** Stored for ReplayGain (milestone 4). */
    val trackGain: Float?,
    val albumGain: Float?,
) {
    fun toSong() = Song(
        uri, title, artist, album, albumArtist, genre, composer, track, disc, durationMs, bits, sampleRate,
        folder, hasEmbeddedArt, folderArtUri, stamp,
    )
}

@Entity(tableName = "ratings")
internal data class RatingEntity(@PrimaryKey val uri: String, val stars: Int)

internal data class Stamp(val uri: String, val source: String, val stamp: String, val folderArtUri: String?)

@Dao
internal interface LibraryDao {
    @Query("SELECT * FROM tracks")
    fun tracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE uri IN (:uris)")
    suspend fun tracksByUri(uris: List<String>): List<TrackEntity>

    @Query("SELECT uri, source, stamp, folderArtUri FROM tracks")
    suspend fun stamps(): List<Stamp>

    @Upsert
    suspend fun upsert(tracks: List<TrackEntity>)

    @Query("DELETE FROM tracks WHERE uri IN (:uris)")
    suspend fun delete(uris: List<String>)

    @Query("SELECT * FROM ratings")
    suspend fun ratings(): List<RatingEntity>

    @Upsert
    suspend fun rate(rating: RatingEntity)
}

@Database(entities = [TrackEntity::class, RatingEntity::class], version = 1)
internal abstract class LibraryDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao

    companion object {
        fun open(context: Context): LibraryDatabase =
            Room.databaseBuilder(context, LibraryDatabase::class.java, "library.db").build()
    }
}
