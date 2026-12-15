package dev.parideboy.morphesync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiffTest {

    private fun entry(repo: String, url: String?, ok: Boolean = true) =
        CatalogEntry(repo = repo, url = url, ok = ok)

    @Test
    fun addedAndRemovedAreRelativeToBaseline() {
        val synced = setOf("https://raw.githubusercontent.com/a/one/main/patches-bundle.json")
        val catalog = listOf(
            entry("a/one", "https://raw.githubusercontent.com/a/one/main/patches-bundle.json"),
            entry("a/two", "https://raw.githubusercontent.com/a/two/main/patches-bundle.json"),
        )
        val res = diff(catalog, synced)
        assertEquals(listOf("a/two"), res.added.map { it.repo })
        assertTrue(res.removed.isEmpty())
    }

    @Test
    fun failedProbeKeepsTheUrlItWasSyncedWith() {
        // A timeout must never read as "left the catalog": Replace would delete it.
        val url = "https://raw.githubusercontent.com/a/one/main/patches-bundle.json"
        val res = diff(listOf(entry("a/one", url, ok = false)), setOf(url))
        assertEquals(1, res.catalog.size)
        assertEquals(url, res.catalog[0].url)
        assertTrue(res.removed.isEmpty())
    }

    @Test
    fun bundleMissingFromCatalogIsRemoved() {
        val gone = "https://raw.githubusercontent.com/a/gone/main/patches-bundle.json"
        val res = diff(listOf(entry("a/one", "https://raw.githubusercontent.com/a/one/main/patches-bundle.json")), setOf(gone))
        assertEquals(listOf(gone), res.removed)
    }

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
}
