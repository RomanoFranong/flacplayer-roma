package dev.flacplayer.core.library

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.MessageDigest

/**
 * Covers the user picked, kept in the app's own storage: Android does not let an app put pictures
 * beside the music. They are found by album name and album artist, so they survive rescans.
 */
internal class CoverStore(context: Context) {
    private val dir = File(context.filesDir, "covers").apply { mkdirs() }
    private val state = MutableStateFlow(read())

    /** Album id to picture file. */
    val chosen: StateFlow<Map<String, String>> = state.asStateFlow()

    private fun read() = dir.listFiles().orEmpty()
        .filter { it.name.endsWith(".img") }
        .sortedBy { it.name }
        .associate { it.name.substringBefore('-') to it.path }

    @Synchronized
    fun save(key: AlbumKey, picture: ByteArray) {
        val id = id(key)
        val old = dir.listFiles().orEmpty().filter { it.name.startsWith("$id-") }
        // A new name each time, so no cached copy of the old picture is shown.
        val target = File(dir, "$id-${System.currentTimeMillis()}.img")
        val part = File(dir, "$id.part")
        part.writeBytes(picture)
        check(part.renameTo(target)) { "Could not save the cover" }
        old.forEach { it.delete() }
        state.value = read()
    }

    companion object {
        fun id(key: AlbumKey): String = MessageDigest.getInstance("SHA-256")
            .digest("${key.artist}\u0001${key.name}".toByteArray())
            .take(16).joinToString("") { "%02x".format(it) }
    }
}
