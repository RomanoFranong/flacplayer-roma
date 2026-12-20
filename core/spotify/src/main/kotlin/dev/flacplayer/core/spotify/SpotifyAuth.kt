package dev.flacplayer.core.spotify

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Sign-in by authorization code with PKCE: no client secret lives in the app. */
object SpotifyAuth {
    const val REDIRECT = "flacplayer-spotify://callback"

    private const val SCOPES = "user-read-playback-state user-modify-playback-state " +
        "playlist-read-private playlist-read-collaborative user-library-read"

    fun random(bytes: Int = 48): String = base64(ByteArray(bytes).also { SecureRandom().nextBytes(it) })

    fun challenge(verifier: String): String =
        base64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))

    private fun base64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun form(vararg pairs: Pair<String, String>) =
        pairs.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }

    fun authorizeUrl(accounts: String, clientId: String, verifier: String, state: String) =
        "$accounts/authorize?" + form(
            "response_type" to "code",
            "client_id" to clientId,
            "scope" to SCOPES,
            "redirect_uri" to REDIRECT,
            "code_challenge_method" to "S256",
            "code_challenge" to challenge(verifier),
            "state" to state,
        )

    /**
     * The code from the browser's answer. Anything can send the app such a link, so it counts only if it
     * carries the [state] this sign-in started with.
     */
    fun code(callback: String, state: String): Result<String> = runCatching {
        require(callback.startsWith(REDIRECT)) { "Not a Spotify answer" }
        val query = URI(callback).rawQuery.orEmpty().split('&').filter { '=' in it }
            .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        require(state.isNotEmpty() && query["state"] == state) { "This sign-in has expired. Try again." }
        query["error"]?.let { error(if (it == "access_denied") "Sign-in was cancelled" else it) }
        requireNotNull(query["code"]) { "Spotify sent no code" }
    }

    fun isClientId(text: String) = text.matches(Regex("[0-9a-fA-F]{32}"))
}
