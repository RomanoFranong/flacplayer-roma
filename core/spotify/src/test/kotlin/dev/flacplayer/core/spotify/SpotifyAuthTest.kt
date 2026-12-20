package dev.flacplayer.core.spotify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyAuthTest {
    @Test fun challengeMatchesTheRfcExample() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            SpotifyAuth.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
    }

    @Test fun onlyAnAnswerToThisSignInCounts() {
        val ok = "${SpotifyAuth.REDIRECT}?code=abc&state=s1"
        assertEquals("abc", SpotifyAuth.code(ok, "s1").getOrNull())
        assertTrue(SpotifyAuth.code(ok, "other").isFailure)
        assertTrue(SpotifyAuth.code(ok, "").isFailure)
        assertTrue(SpotifyAuth.code("${SpotifyAuth.REDIRECT}?error=access_denied&state=s1", "s1").isFailure)
        assertTrue(SpotifyAuth.code("https://example.org/?code=abc&state=s1", "s1").isFailure)
    }
}
