package dev.parideboy.morphesync

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject

const val MANAGER_PACKAGE = "app.morphe.manager"
const val IMPORT_FILE_NAME = "morphe-settings-import.json"

data class ImportEntry(val name: String, val url: String, val sortKey: String)

/** Owner guess for a bundle URL of ours; used only for keep-only entries. */
fun ownerFromUrl(url: String): String {
    val parts = url.substringAfter("://").split('/').filter { it.isNotBlank() }
    if (parts.isEmpty()) return url
    val host = parts[0].lowercase()
    val seg = if (host.startsWith("raw.githubusercontent.com")) parts.getOrNull(1) else parts.getOrNull(0)
    return seg ?: url
}

/** "owner/repo" for a raw bundle URL, whichever host it came from. */
fun repoFromUrl(url: String): String {
    val parts = url.substringAfter("://").split('/').filter { it.isNotBlank() }
    val host = parts.firstOrNull()?.lowercase() ?: return url
    val seg = when {
        host.startsWith("raw.githubusercontent.com") -> parts.drop(1)
        host == "gitlab.com" -> parts.drop(1).filterNot { it == "-" || it == "raw" }
        host == "codeberg.org" -> parts.drop(1).filterNot { it == "raw" || it == "branch" }
        else -> parts.drop(1)
    }
    return if (seg.size >= 2) "${seg[0]}/${seg[1]}" else url
}

fun importEntries(resolved: List<CatalogEntry>, keep: List<String>): List<ImportEntry> {
    val out = LinkedHashMap<String, ImportEntry>()
    for (b in resolved) {
        val url = b.url ?: continue
        out[url.lowercase()] = ImportEntry(b.displayName, url, b.repo.lowercase())
    }
    for (raw in keep) {
        val url = raw.trim()
        if (url.isEmpty() || !url.startsWith("http")) continue
        out[url.lowercase()] = ImportEntry(ownerFromUrl(url), url, url.lowercase())
    }
    return out.values.sortedBy { it.sortKey }
}

/** Settings-import payload. No createdAt/updatedAt: Morphe rejects Z-suffixed timestamps. */
fun buildImportJson(entries: List<ImportEntry>, prerelease: Boolean = true): String {
    val bundles = JSONArray()
    entries.forEachIndexed { i, e ->
        bundles.put(
            JSONObject()
                .put("name", e.name)
                .put("source", e.url)
                .put("autoUpdate", true)
                .put("enabled", true)
                .put("sortOrder", 2000 + i)
                .put("prerelease", prerelease)
                .put("experimentalVersions", true)
        )
    }
    return JSONObject()
        .put("version", 1)
        .put("settings", JSONObject().put("customBundles", bundles))
        .toString(2)
}

/** Writes Download/morphe-settings-import.json via MediaStore, replacing the previous one. */
fun writeImportFile(ctx: Context, content: String): Uri? {
    val resolver = ctx.contentResolver
    val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val relative = Environment.DIRECTORY_DOWNLOADS + "/"
    val bytes = content.toByteArray(Charsets.UTF_8)
    val where = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"

    val existing = runCatching {
        resolver.query(
            collection, arrayOf(MediaStore.MediaColumns._ID), where,
            arrayOf(IMPORT_FILE_NAME, relative), null
        )?.use { if (it.moveToFirst()) it.getLong(0) else null }
    }.getOrNull()

    if (existing != null) {
        val uri = ContentUris.withAppendedId(collection, existing)
        resolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
        return uri
    }

    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, IMPORT_FILE_NAME)
        put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
        put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(collection, values) ?: return null
    resolver.openOutputStream(uri)?.use { it.write(bytes) }
    values.clear()
    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
    resolver.update(uri, values, null, null)
    return uri
}

/** Deep link into Morphe Manager for one catalog entry. */
fun addSourceIntent(entry: CatalogEntry): Intent? {
    val link = entry.deepLink ?: return null
    return Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(MANAGER_PACKAGE)
}

/** Name MediaStore actually gave the file (it appends " (1)" when it can't reuse ours). */
fun displayName(ctx: Context, uri: Uri): String = runCatching {
    ctx.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }
}.getOrNull() ?: IMPORT_FILE_NAME

fun managerInstalled(ctx: Context): Boolean = runCatching {
    ctx.packageManager.getLaunchIntentForPackage(MANAGER_PACKAGE) != null
}.getOrDefault(false)

fun openManagerIntent(ctx: Context): Intent? =
    ctx.packageManager.getLaunchIntentForPackage(MANAGER_PACKAGE)
