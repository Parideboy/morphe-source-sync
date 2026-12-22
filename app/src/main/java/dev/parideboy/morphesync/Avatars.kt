package dev.parideboy.morphesync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.http.HttpResponseCache
import android.util.LruCache
import android.widget.ImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Maintainer pictures: decoded ones in memory, downloads in the platform's HTTP disk cache. */
object Avatars {
    private const val DISK_BYTES = 20L * 1024 * 1024
    private const val STALE_SECONDS = 7 * 24 * 3600
    private val io = Dispatchers.IO.limitedParallelism(6)
    private val memory = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun install(ctx: Context) {
        runCatching { HttpResponseCache.install(File(ctx.cacheDir, "avatars"), DISK_BYTES) }
    }

    /** Leaves [view] empty when there is no picture, so the letter behind it stays visible. */
    fun load(scope: CoroutineScope, view: ImageView, url: String?) {
        (view.tag as? Job)?.cancel()
        view.tag = null
        view.animate().cancel()
        view.alpha = 1f
        val cached = url?.let(memory::get)
        view.setImageBitmap(cached)
        if (url == null || cached != null) return
        view.tag = scope.launch {
            val bitmap = withContext(io) { fetch(url) } ?: return@launch
            memory.put(url, bitmap)
            view.alpha = 0f
            view.setImageBitmap(bitmap)
            view.animate().alpha(1f).setDuration(150)
        }
    }

    private fun fetch(url: String): Bitmap? = runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.setRequestProperty("Cache-Control", "max-stale=$STALE_SECONDS")
        conn.inputStream.use { BitmapFactory.decodeStream(it) }
    }.getOrNull()
}
