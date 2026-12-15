package dev.parideboy.morphesync

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
    val deepLink: String? = null,
    val apps: List<String> = emptyList(),
    var url: String? = null,
    var ok: Boolean = false,
) {
    val owner: String get() = repo.substringBefore('/')
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: owner
}

data class Resolved(
    val catalog: List<CatalogEntry>,
    val added: List<CatalogEntry>,
    val removed: List<String>,
)

/** Raw patches-bundle.json URL for a host/repo/branch. Mirrors tools/morphe_sources.py. */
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
    val arr = JSONObject(body).getJSONArray("bundles")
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
                deepLink = o.optString("deepLink").ifBlank { null },
                apps = o.optJSONArray("targetApps")?.let { arr ->
                    (0 until arr.length()).mapNotNull { i -> arr.optString(i).ifBlank { null } }
                }.orEmpty(),
            )
        )
    }
    return out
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

/**
 * added = catalog - synced, removed = synced - catalog. URLs compared lowercased.
 * A catalog entry whose probe failed keeps the URL it was synced with: a timeout or rate
 * limit must never read as "left the catalog", or a Replace import would delete it.
 */
fun diff(bundles: List<CatalogEntry>, synced: Set<String>): Resolved {
    val syncedByKey = synced.associateBy { it.lowercase() }
    val ok = bundles.mapNotNull { e ->
        if (e.ok && e.url != null) e
        else candidateBranches(e)
            .firstNotNullOfOrNull { syncedByKey[rawUrl(e.source, e.repo, it).lowercase()] }
            ?.let { e.copy(url = it, ok = true) }
    }.distinctBy { it.url!!.lowercase() }
    val catalogKeys = ok.map { it.url!!.lowercase() }.toSet()
    val syncedKeys = synced.map { it.lowercase() }.toSet()
    return Resolved(
        catalog = ok,
        added = ok.filter { it.url!!.lowercase() !in syncedKeys },
        removed = synced.filter { it.lowercase() !in catalogKeys }.sorted(),
    )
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
