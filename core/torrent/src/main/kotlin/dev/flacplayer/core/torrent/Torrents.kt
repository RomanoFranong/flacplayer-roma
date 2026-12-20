package dev.flacplayer.core.torrent

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.AnnounceEntry
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.TorrentStatus
import org.libtorrent4j.Vectors
import org.libtorrent4j.swig.add_torrent_params
import org.libtorrent4j.swig.error_code
import java.io.File
import java.io.IOException
import java.security.MessageDigest

private const val TAG = "Torrents"
private const val METADATA_TIMEOUT_S = 90

enum class DownloadState { Starting, Downloading, WaitingForWifi, Paused, Saving, Done, Failed }

private val ACTIVE = setOf(
    DownloadState.Starting, DownloadState.Downloading, DownloadState.WaitingForWifi, DownloadState.Saving,
)

data class Download(
    val id: String,
    val name: String,
    val state: DownloadState,
    val progress: Float = 0f,
    val bytesPerSecond: Int = 0,
    val peers: Int = 0,
    val message: String? = null,
)

/**
 * The downloads. Only FLAC files are fetched. Finished ones are copied into the phone's Music folder,
 * and nothing is shared once a download is complete (pieces are still exchanged while it runs).
 */
class Torrents private constructor(private val context: Context) {
    private class Entry(val id: String, var download: Download) {
        var info: TorrentInfo? = null
        var fetching: Job? = null
        var added = false
        var prepared = false
        /** Set for an Internet Archive item, which is fetched over HTTPS and not as a torrent. */
        var item: String? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // The session is not safe to start, stop and change at once.
    private val lock = Mutex()
    private val entries = LinkedHashMap<String, Entry>()
    private var session: SessionManager? = null
    private var listening = ""
    private var ticker: Job? = null
    private val store = File(context.filesDir, "torrents").apply { mkdirs() }

    private val _downloads = MutableStateFlow<List<Download>>(emptyList())
    val downloads = _downloads.asStateFlow()

    var wifiOnly = true

    /** True while there is work that needs the process kept alive. */
    val busy get() = _downloads.value.any {
        it.state != DownloadState.Done && it.state != DownloadState.Failed && it.state != DownloadState.Paused
    }

    /** Picks up what was unfinished when the app last closed. */
    fun restore() = locked {
        // A magnet whose details have arrived also has a .torrent file, which goes first.
        for (file in store.listFiles().orEmpty().sortedByDescending { it.extension }) {
            val id = file.nameWithoutExtension
            if (id in entries) continue
            val paused = File(store, "$id.paused").exists()
            val state = if (paused) DownloadState.Paused else DownloadState.Starting
            when (file.extension) {
                "torrent" -> runCatching { TorrentInfo(file.readBytes()) }.getOrNull()?.let { info ->
                    entries[id] = Entry(id, Download(id, info.name(), state)).also { it.info = info }
                }
                "magnet" -> entries[id] = Entry(id, Download(id, magnetName(file.readText()), state))
                "archive" -> {
                    val (item, name) = file.readText().split('\n', limit = 2)
                    entries[id] = Entry(id, Download(id, name, state)).also { it.item = item }
                }
            }
        }
    }

    fun addArchiveItem(item: String, title: String) = locked {
        val id = "ia-$item".filter { it.isLetterOrDigit() || it in "._-" }
        if (entries[id]?.download?.state.let { it != null && it != DownloadState.Done && it != DownloadState.Failed }) {
            return@locked
        }
        entries[id]?.let { discard(it) }
        File(store, "$id.archive").writeText("$item\n$title")
        entries[id] = Entry(id, Download(id, title, DownloadState.Starting)).also { it.item = item }
    }

    fun addTorrent(bytes: ByteArray) = locked {
        val info = TorrentInfo(bytes)
        val id = info.infoHash().toHex()
        if (entries[id]?.download?.state.let { it != null && it != DownloadState.Done && it != DownloadState.Failed }) {
            return@locked
        }
        entries[id]?.let { discard(it) }
        File(store, "$id.torrent").writeBytes(bytes)
        entries[id] = Entry(id, Download(id, info.name(), DownloadState.Starting)).also { it.info = info }
    }

