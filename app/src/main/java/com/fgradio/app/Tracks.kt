package com.fgradio.app

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns

/** Reads a song file's tags (title, artist, length) and details for the playlist. */
/** What the player display shows for a song: tags + technical details + the cover picture stored in the file. */
class SongInfo(val title: String, val artist: String, val album: String, val year: String, val genre: String,
               val format: String, val kbps: Int, val khz: Int, val channels: Int, val art: android.graphics.Bitmap?) {
    /** "Album (1995) · Britpop · MP3 · 128 kbps · 44 kHz · stereo" */
    fun line(): String = listOfNotNull(
        album.takeIf { it.isNotEmpty() }?.let { if (year.isNotEmpty()) "$it ($year)" else it } ?: year.takeIf { it.isNotEmpty() },
        genre.takeIf { it.isNotEmpty() },
        format.takeIf { it.isNotEmpty() },
        kbps.takeIf { it > 0 }?.let { "$it kbps" },
        khz.takeIf { it > 0 }?.let { "$it kHz" },
        when (channels) { 1 -> "mono"; 2 -> "stereo"; 0 -> null; else -> "$channels ch" },
    ).joinToString(" · ")
}

object Tracks {
    private val infoCache = android.util.LruCache<String, SongInfo>(8)

    /** Reads everything the player display needs from a song file (call off the main thread). */
    fun songInfo(c: Context, url: String): SongInfo? {
        infoCache.get(url)?.let { return it }
        val u = Uri.parse(url)
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(c, u)
            fun k(key: Int) = r.extractMetadata(key)?.trim().orEmpty()
            var khz = 0; var ch = 0; var mime = ""
            try {
                val ex = android.media.MediaExtractor(); ex.setDataSource(c, u, null)
                for (i in 0 until ex.trackCount) {
                    val f = ex.getTrackFormat(i)
                    val m = f.getString(android.media.MediaFormat.KEY_MIME) ?: continue
                    if (!m.startsWith("audio/")) continue
                    mime = m
                    if (f.containsKey(android.media.MediaFormat.KEY_SAMPLE_RATE)) khz = (f.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE) + 500) / 1000
                    if (f.containsKey(android.media.MediaFormat.KEY_CHANNEL_COUNT)) ch = f.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
                    break
                }
                ex.release()
            } catch (e: Throwable) { }
            val format = when {
                mime.contains("mpeg") -> "MP3"; mime.contains("mp4a") || mime.contains("aac") -> "AAC"; mime.contains("flac") -> "FLAC"
                mime.contains("opus") -> "OPUS"; mime.contains("vorbis") -> "OGG"; mime.contains("raw") || mime.contains("wav") -> "WAV"
                mime.contains("amr") -> "AMR"; else -> mime.substringAfter('/').uppercase()
            }
            val pic = r.embeddedPicture?.let { b ->
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, o)
                var sm = 1; while (o.outWidth / (sm * 2) >= 300) sm *= 2
                android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sm })
            }
            val year = k(MediaMetadataRetriever.METADATA_KEY_YEAR).ifEmpty { k(MediaMetadataRetriever.METADATA_KEY_DATE).take(4) }.takeIf { it.all(Char::isDigit) && it != "0" }.orEmpty()
            SongInfo(k(MediaMetadataRetriever.METADATA_KEY_TITLE), k(MediaMetadataRetriever.METADATA_KEY_ARTIST).ifEmpty { k(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST) },
                k(MediaMetadataRetriever.METADATA_KEY_ALBUM), year, k(MediaMetadataRetriever.METADATA_KEY_GENRE).removePrefix("(").substringBefore(')').let { if (it.all(Char::isDigit)) "" else it },
                format, (k(MediaMetadataRetriever.METADATA_KEY_BITRATE).toIntOrNull() ?: 0) / 1000, khz, ch, pic).also { infoCache.put(url, it) }
        } catch (e: Throwable) { null } finally { try { r.release() } catch (_: Throwable) { } }
    }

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
