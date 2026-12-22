package dev.parideboy.morphesync

import android.content.Context
import android.util.AtomicFile
import androidx.core.content.edit
import java.io.File
import java.io.IOException

/** Persisted state: keep list, toggles, timestamps, catalog fingerprint. */
object Store {
    private const val FILE = "morphe-sync"

    private fun p(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun keep(ctx: Context): String = p(ctx).getString("keep", "") ?: ""

    fun keepList(ctx: Context): List<String> =
        keep(ctx).split('\n').map { it.trim() }.filter { it.startsWith("http") }

    fun setKeep(ctx: Context, value: String) {
        p(ctx).edit { putString("keep", value) }
    }

    fun lastCheck(ctx: Context): Long = p(ctx).getLong("lastCheck", 0)

    /** Saves a finished check: the list itself, when it ran, and its fingerprint. */
    fun saveCheck(ctx: Context, entries: List<CatalogEntry>) {
        val file = AtomicFile(File(ctx.filesDir, "catalog.json"))
        val out = file.startWrite()
        try {
            out.write(catalogToJson(entries).toByteArray())
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            throw e
        }
        p(ctx).edit {
            putLong("lastCheck", System.currentTimeMillis())
            putString("signature", catalogSignature(entries))
        }
    }

    /** The list from the last check, or null when there is none to show. */
    fun savedCatalog(ctx: Context): List<CatalogEntry>? = runCatching {
        parseCatalog(String(AtomicFile(File(ctx.filesDir, "catalog.json")).readFully()))
    }.getOrNull()?.ifEmpty { null }

    fun lastWrite(ctx: Context): Long = p(ctx).getLong("lastWrite", 0)

    fun setLastWrite(ctx: Context, value: Long) {
        p(ctx).edit { putLong("lastWrite", value) }
    }

    fun signature(ctx: Context): String = p(ctx).getString("signature", "") ?: ""

    fun prerelease(ctx: Context): Boolean = p(ctx).getBoolean("prerelease", true)

    fun setPrerelease(ctx: Context, value: Boolean) {
        p(ctx).edit { putBoolean("prerelease", value) }
    }

    fun onlyInstalled(ctx: Context): Boolean = p(ctx).getBoolean("onlyInstalled", false)

    fun setOnlyInstalled(ctx: Context, value: Boolean) {
        p(ctx).edit { putBoolean("onlyInstalled", value) }
    }

    fun dailyJob(ctx: Context): Boolean = p(ctx).getBoolean("dailyJob", false)

    fun setDailyJob(ctx: Context, value: Boolean) {
        p(ctx).edit { putBoolean("dailyJob", value) }
    }
}