    fun addMagnet(uri: String) = locked {
        require(isMagnet(uri))
        val id = MessageDigest.getInstance("SHA-1").digest(uri.toByteArray()).joinToString("") { "%02x".format(it) }
        if (id in entries) return@locked
        File(store, "$id.magnet").writeText(uri)
        entries[id] = Entry(id, Download(id, magnetName(uri), DownloadState.Starting))
    }

    fun pause(id: String) = locked {
        val entry = entries[id] ?: return@locked
        File(store, "$id.paused").createNewFile()
        entry.fetching?.cancel()
        entry.fetching = null
        handle(entry)?.let {
            it.unsetFlags(TorrentFlags.AUTO_MANAGED)
            it.pause()
        }
        entry.download = entry.download.copy(state = DownloadState.Paused, bytesPerSecond = 0, peers = 0)
    }

    fun resume(id: String) = locked {
        val entry = entries[id] ?: return@locked
        File(store, "$id.paused").delete()
        handle(entry)?.resume()
        entry.download = entry.download.copy(state = DownloadState.Starting, message = null)
    }

    fun remove(id: String) = locked {
        entries.remove(id)?.let(::discard)
    }

    private fun discard(entry: Entry) {
        entry.fetching?.cancel()
        handle(entry)?.let { session?.remove(it) }
        forget(entry.id)
    }

    private fun forget(id: String) {
        for (extension in listOf("torrent", "magnet", "archive", "paused")) File(store, "$id.$extension").delete()
        staging(id).deleteRecursively()
    }

    private fun locked(block: suspend () -> Unit) {
        scope.launch {
            lock.withLock {
                try {
                    block()
                } catch (e: Exception) {
                    Log.w(TAG, "Download change failed", e)
                }
                publish()
                run()
            }
        }
    }

    private fun publish() {
        _downloads.value = entries.values.map { it.download }
    }

    /** Keeps the session and the service up exactly while there is something to do. Call with the lock held. */
    private fun run() {
        if (!busy || ticker?.isActive == true) return
        try {
            context.startForegroundService(Intent(context, DownloadService::class.java))
        } catch (e: Exception) {
            // Not allowed from the background; downloading carries on while the app lives.
            Log.w(TAG, "No download service", e)
        }
        ticker = scope.launch {
            while (true) {
                val more = lock.withLock {
                    tick()
                    publish()
                    if (!busy) {
                        session?.stop()
                        session = null
                        entries.values.forEach {
                            it.added = false
                            it.prepared = false
                        }
                        ticker = null
                    }
                    busy
                }
                if (!more) break
                delay(1000)
            }
        }
    }

    private fun tick() {
        val held = wifiOnly && metered()
        val addresses = listenInterfaces()
        // The torrent session is only needed for torrents.
        val torrents = entries.values.any { it.item == null && it.download.state in ACTIVE }
        val active = session ?: if (!torrents) null else SessionManager().also {
            listening = addresses
            it.start(SessionParams(SettingsPack().listenInterfaces(addresses)))
            session = it
        }
        // The phone may have moved to another network.
        if (addresses != listening) {
            listening = addresses
            active?.applySettings(SettingsPack().listenInterfaces(addresses))
        }
        if (held) active?.pause() else active?.resume()
        for (entry in entries.values.toList()) {
            val state = entry.download.state
            if (state == DownloadState.Done || state == DownloadState.Failed || state == DownloadState.Paused) continue
            if (held) {
                if (entry.item != null) {
                    entry.fetching?.cancel()
                    entry.fetching = null
                }
                entry.download = entry.download.copy(state = DownloadState.WaitingForWifi, bytesPerSecond = 0)
                continue
            }
            try {
                val item = entry.item
                if (item != null) fetchItem(entry, item) else step(checkNotNull(active), entry)
            } catch (e: Exception) {
                Log.w(TAG, "Download failed", e)
                fail(entry, e.message ?: "Download failed")
            }
        }
    }

