package dev.flacplayer.core.torrent

/** Names inside a torrent are written by strangers: keep them from climbing out of their folder. */
fun safeSegments(path: String): List<String> = path.split('/', '\\')
    .map { segment -> segment.filter { it >= ' ' && it !in ":*?\"<>|" }.trim().trim('.').take(120) }
    .filter { it.isNotEmpty() }

fun isFlac(path: String): Boolean = path.endsWith(".flac", ignoreCase = true)

fun isMagnet(text: String): Boolean =
    text.startsWith("magnet:?") && (text.contains("xt=urn:btih:") || text.contains("xt=urn:btmh:"))
