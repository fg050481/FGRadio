package com.fgradio.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import android.widget.ImageView
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Station logos (the directory's "favicon" link), loaded only when a row is on screen.
 * Memory cache -> disk cache (cacheDir/logos, capped) -> network (small, time-limited downloads).
 * Nothing happens at start-up. Counts everything so the cost can be measured (🎨 → Logo stats).
 */
object Logos {
    const val ALWAYS = 0
    const val WIFI = 1
    const val OFF = 2

    private const val SIZE_PX = 96                 // decoded size: enough for a 40 dp icon
    private const val MAX_BYTES = 400_000          // skip huge images
    private const val DISK_MAX = 20L * 1024 * 1024 // 20 MB on disk, oldest removed first

    private val mem = object : LruCache<String, Bitmap>(6 * 1024 * 1024) { // ~6 MB of decoded icons
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val failed = HashSet<String>()          // links that did not work this run
    private val pending = HashSet<String>()
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    private var dir: File? = null

    // measurements
    val memHits = AtomicInteger(); val diskHits = AtomicInteger(); val netOk = AtomicInteger(); val netFail = AtomicInteger()
    val skippedMetered = AtomicInteger(); val bytes = AtomicLong(); val netMs = AtomicLong(); val diskMs = AtomicLong(); val decodeMs = AtomicLong()

    fun mode(c: Context) = c.getSharedPreferences("fg", Context.MODE_PRIVATE).getInt("logos", ALWAYS)

    private fun onWifi(c: Context): Boolean = try {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    } catch (e: Exception) { false }

    private fun key(url: String): String =
        MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Shows the logo in [iv] when it is available; [onShown] hides the flag. Returns true if it was shown right away. */
    fun bind(c: Context, url: String, iv: ImageView, onShown: () -> Unit): Boolean {
        iv.tag = url
        if (url.isEmpty() || !url.startsWith("http")) return false
        val m = mode(c)
        if (m == OFF) return false
        mem.get(url)?.let { memHits.incrementAndGet(); iv.setImageBitmap(it); onShown(); return true }
        synchronized(this) { if (url in failed || !pending.add(url)) return false }
        if (dir == null) dir = File(c.cacheDir, "logos").also { it.mkdirs() }
        val allowNet = m == ALWAYS || onWifi(c)
        pool.execute {
            var bmp: Bitmap? = null
            try {
                val f = File(dir, key(url))
                if (f.exists() && f.length() > 0) {
                    val t = SystemClock.elapsedRealtime()
                    bmp = decode(f.readBytes())
                    diskMs.addAndGet(SystemClock.elapsedRealtime() - t)
                    if (bmp != null) { diskHits.incrementAndGet(); f.setLastModified(System.currentTimeMillis()) }
                } else if (f.exists()) {
                    // empty file = this link failed before; don't try again
                } else if (!allowNet) {
                    skippedMetered.incrementAndGet()
                } else {
                    // a station is starting: let it have the bandwidth first (waits up to 8 s)
                    var waited = 0
                    while (PlaybackService.loadingAudio && waited < 8000) { Thread.sleep(250); waited += 250 }
                    val t = SystemClock.elapsedRealtime()
                    val data = download(url)
                    netMs.addAndGet(SystemClock.elapsedRealtime() - t)
                    if (data != null) {
                        bytes.addAndGet(data.size.toLong())
                        val t2 = SystemClock.elapsedRealtime()
                        bmp = decode(data)
                        decodeMs.addAndGet(SystemClock.elapsedRealtime() - t2)
                    }
                    if (bmp != null) {
                        // keep the small re-encoded icon, not the original file
                        val out = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                        f.writeBytes(out.toByteArray()); netOk.incrementAndGet(); trimDisk()
                    } else {
                        f.writeBytes(ByteArray(0)); netFail.incrementAndGet()
                    }
                    if ((netOk.get() + netFail.get()) % 25 == 0) AppLog.i("logos", stats())
                }
            } catch (e: Throwable) { netFail.incrementAndGet() }
            val result = bmp
            synchronized(this) { pending.remove(url); if (result == null && allowNet) failed.add(url) }
            if (result != null) {
                mem.put(url, result)
                main.post { if (iv.tag == url) { iv.setImageBitmap(result); onShown() } }
            }
        }
        return false
    }

    /** The logo as a picture (memory → disk → network, same rules as the list), for the player display. */
    fun fetch(c: Context, url: String, onBitmap: (Bitmap) -> Unit) {
        mem.get(url)?.let { onBitmap(it); return }
        val iv = ImageView(c)
        bind(c, url, iv) { (iv.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap?.let(onBitmap) }
    }

    private fun download(url: String): ByteArray? {
        var u = url; var hops = 0
        while (hops++ < 4) {
            val con = URL(u).openConnection() as HttpURLConnection
            con.connectTimeout = 5000; con.readTimeout = 5000; con.instanceFollowRedirects = false
            con.setRequestProperty("User-Agent", "FGRadio/1.0")
            try {
                val code = con.responseCode
                if (code in 300..399) { u = URL(URL(u), con.getHeaderField("Location") ?: return null).toString(); continue }
                if (code != 200) return null
                val len = con.contentLengthLong
                if (len > MAX_BYTES) return null
                con.inputStream.use { inp ->
                    val out = ByteArrayOutputStream(); val buf = ByteArray(8192)
                    while (true) { val n = inp.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > MAX_BYTES) return null }
                    return out.toByteArray()
                }
            } finally { con.disconnect() }
        }
        return null
    }

    private fun decode(data: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null // SVG and other unknown formats
        var s = 1
        while (o.outWidth / (s * 2) >= SIZE_PX && o.outHeight / (s * 2) >= SIZE_PX) s *= 2
        val b = BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        if (b.width <= SIZE_PX && b.height <= SIZE_PX) return b
        val k = SIZE_PX.toFloat() / maxOf(b.width, b.height)
        return Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true).also { if (it != b) b.recycle() }
    }

    private var trimCount = 0
    private fun trimDisk() {
        if (++trimCount % 20 != 0) return
        val files = dir?.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= DISK_MAX) return
        for (f in files.sortedBy { it.lastModified() }) { if (total <= DISK_MAX * 8 / 10) break; total -= f.length(); f.delete() }
    }

    fun diskUsage(c: Context): Pair<Int, Long> {
        val files = File(c.cacheDir, "logos").listFiles() ?: return 0 to 0L
        return files.count { it.length() > 0 } to files.sumOf { it.length() }
    }

    fun stats(): String {
        val n = netOk.get() + netFail.get()
        return "memory hits=${memHits.get()} · disk hits=${diskHits.get()} (avg ${if (diskHits.get() > 0) diskMs.get() / diskHits.get() else 0} ms) · " +
            "downloaded=${netOk.get()} failed=${netFail.get()} (avg ${if (n > 0) netMs.get() / n else 0} ms, decode avg ${if (netOk.get() > 0) decodeMs.get() / netOk.get() else 0} ms) · " +
            "data=${bytes.get() / 1024} KB · skipped (mobile data)=${skippedMetered.get()}"
    }

    fun clear(c: Context) {
        mem.evictAll(); synchronized(this) { failed.clear() }
        File(c.cacheDir, "logos").listFiles()?.forEach { it.delete() }
    }
}