    private fun step(active: SessionManager, entry: Entry) {
        val info = entry.info
        if (info == null) {
            entry.download = entry.download.copy(state = DownloadState.Starting)
            fetchMetadata(active, entry)
            return
        }
        if (!entry.added) {
            require((0 until info.numFiles()).any { isFlac(info.files().filePath(it)) }) { "No FLAC files inside" }
            active.download(info, staging(entry.id))
            entry.added = true
        }
        val handle = handle(entry) ?: return
        if (!entry.prepared) {
            val files = info.files()
            handle.prioritizeFiles(
                Array(files.numFiles()) { if (isFlac(files.filePath(it))) Priority.DEFAULT else Priority.IGNORE },
            )
            addSources(handle, entry.id)
            handle.resume()
            entry.prepared = true
            entry.download = entry.download.copy(state = DownloadState.Downloading)
            return
        }
        val status = handle.status()
        val wanted = status.totalWanted()
        if (status.errorCode().value != 0) return fail(entry, status.errorCode().message)
        val checking = status.state() == TorrentStatus.State.CHECKING_FILES ||
            status.state() == TorrentStatus.State.CHECKING_RESUME_DATA
        entry.download = entry.download.copy(
            state = DownloadState.Downloading,
            progress = if (wanted > 0) status.totalWantedDone().toFloat() / wanted else 0f,
            bytesPerSecond = status.downloadPayloadRate(),
            peers = status.numPeers(),
        )
        if (!checking && wanted > 0 && status.totalWantedDone() >= wanted && status.isFinished) {
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.pause()
            entry.download = entry.download.copy(state = DownloadState.Saving, bytesPerSecond = 0, peers = 0)
            publish()
            save(entry.id, (0 until info.numFiles()).map { info.files().filePath(it) }, info.name())
            active.remove(handle)
            forget(entry.id)
            entry.download = entry.download.copy(state = DownloadState.Done, progress = 1f)
        }
    }

    /**
     * Trackers and web seeds are not part of [TorrentInfo] in this version of the library, so read them
     * from the torrent file or magnet link again and give them to the running download.
     */
    private fun addSources(handle: TorrentHandle, id: String) {
        val trackers = mutableListOf<String>()
        val torrent = File(store, "$id.torrent")
        if (torrent.exists()) {
            val error = error_code()
            val params = add_torrent_params.load_torrent_buffer(Vectors.bytes2byte_vector(torrent.readBytes()), error)
            if (error.value() == 0) {
                val announced = params.trackers
                for (i in 0 until announced.size) trackers += announced[i]
                val seeds = params.url_seeds
                for (i in 0 until seeds.size) handle.addUrlSeed(seeds[i])
            }
        }
        val magnet = File(store, "$id.magnet")
        if (magnet.exists()) trackers += AddTorrentParams.parseMagnetUri(magnet.readText()).trackers
        trackers.forEach { handle.addTracker(AnnounceEntry(it)) }
    }

