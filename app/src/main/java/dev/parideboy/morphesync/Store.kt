package dev.parideboy.morphesync

import android.content.Context
import androidx.core.content.edit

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

    fun setLastCheck(ctx: Context, value: Long) {
        p(ctx).edit { putLong("lastCheck", value) }
    }

    fun lastWrite(ctx: Context): Long = p(ctx).getLong("lastWrite", 0)

    fun setLastWrite(ctx: Context, value: Long) {
        p(ctx).edit { putLong("lastWrite", value) }
    }

    fun catalogCount(ctx: Context): Int = p(ctx).getInt("lastCatalogCount", 0)

    fun setCatalogCount(ctx: Context, value: Int) {
        p(ctx).edit { putInt("lastCatalogCount", value) }
    }

    fun signature(ctx: Context): String = p(ctx).getString("signature", "") ?: ""

    fun setSignature(ctx: Context, value: String) {
        p(ctx).edit { putString("signature", value) }
    }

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
