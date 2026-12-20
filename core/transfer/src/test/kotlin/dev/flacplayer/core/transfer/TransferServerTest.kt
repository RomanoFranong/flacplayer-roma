package dev.flacplayer.core.transfer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.InputStream
import java.net.Socket

class TransferServerTest {
    private class Memory : AlbumSink {
        val files = mutableMapOf<String, ByteArray>()
        override fun exists(path: List<String>, size: Long) = files[path.joinToString("/")]?.size?.toLong() == size
        override fun save(path: List<String>, size: Long, body: InputStream) {
            files[path.joinToString("/")] = ByteArray(size.toInt()).also { DataInputStream(body).readFully(it) }
        }
    }

    @Test fun onlyMusicInsideAnAlbumFolderIsTaken() {
        assertEquals(listOf("Album", "a.MP3"), albumPath("Album/a.MP3"))
        assertEquals(listOf("Album", "CD1", "a b.flac"), albumPath("Album/CD1/a b.flac"))
        for (bad in listOf("a.flac", "../a.flac", "Album/../a.flac", "/Album/a.flac", "Album/a.m4a",
            "Album/.hidden.flac", "A/B/C/D/e.flac", "Al\\bum/a.flac", "Album//a.flac")) {
            assertNull(bad, albumPath(bad))
        }
    }

    private fun ask(port: Int, head: String, body: ByteArray = ByteArray(0)): String =
        Socket("127.0.0.1", port).use {
            it.getOutputStream().write(head.toByteArray() + body)
            it.getInputStream().readBytes().decodeToString()
        }

    @Test fun listsAndDeletesOnlyWithTheCode() {
        val deleted = mutableListOf<String>()
        val library = object : RemoteLibrary {
            override fun listing() = "[songs]"
            override fun delete(ids: List<String>): String {
                deleted += ids
                return "done"
            }
        }
        val server = TransferServer("123456", "Phone", Memory(), object : TransferListener {}, library)
        val port = server.start(0)
        try {
            assertTrue(ask(port, "GET /library HTTP/1.1\r\nX-Code: 111111\r\n\r\n").startsWith("HTTP/1.1 403"))
            assertTrue(ask(port, "GET /library HTTP/1.1\r\nX-Code: 123456\r\n\r\n").endsWith("[songs]"))
            val body = "content://a/1\ncontent://a/2".toByteArray()
            val head = "POST /delete HTTP/1.1\r\nX-Code: 123456\r\nContent-Length: ${body.size}\r\n\r\n"
            assertTrue(ask(port, head, body).endsWith("done"))
            assertEquals(listOf("content://a/1", "content://a/2"), deleted)
        } finally {
            server.stop()
        }
    }

    @Test fun savesAnUploadOnceAndRefusesAWrongCode() {
        val sink = Memory()
        val server = TransferServer("123456", "Phone", sink, object : TransferListener {})
        val port = server.start(0)
        try {
            val bytes = "fLaC and then some".toByteArray()
            fun put(code: String) = ask(
                port,
                "PUT /file?path=My%20Album/01%20%2B.flac HTTP/1.1\r\nX-Code: $code\r\nContent-Length: ${bytes.size}\r\n\r\n",
                if (code == "123456") bytes else ByteArray(0),
            )
            assertTrue(put("000000").startsWith("HTTP/1.1 403"))
            assertTrue(put("123456").endsWith("saved"))
            assertTrue(put("123456").endsWith("exists"))
            assertArrayEquals(bytes, sink.files["My Album/01 +.flac"])
            repeat(10) { put("000000") }
            assertTrue(put("123456").startsWith("HTTP/1.1 429"))
        } finally {
            server.stop()
        }
    }
}
