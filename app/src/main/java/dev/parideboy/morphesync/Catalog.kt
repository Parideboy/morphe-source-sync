package dev.parideboy.morphesync

import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.OffsetDateTime
import java.util.concurrent.atomic.AtomicInteger

const val BUNDLES_URL = "https://morphe-patches.software/data/bundles.json"
const val USER_AGENT = "Mozilla/5.0 morphe-source-sync"
private val CANDIDATE_BRANCHES = listOf("main", "master", "dev")

data class CatalogEntry(
    val repo: String,
    val source: String = "github",
    val branch: String? = null,
    val name: String? = null,
    val apps: List<String> = emptyList(),
    val avatar: String? = null,
    val patches: Int = 0,
    val stars: Int = 0,
    var url: String? = null,
    var ok: Boolean = false,
) {
    val owner: String get() = repo.substringBefore('/')
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: owner
}

/** Raw patches-bundle.json URL for a host/repo/branch. */
fun rawUrl(host: String, repo: String, branch: String): String {
    val owner = repo.substringBefore('/')
    val name = repo.substringAfter('/', repo)
    return when (host) {
        "gitlab" -> "https://gitlab.com/$owner/$name/-/raw/$branch/patches-bundle.json"
        "codeberg" -> "https://codeberg.org/$owner/$name/raw/branch/$branch/patches-bundle.json"
        else -> "https://raw.githubusercontent.com/$owner/$name/$branch/patches-bundle.json"
    }
}

/** ISO-8601 (may end in Z) -> epoch seconds; 0 when unparseable. */
fun parseTimestamp(stamp: String?): Long {
    val t = stamp?.trim().orEmpty()
    if (t.isEmpty()) return 0
    return runCatching { OffsetDateTime.parse(t).toInstant().epochSecond }
        .recoverCatching { Instant.parse(t).epochSecond }
        .getOrDefault(0)
}

fun httpGet(url: String, timeoutMs: Int = 25_000): String? {
    var conn: HttpURLConnection? = null
    try {
        conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            useCaches = false // the disk cache is for avatars; checks must be fresh
            setRequestProperty("User-Agent", USER_AGENT)
        }
        if (conn.responseCode !in 200..299) return null
        return conn.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
    } catch (e: Exception) {
        return null
    } finally {
        conn?.disconnect()
    }
}

/** (exists, created_at epoch) of a candidate bundle URL. */
private fun probe(url: String): Long? {
    val body = httpGet(url) ?: return null
    val meta = runCatching { JSONObject(body) }.getOrNull() ?: return null
    val stamp = if (meta.has("created_at")) meta.optString("created_at") else meta.optString("createdAt")
    return parseTimestamp(stamp)
}

fun candidateBranches(entry: CatalogEntry): List<String> {
    val out = ArrayList<String>(4)
    entry.branch?.takeIf { it.isNotBlank() }?.let { out.add(it) }
    for (b in CANDIDATE_BRANCHES) if (b !in out) out.add(b)
    return out
}

fun resolveOne(entry: CatalogEntry): CatalogEntry {
    val branches = candidateBranches(entry)
    var bestUrl: String? = null
    var bestTs = -1L
    for ((i, branch) in branches.withIndex()) {
        val url = rawUrl(entry.source, entry.repo, branch)
        val ts = probe(url)
        if (ts != null && ts > bestTs) {
            bestTs = ts
            bestUrl = url
        }
        if (ts != null && ts > 0 && i == 0) break // declared branch works and is timestamped
    }
    entry.url = bestUrl ?: rawUrl(entry.source, entry.repo, branches.first())
    entry.ok = bestUrl != null
    return entry
}

fun fetchCatalog(): List<CatalogEntry> {
    val body = httpGet(BUNDLES_URL, 30_000) ?: throw IllegalStateException("Cannot fetch $BUNDLES_URL")
    return parseCatalog(body)
}