    /** Downloads an archive item's FLAC files one by one, carrying on from whatever is already there. */
    private fun fetchItem(entry: Entry, item: String) {
        if (entry.fetching?.isActive == true) return
        entry.fetching = scope.launch {
            try {
                val files = Archive.files(item).filter { safeSegments(it.name).isNotEmpty() }
                if (files.isEmpty()) throw IOException("No FLAC files in this item")
                val total = files.sumOf { it.size }.coerceAtLeast(1)
                var before = 0L
                for (file in files) {
                    val target = File(staging(entry.id), safeSegments(file.name).joinToString("/"))
                    var last = System.nanoTime()
                    var bytes = 0L
                    Archive.download(item, file, target) { done, added ->
                        ensureActive()
                        bytes += added
                        val now = System.nanoTime()
                        if (now - last >= 1_000_000_000) {
                            entry.download = entry.download.copy(
                                state = DownloadState.Downloading,
                                progress = (before + done).toFloat() / total,
                                bytesPerSecond = (bytes * 1_000_000_000 / (now - last)).toInt(),
                            )
                            last = now
                            bytes = 0
                        }
                    }
                    before += file.size
                }
                lock.withLock {
                    ensureActive()
                    entry.download = entry.download.copy(state = DownloadState.Saving, bytesPerSecond = 0)
                    publish()
                    save(entry.id, files.map { safeSegments(it.name).joinToString("/") }, entry.download.name)
                    forget(entry.id)
                    entry.download = entry.download.copy(state = DownloadState.Done, progress = 1f)
                    publish()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Download failed", e)
                lock.withLock {
                    // Kept on disk, so Resume carries on from here.
                    entry.download = entry.download.copy(
                        state = DownloadState.Paused, message = e.message ?: "Download failed", bytesPerSecond = 0,
                    )
                    File(store, "${entry.id}.paused").createNewFile()
                    publish()
                }
            }
        }
    }

    private fun fetchMetadata(active: SessionManager, entry: Entry) {
        if (entry.fetching?.isActive == true) return
        val magnet = File(store, "${entry.id}.magnet").readText()
        entry.fetching = scope.launch {
            val bytes = runCatching {
                active.fetchMagnet(magnet, METADATA_TIMEOUT_S, File(context.cacheDir, "magnet").apply { mkdirs() })
            }.getOrNull()
            lock.withLock {
                if (entries[entry.id] !== entry || entry.download.state == DownloadState.Paused) return@withLock
                if (bytes == null) {
                    // A session stopped under us is not the magnet's fault.
                    if (session === active) fail(entry, "Nobody sharing it was found")
                } else {
                    val info = TorrentInfo(bytes)
                    File(store, "${entry.id}.torrent").writeBytes(bytes)
                    entry.info = info
                    entry.download = entry.download.copy(name = info.name())
                }
                publish()
            }
        }
    }

    private fun fail(entry: Entry, message: String) {
        handle(entry)?.let { session?.remove(it) }
        entry.added = false
        entry.prepared = false
        // Not kept for next time, so a broken torrent cannot fail on every start.
        forget(entry.id)
        entry.download = entry.download.copy(state = DownloadState.Failed, message = message, bytesPerSecond = 0)
    }

    private fun handle(entry: Entry) =
        entry.info?.takeIf { entry.added }?.let { session?.find(it.infoHash()) }?.takeIf { it.isValid }

    private fun staging(id: String) =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "downloading/$id")

    /** Copies the FLAC files to Music/FLAC Player/, where the library scan and other players see them. */
    private fun save(id: String, paths: List<String>, name: String) {
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        for (path in paths) {
            if (!isFlac(path)) continue
            val source = File(staging(id), path)
            if (!source.canonicalPath.startsWith(staging(id).canonicalPath) || !source.isFile) continue
            val parts = safeSegments(path)
            if (parts.isEmpty()) continue
            // Single-file torrents have no folder of their own.
            val folders = parts.dropLast(1).ifEmpty { safeSegments(name).take(1) }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, parts.last())
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/flac")
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    (listOf(Environment.DIRECTORY_MUSIC, "FLAC Player") + folders).joinToString("/"),
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val target = checkNotNull(resolver.insert(collection, values)) { "Could not save to Music" }
            try {
                checkNotNull(resolver.openOutputStream(target)).use { out -> source.inputStream().use { it.copyTo(out) } }
                resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(target, null, null)
                throw e
            }
            // Free the space as we go.
            source.delete()
        }
    }

    /**
     * The library cannot work out the phone's addresses itself: Android does not let apps list routes,
     * and without them it opens no socket at all. So name them.
     */
    private fun listenInterfaces(): String {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        return connectivity.getLinkProperties(connectivity.activeNetwork)?.linkAddresses.orEmpty()
            .map { it.address }
            .filterNot { it.isLinkLocalAddress || it.isLoopbackAddress }
            .joinToString(",") {
                val host = it.hostAddress.orEmpty()
                if (it is java.net.Inet6Address) "[$host]:0" else "$host:0"
            }
    }

    private fun metered(): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return true
        return !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun magnetName(uri: String): String =
        Regex("[?&]dn=([^&]+)").find(uri)?.groupValues?.get(1)
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() } ?: "Magnet link"

    companion object {
        @Volatile private var instance: Torrents? = null

        fun get(context: Context): Torrents = instance ?: synchronized(this) {
            instance ?: Torrents(context.applicationContext).also { instance = it }
        }
    }
}

/** Whether these bytes parse as a torrent. */
fun isTorrent(bytes: ByteArray): Boolean = runCatching { TorrentInfo(bytes).isValid }.getOrDefault(false)
