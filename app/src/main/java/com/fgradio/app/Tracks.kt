package com.fgradio.app

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns

/** Reads a song file's tags (title, artist, length) and details for the playlist. */
object Tracks {
    /** A copy of [s] with title / artist / length from the file's tags (the file name stays as title when there is no tag). */
    fun withTags(c: Context, s: Station): Station {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(c, Uri.parse(s.url))
            val title = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim().orEmpty()
            val artist = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))?.trim().orEmpty()
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            s.copy(title = title.ifEmpty { s.title }, artist = artist, durMs = if (dur > 0) dur else -1L) // -1 = read, but unknown
        } catch (e: Throwable) {
            s.copy(durMs = -1L)
        } finally { try { r.release() } catch (_: Throwable) { } }
    }

    /** "MP3 · 320 kbps · 8.4 MB · 4:12 · Music/Rock" style details for the info dialog. */
    fun info(c: Context, s: Station): String {
        val u = Uri.parse(s.url)
        val lines = ArrayList<String>()
        if (s.artist.isNotEmpty()) lines.add("🎤 ${s.artist}")
        val type = try { c.contentResolver.getType(u) } catch (e: Throwable) { null }
        lines.add("📄 " + (type?.substringAfter('/')?.uppercase()?.replace("MPEG", "MP3") ?: "?"))
        var size = -1L; var name = ""
        try {
            c.contentResolver.query(u, null, null, null, null)?.use { cur ->
                if (cur.moveToFirst()) {
                    val si = cur.getColumnIndex(OpenableColumns.SIZE); if (si >= 0) size = cur.getLong(si)
                    val ni = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (ni >= 0) name = cur.getString(ni) ?: ""
                }
            }
        } catch (e: Throwable) { }
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(c, u)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()?.let { lines.add("🎚 ${it / 1000} kbps") }
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.let { if (it.isNotBlank()) lines.add("💿 $it") }
        } catch (e: Throwable) { lines.add("⚠ the file can't be read (moved or deleted?)") } finally { try { r.release() } catch (_: Throwable) { } }
        if (s.durMs > 0) lines.add("⏱ ${dur(s.durMs)}")
        if (size > 0) lines.add("💾 %.1f MB".format(size / 1048576.0))
        if (name.isNotEmpty()) lines.add("🗂 $name")
        val path = u.lastPathSegment?.substringAfter(':')?.substringBeforeLast('/', "")
        if (!path.isNullOrEmpty()) lines.add("📁 $path")
        return lines.joinToString("\n")
    }

    fun exists(c: Context, s: Station): Boolean = try {
        c.contentResolver.openFileDescriptor(Uri.parse(s.url), "r")?.use { true } ?: false
    } catch (e: Throwable) { false }

    fun dur(ms: Long): String {
        if (ms <= 0) return ""
        val t = ms / 1000
        return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%d:%02d".format(t / 60, t % 60)
    }
}