/** Reads the site's bundles.json, or our own saved copy, which adds `url` and `ok`. */
fun parseCatalog(json: String): List<CatalogEntry> {
    val arr = JSONObject(json).getJSONArray("bundles")
    val out = ArrayList<CatalogEntry>(arr.length())
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val repo = o.optString("repo")
        if (!repo.contains('/')) continue
        out.add(
            CatalogEntry(
                repo = repo,
                source = o.optString("source").ifBlank { "github" },
                branch = o.optString("branch").ifBlank { null },
                name = o.optString("name").ifBlank { null },
                apps = o.optJSONArray("targetApps")?.let { apps ->
                    (0 until apps.length()).mapNotNull { k -> apps.optString(k).ifBlank { null } }
                }.orEmpty(),
                avatar = o.optString("avatarUrl").takeIf { it.startsWith("https://") },
                patches = o.optInt("patchCount"),
                stars = o.optInt("stars"),
                url = o.optString("url").ifBlank { null },
                ok = o.optBoolean("ok"),
            )
        )
    }
    return out
}

/** Inverse of [parseCatalog], for the copy shown when the app opens. */
fun catalogToJson(entries: List<CatalogEntry>): String {
    val arr = JSONArray()
    for (e in entries) {
        arr.put(
            JSONObject()
                .put("repo", e.repo)
                .put("source", e.source)
                .putOpt("branch", e.branch)
                .putOpt("name", e.name)
                .put("targetApps", JSONArray(e.apps))
                .putOpt("avatarUrl", e.avatar)
                .put("patchCount", e.patches)
                .put("stars", e.stars)
                .putOpt("url", e.url)
                .put("ok", e.ok)
        )
    }
    return JSONObject().put("bundles", arr).toString()
}

/** Probes every entry, 16 in flight, reporting (done, total). */
suspend fun resolveAll(
    entries: List<CatalogEntry>,
    onProgress: (Int, Int) -> Unit = { _, _ -> },
): List<CatalogEntry> {
    if (entries.isEmpty()) return entries
    val gate = Semaphore(16)
    val done = AtomicInteger(0)
    return coroutineScope {
        entries.map { entry ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    runCatching { resolveOne(entry) }
                        .onSuccess { onProgress(done.incrementAndGet(), entries.size) }
                        .getOrNull()
                }
            }
        }.awaitAll().filterNotNull()
    }
}

/** Every package name installed on this device. */
fun installedPackages(ctx: android.content.Context): Set<String> = runCatching {
    val pm = ctx.packageManager
    val pkgs = if (android.os.Build.VERSION.SDK_INT >= 33) {
        pm.getInstalledPackages(android.content.pm.PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        pm.getInstalledPackages(0)
    }
    pkgs.mapTo(HashSet()) { it.packageName }
}.getOrDefault(emptySet())

/**
 * Bundles whose target apps are installed. A bundle with no targetApps metadata is kept:
 * missing metadata must not look like "no installed target".
 */
fun onlyInstalled(entries: List<CatalogEntry>, installed: Set<String>): List<CatalogEntry> =
    entries.filter { e -> e.apps.isEmpty() || e.apps.any { it in installed } }

/** Stable fingerprint of the catalog's URL set, for the background change notice. */
fun catalogSignature(entries: List<CatalogEntry>): String =
    entries.mapNotNull { it.url }.sorted().joinToString("\n").hashCode().toString()

/** "just now", "5 min ago", "3 h ago", "2 days ago". */
fun ago(then: Long, now: Long = System.currentTimeMillis()): String {
    val minutes = (now - then) / 60_000
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 24 * 60 -> "${minutes / 60} h ago"
        minutes < 48 * 60 -> "yesterday"
        else -> "${minutes / (24 * 60)} days ago"
    }
}

/** 950 -> "950", 1240 -> "1.2k". */
fun shortCount(n: Int): String =
    if (n < 1000) n.toString() else "${n / 1000}.${n % 1000 / 100}k".replace(".0k", "k")
