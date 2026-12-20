package dev.flacplayer.core.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class PathsTest {
    @Test fun torrentPathsCannotClimbOut() {
        assertEquals(listOf("etc", "passwd.flac"), safeSegments("../../etc/./passwd.flac"))
        assertEquals(listOf("Album", "01 Song.flac"), safeSegments("Album\\01: Song?.flac"))
    }

    @Test fun onlyRealMagnetsAndFlacFiles() {
        assertTrue(isMagnet("magnet:?xt=urn:btih:abc&dn=x"))
        assertFalse(isMagnet("https://example.org/a.torrent"))
        assertTrue(isFlac("a/B.FLAC"))
        assertFalse(isFlac("a/b.flac.exe"))
    }

    @Test fun typedOperatorsCannotWidenTheSearch() {
        val q = URLDecoder.decode(Archive.searchUrl("dark) OR mediatype:(x").substringAfter("q=").substringBefore("&"), "UTF-8")
        assertEquals(
            "(\"dark\" AND \"OR\" AND \"mediatype\" AND \"x\") AND collection:(etree OR netlabels) AND format:(Flac)",
            q,
        )
    }
}
