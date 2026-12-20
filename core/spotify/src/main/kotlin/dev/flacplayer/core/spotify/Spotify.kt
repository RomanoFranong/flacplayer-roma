package dev.flacplayer.core.spotify

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private const val ACCOUNTS = "https://accounts.spotify.com"
private const val API = "https://api.spotify.com/v1"

/** How many entries of a long list are fetched. */
private const val MOST = 200

/** One line of a Spotify list: a track to play, or a playlist or album to open. */
data class SpotifyEntry(
    val title: String,
    val detail: String,
    val uri: String,
    /** The key to open with [Spotify.list], or null for a track. */
    val opens: String? = null,
)

data class SpotifyPlayback(val title: String, val artist: String, val device: String, val playing: Boolean)

class SpotifyException(message: String, val code: Int = 0) : IOException(message)

/**
 * The Spotify Web API. It reads the library and remote-controls the Spotify app, which does the actual
 * playing; no audio passes through this app. Every call blocks, so keep off the main thread.
 */
class Spotify(context: Context) {
    // Not backed up: tokens stay on this phone.
    private val file = File(context.noBackupFilesDir, "spotify.json")

    private fun load() = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())

    @Synchronized
    private fun edit(change: JSONObject.() -> Unit) = file.writeText(load().apply(change).toString())

    val clientId: String get() = load().optString("clientId")
    val signedIn: Boolean get() = load().optString("refresh").isNotEmpty()

    fun setClientId(id: String) {
        require(SpotifyAuth.isClientId(id)) { "A Client ID is 32 letters and digits" }
        file.delete()
        edit { put("clientId", id) }
    }

    fun signOut() {
        val id = clientId
        file.delete()
        if (id.isNotEmpty()) edit { put("clientId", id) }
    }

    /** The page to open in the browser. */
    fun beginSignIn(): String {
        val verifier = SpotifyAuth.random()
        val state = SpotifyAuth.random(12)
        edit {
            put("verifier", verifier)
            put("state", state)
        }
        return SpotifyAuth.authorizeUrl(ACCOUNTS, clientId, verifier, state)
    }

    fun finishSignIn(callback: String) {
        val saved = load()
        val code = SpotifyAuth.code(callback, saved.optString("state")).getOrThrow()
        tokens(
            SpotifyAuth.form(
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to SpotifyAuth.REDIRECT,
                "client_id" to clientId,
                "code_verifier" to saved.optString("verifier"),
            ),
        )
        edit {
            remove("verifier")
            remove("state")
        }
    }

    private fun tokens(body: String) {
        val (code, text) = http("POST", "$ACCOUNTS/api/token", body, "application/x-www-form-urlencoded", null)
        val answer = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
        if (code != 200) {
            // A revoked sign-in cannot be repaired: ask for a new one.
            if (answer.optString("error") == "invalid_grant") signOut()
            throw SpotifyException(answer.optString("error_description", "Sign-in failed ($code)"), code)
        }
        edit {
            put("access", answer.getString("access_token"))
            put("expires", System.currentTimeMillis() + answer.optLong("expires_in", 3600) * 1000)
            // A refresh may or may not bring a new refresh token.
            answer.optString("refresh_token").takeIf { it.isNotEmpty() }?.let { put("refresh", it) }
        }
    }

    @Synchronized
    private fun accessToken(renew: Boolean): String {
        val saved = load()
        if (!renew && saved.optLong("expires") > System.currentTimeMillis() + 60_000) return saved.getString("access")
        val refresh = saved.optString("refresh")
        if (refresh.isEmpty()) throw SpotifyException("Not signed in", 401)
        tokens(SpotifyAuth.form("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId))
        return load().getString("access")
    }

    private fun http(method: String, url: String, body: String?, type: String, token: String?): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.requestMethod = method
        token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
        try {
            if (method != "GET") {
                val bytes = body.orEmpty().toByteArray()
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", type)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val code = connection.responseCode
            val stream = if (code < 400) connection.inputStream else connection.errorStream
            return code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            connection.disconnect()
        }
    }

    private fun call(method: String, path: String, body: JSONObject? = null): String {
        var answer = http(method, API + path, body?.toString(), "application/json", accessToken(false))
        if (answer.first == 401) answer = http(method, API + path, body?.toString(), "application/json", accessToken(true))
        val (code, text) = answer
        if (code >= 400) {
            val error = runCatching { JSONObject(text).getJSONObject("error") }.getOrNull()
            val reason = error?.optString("reason").orEmpty()
            throw SpotifyException(
                when {
                    reason == "PREMIUM_REQUIRED" -> "Spotify Premium is needed"
                    reason == "NO_ACTIVE_DEVICE" -> "Open the Spotify app first"
                    code == 429 -> "Too many requests. Wait a moment."
                    else -> error?.optString("message")?.takeIf { it.isNotEmpty() } ?: "Spotify answered $code"
                },
                code,
            )
        }
        return text
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

    private fun artists(item: JSONObject) =
        item.optJSONArray("artists")?.objects().orEmpty().joinToString(", ") { it.optString("name") }

    private fun track(item: JSONObject?): SpotifyEntry? {
        val uri = item?.optString("uri").orEmpty()
        return if (item == null || !uri.startsWith("spotify:track:")) null
        else SpotifyEntry(item.optString("name"), artists(item), uri)
    }

    private fun album(item: JSONObject) = SpotifyEntry(
        item.optString("name"), artists(item), item.optString("uri"), "album:${item.optString("id")}",
    )

    private fun playlist(item: JSONObject): SpotifyEntry {
        // The track count was renamed from "tracks" to "items" in 2026.
        val count = (item.optJSONObject("items") ?: item.optJSONObject("tracks"))?.optInt("total")
        val owner = item.optJSONObject("owner")?.optString("display_name").orEmpty()
        return SpotifyEntry(
            item.optString("name"),
            listOfNotNull(owner.takeIf { it.isNotEmpty() }, count?.let { "$it songs" }).joinToString(" · "),
            item.optString("uri"),
            "playlist:${item.optString("id")}",
        )
    }

    private fun pages(path: String, read: (JSONObject) -> SpotifyEntry?): List<SpotifyEntry> {
        val out = mutableListOf<SpotifyEntry>()
        var offset = 0
        while (offset < MOST) {
            val join = if ('?' in path) '&' else '?'
            val page = JSONObject(call("GET", "$path${join}limit=50&offset=$offset"))
            out += page.getJSONArray("items").objects().mapNotNull(read)
            if (page.isNull("next")) break
            offset += 50
        }
        return out
    }

    /** [key] is "liked", "playlists", "albums", "playlist:ID", "album:ID" or "search:words". */
    fun list(key: String): List<SpotifyEntry> {
        val id = URLEncoder.encode(key.substringAfter(':', ""), "UTF-8")
        return when (key.substringBefore(':')) {
            "liked" -> pages("/me/tracks") { track(it.optJSONObject("track")) }
            "playlists" -> pages("/me/playlists") { playlist(it) }
            "albums" -> pages("/me/albums") { it.optJSONObject("album")?.let(::album) }
            "playlist" -> pages("/playlists/$id/items") { track(it.optJSONObject("item") ?: it.optJSONObject("track")) }
            "album" -> pages("/albums/$id/tracks", ::track)
            "search" -> {
                // Search returns at most ten of each.
                val found = JSONObject(call("GET", "/search?q=$id&type=track,album&limit=10"))
                fun items(kind: String) = found.optJSONObject(kind)?.optJSONArray("items")?.objects().orEmpty()
                items("tracks").mapNotNull(::track) + items("albums").map(::album)
            }
            else -> emptyList()
        }
    }

    /** What is playing on the account, or null if nothing is. */
    fun playback(): SpotifyPlayback? {
        val text = call("GET", "/me/player")
        if (text.isBlank()) return null
        val state = JSONObject(text)
        val item = state.optJSONObject("item") ?: return null
        return SpotifyPlayback(
            item.optString("name"),
            artists(item),
            state.optJSONObject("device")?.optString("name").orEmpty(),
            state.optBoolean("is_playing"),
        )
    }

    /**
     * Starts [uris] at [index]. Inside a playlist or album pass its [context], so playback carries on
     * through it; otherwise up to a hundred of the tracks are queued.
     */
    fun play(uris: List<String>, index: Int, context: String?) {
        val body = JSONObject()
        if (context != null) {
            body.put("context_uri", context).put("offset", JSONObject().put("uri", uris[index]))
        } else {
            body.put("uris", JSONArray(uris.drop(index).take(100)))
        }
        control("PUT", "/me/player/play", body)
    }

    fun toggle() {
        if (playback()?.playing == true) control("PUT", "/me/player/pause") else control("PUT", "/me/player/play")
    }

    fun next() = control("POST", "/me/player/next")
    fun previous() = control("POST", "/me/player/previous")

    /** Sends a player command, waking this phone's Spotify if nothing is active. */
    private fun control(method: String, path: String, body: JSONObject? = null) {
        try {
            call(method, path, body)
        } catch (e: SpotifyException) {
            if (e.code != 404) throw e
            val devices = JSONObject(call("GET", "/me/player/devices")).getJSONArray("devices").objects()
            val device = devices.firstOrNull { it.optString("type") == "Smartphone" } ?: devices.firstOrNull()
                ?: throw SpotifyException("Open the Spotify app first", 404)
            call(method, "$path?device_id=${URLEncoder.encode(device.getString("id"), "UTF-8")}", body)
        }
    }
}
