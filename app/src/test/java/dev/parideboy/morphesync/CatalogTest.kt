package dev.parideboy.morphesync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogTest {

    @Test
    fun onlyInstalledKeepsUnknownTargetsAndMatchesPackages() {
        val installed = setOf("com.android.chrome")
        val entries = listOf(
            CatalogEntry("a/chrome", apps = listOf("com.android.chrome")),
            CatalogEntry("a/other", apps = listOf("com.example.missing")),
            CatalogEntry("a/unknown", apps = emptyList()),
        )
        val kept = onlyInstalled(entries, installed).map { it.repo }
        assertEquals(listOf("a/chrome", "a/unknown"), kept)
    }

    @Test
    fun onlyInstalledKeepsBundleWhenAnyTargetIsInstalled() {
        val entries = listOf(
            CatalogEntry("a/multi", apps = listOf("com.a", "com.b")),
        )
        assertEquals(1, onlyInstalled(entries, setOf("com.b")).size)
    }

    @Test
    fun rawUrlPerHost() {
        assertTrue(rawUrl("github", "o/r", "main").startsWith("https://raw.githubusercontent.com/o/r/main/"))
        assertTrue(rawUrl("gitlab", "o/r", "dev").contains("/-/raw/dev/"))
        assertTrue(rawUrl("codeberg", "o/r", "main").contains("/raw/branch/main/"))
    }

    @Test
    fun repoFromUrlStripsHostAndPath() {
        assertEquals("o/r", repoFromUrl("https://raw.githubusercontent.com/o/r/main/patches-bundle.json"))
        assertEquals("o/r", repoFromUrl("https://gitlab.com/o/r/-/raw/main/patches-bundle.json"))
        assertEquals("o/r", repoFromUrl("https://codeberg.org/o/r/raw/branch/main/patches-bundle.json"))
    }

    @Test
    fun parseTimestampHandlesZAndOffsets() {
        assertEquals(0L, parseTimestamp(null))
        assertEquals(0L, parseTimestamp("nonsense"))
        assertTrue(parseTimestamp("2024-05-01T10:00:00Z") > 0)
        assertTrue(parseTimestamp("2024-05-01T10:00:00+02:00") > 0)
    }

    @Test
    fun candidateBranchesKeepsDeclaredBranchFirst() {
        val branches = candidateBranches(CatalogEntry("o/r", branch = "mybranch"))
        assertEquals("mybranch", branches.first())
        assertFalse(branches.contains("dev") && branches.indexOf("dev") == 0)
    }

    @Test
    fun signatureChangesWithUrlSet() {
        val a = listOf(CatalogEntry("o/a", url = "https://x/a"), CatalogEntry("o/b", url = "https://x/b"))
        val b = listOf(CatalogEntry("o/b", url = "https://x/b"), CatalogEntry("o/a", url = "https://x/a"))
        val c = listOf(CatalogEntry("o/a", url = "https://x/a"))
        assertEquals(catalogSignature(a), catalogSignature(b))
        assertFalse(catalogSignature(a) == catalogSignature(c))
    }

    @Test
    fun importEntriesMergesCatalogAndKeepList() {
        val catalog = listOf(CatalogEntry("o/a", name = "Alpha", url = "https://raw.githubusercontent.com/o/a/main/patches-bundle.json", ok = true))
        val keep = listOf("https://raw.githubusercontent.com/me/mine/main/patches-bundle.json")
        val entries = importEntries(catalog, keep)
        assertEquals(2, entries.size)
        assertTrue(entries.any { it.name == "Alpha" })
        assertTrue(entries.any { it.name == "me" && it.url.contains("me/mine") })
    }

    @Test
    fun importEntriesIgnoresDuplicateUrlsAndNonHttp() {
        val url = "https://raw.githubusercontent.com/o/a/main/patches-bundle.json"
        val catalog = listOf(CatalogEntry("o/a", name = "Alpha", url = url, ok = true))
        val entries = importEntries(catalog, listOf(url, "not-a-url"))
        assertEquals(1, entries.size)
    }

    @Test
    fun importEntriesSkipsUnresolvedCatalogEntries() {
        val catalog = listOf(CatalogEntry("o/none", url = null), CatalogEntry("o/a", url = "https://x/a"))
        val entries = importEntries(catalog, emptyList())
        assertEquals(1, entries.size)
        assertEquals("https://x/a", entries[0].url)
    }
}
