package dev.parideboy.morphesync

import android.content.Context
import androidx.core.content.edit

/** Persisted state: synced baseline, keep list, toggles, last-check stamp. */
object Store {
    private const val FILE = "morphe-sync"

    private fun p(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun synced(ctx: Context): Set<String> =
        p(ctx).getStringSet("synced", emptySet())?.toSet() ?: emptySet()

    fun setSynced(ctx: Context, urls: Collection<String>) {
        p(ctx).edit { putStringSet("synced", urls.toSet()) }
    }

    fun addSynced(ctx: Context, urls: Collection<String>) {
        setSynced(ctx, synced(ctx) + urls)
    }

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

    fun catalogCount(ctx: Context): Int = p(ctx).getInt("lastCatalogCount", 0)

    fun setCatalogCount(ctx: Context, value: Int) {
        p(ctx).edit { putInt("lastCatalogCount", value) }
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
