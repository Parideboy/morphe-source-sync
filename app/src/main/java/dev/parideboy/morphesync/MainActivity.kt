package dev.parideboy.morphesync

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var appBar: AppBarLayout
    private lateinit var scroll: android.view.View
    private lateinit var statCount: TextView
    private lateinit var statLabel: TextView
    private lateinit var statCheck: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var diffCard: MaterialCardView
    private lateinit var importCard: MaterialCardView
    private lateinit var instructions: TextView
    private lateinit var warn: TextView
    private lateinit var checkBtn: MaterialButton
    private lateinit var syncBtn: MaterialButton
    private lateinit var openBtn: MaterialButton
    private lateinit var importedBtn: MaterialButton
    private lateinit var keepEdit: TextInputEditText
    private lateinit var prereleaseSwitch: MaterialSwitch
    private lateinit var installedSwitch: MaterialSwitch
    private lateinit var dailySwitch: MaterialSwitch
    private lateinit var chipAdded: Chip
    private lateinit var chipRemoved: Chip
    private lateinit var sourceList: RecyclerView
    private lateinit var diffEmpty: TextView
    private lateinit var diffHint: TextView
    private val sourceAdapter = SourceAdapter(::copySource)

    private var busy = false
    private var lastResolved: Resolved? = null
    /** URLs in the import file last written; "I imported it" marks exactly these. */
    private var written: List<String>? = null
    private var pending = mutableListOf<CatalogEntry>()
    private var pendingIndex = 0
    private var chainFired = false

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        appBar = findViewById(R.id.appBar)
        scroll = findViewById(R.id.scroll)
        statCount = findViewById(R.id.statCount)
        statLabel = findViewById(R.id.statLabel)
        statCheck = findViewById(R.id.statCheck)
        progress = findViewById(R.id.progress)
        diffCard = findViewById(R.id.diffCard)
        importCard = findViewById(R.id.importCard)
        instructions = findViewById(R.id.instructions)
        warn = findViewById(R.id.warn)
        checkBtn = findViewById(R.id.checkBtn)
        syncBtn = findViewById(R.id.syncBtn)
        openBtn = findViewById(R.id.openBtn)
        importedBtn = findViewById(R.id.importedBtn)
        keepEdit = findViewById(R.id.keepEdit)
        prereleaseSwitch = findViewById(R.id.switchPrerelease)
        installedSwitch = findViewById(R.id.switchInstalled)
        dailySwitch = findViewById(R.id.switchDaily)
        chipAdded = findViewById(R.id.chipAdded)
        chipRemoved = findViewById(R.id.chipRemoved)
        sourceList = findViewById(R.id.sourceList)
        diffEmpty = findViewById(R.id.diffEmpty)
        diffHint = findViewById(R.id.diffHint)
        sourceList.adapter = sourceAdapter

        // Edge-to-edge: bars on the shell, keyboard on the content.
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            appBar.updatePadding(top = bars.top, left = bars.left, right = bars.right)
            scroll.updatePadding(left = bars.left, right = bars.right, bottom = maxOf(bars.bottom, ime))
            insets
        }

        checkBtn.setOnClickListener { runCheck() }
        syncBtn.setOnClickListener { startSync() }
        openBtn.setOnClickListener {
            val i = openManagerIntent(this)
            if (i == null) snack(getString(R.string.manager_not_installed)) else startActivity(i)
        }
        importedBtn.setOnClickListener { markImported() }

        keepEdit.setText(Store.keep(this))
        keepEdit.doAfterTextChanged { Store.setKeep(this, it?.toString() ?: "") }

        prereleaseSwitch.isChecked = Store.prerelease(this)
        prereleaseSwitch.setOnCheckedChangeListener { _, checked ->
            Store.setPrerelease(this, checked)
        }

        installedSwitch.isChecked = Store.onlyInstalled(this)
        installedSwitch.setOnCheckedChangeListener { _, checked ->
            Store.setOnlyInstalled(this, checked)
            // The last diff was computed for the other scope: drop it.
            lastResolved = null
            clearDiff()
            statCheck.text = getString(R.string.scope_changed)
        }

        dailySwitch.isChecked = Store.dailyJob(this)
        dailySwitch.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                askNotifications()
                SyncWorker.schedule(this)
            } else {
                SyncWorker.cancel(this)
            }
            Store.setDailyJob(this, checked)
        }

        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        warn.isVisible = !managerInstalled(this)
        if (chainFired) {
            chainFired = false
            if (pendingIndex < pending.size) fireNext() else finishChain()
        }
    }

    private fun snack(message: String) =
        Snackbar.make(findViewById(R.id.root), message, Snackbar.LENGTH_SHORT).show()

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun refreshStatus(resolvedCount: Int? = null, unreachable: Int? = null, total: Int? = null) {
        val count = total ?: Store.catalogCount(this)
        val stamp = Store.lastCheck(this).takeIf { it > 0 }
            ?.let { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(it)) }
            ?: getString(R.string.never)
        val line = StringBuilder(getString(R.string.last_check, stamp))
        if (resolvedCount != null) {
            line.append(" \u00b7 ").append(getString(R.string.last_check_detail, resolvedCount))
            val bad = unreachable ?: 0
            if (bad > 0) {
                line.append(" \u00b7 ").append(getString(R.string.last_check_unreachable, bad))
            }
        }
        statCount.text = if (count > 0) count.toString() else getString(R.string.dash)
        statLabel.setText(
            if (Store.onlyInstalled(this)) R.string.bundles_scoped else R.string.bundles_in_catalog
        )
        statCheck.text = line
    }

    private fun setBusy(on: Boolean) {
        busy = on
        checkBtn.isEnabled = !on
        syncBtn.isEnabled = !on
        progress.isVisible = on
        if (!on) {
            progress.isIndeterminate = false
            progress.setProgressCompat(0, false)
        }
    }

    private fun runCheck(thenSync: Boolean = false) {
        if (busy) return
        setBusy(true)
        progress.isIndeterminate = false
        progress.setProgressCompat(0, false)
        clearDiff()
        lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val entries = fetchCatalog()
                    val all = resolveAll(entries) { done, total ->
                        runOnUiThread {
                            progress.isIndeterminate = false
                            progress.setProgressCompat(done * 100 / total.coerceAtLeast(1), true)
                        }
                    }
                    val scoped = if (Store.onlyInstalled(this@MainActivity)) {
                        onlyInstalled(all, installedPackages(this@MainActivity))
                    } else all
                    Triple(entries.size, all.count { it.ok }, diff(scoped, Store.synced(this@MainActivity)))
                }
            }
            setBusy(false)
            outcome.onFailure { e ->
                statCheck.text = getString(R.string.check_failed, e.message ?: e.toString())
            }.onSuccess { (total, ok, res) ->
                lastResolved = res
                Store.setLastCheck(this@MainActivity, System.currentTimeMillis())
                Store.setCatalogCount(this@MainActivity, total)
                refreshStatus(res.catalog.size, total - ok, res.catalog.size)
                render(res)
                if (thenSync) startSync()
            }
        }
    }

    private fun clearDiff() {
        diffCard.isVisible = false
        sourceAdapter.submitList(emptyList())
    }

    private fun render(res: Resolved) {
        diffCard.isVisible = true
        val rows = res.added.sortedBy { it.repo.lowercase() }
            .map { SourceRow(it.displayName, it.repo, it.url.orEmpty(), gone = false) } +
            res.removed.sorted().map { url ->
                SourceRow(repoFromUrl(url), repoFromUrl(url), url, gone = true)
            }
        chipAdded.text = getString(R.string.chip_added, res.added.size)
        chipAdded.isVisible = res.added.isNotEmpty()
        chipRemoved.text = getString(R.string.chip_removed, res.removed.size)
        chipRemoved.isVisible = res.removed.isNotEmpty()
        diffEmpty.isVisible = rows.isEmpty()
        diffHint.isVisible = rows.isNotEmpty()
        sourceAdapter.submitList(rows)
    }

    /** Tapping a row copies the bundle URL, which is what an import file needs. */
    private fun copySource(row: SourceRow) {
        val clip = getSystemService(ClipboardManager::class.java) ?: return
        clip.setPrimaryClip(ClipData.newPlainText(row.name, row.source))
        snack(getString(R.string.copied, row.repo))
    }

    private fun startSync() {
        val res = lastResolved
        if (res == null) {
            runCheck(thenSync = true)
            return
        }
        val synced = Store.synced(this)
        val added = res.added
        if (synced.isNotEmpty() && res.removed.isEmpty() && added.size in 1..5 &&
            added.all { it.deepLink != null }
        ) {
            beginDeepLinks(added)
        } else {
            writeImport(res)
        }
    }

    private fun beginDeepLinks(links: List<CatalogEntry>) {
        pending = links.toMutableList()
        pendingIndex = 0
        fireNext()
    }

    private fun fireNext() {
        if (pendingIndex >= pending.size) {
            finishChain()
            return
        }
        val entry = pending[pendingIndex]
        pendingIndex++
        statCheck.text = getString(R.string.adding_progress, pendingIndex, pending.size)
        val intent = addSourceIntent(entry)
        if (intent == null) {
            fireNext()
            return
        }
        entry.url?.let { Store.addSynced(this, listOf(it)) }
        chainFired = true
        try {
            startActivity(intent)
        } catch (e: Exception) {
            chainFired = false
            finishChain()
        }
    }

    private fun finishChain() {
        pending = mutableListOf()
        pendingIndex = 0
        chainFired = false
        statCheck.text = getString(R.string.links_sent)
    }

    private fun writeImport(res: Resolved) {
        val entries = importEntries(res.catalog, Store.keepList(this))
        val uri = writeImportFile(this, buildImportJson(entries, Store.prerelease(this)))
        importCard.isVisible = true
        if (uri == null) {
            instructions.text = getString(R.string.import_write_failed, IMPORT_FILE_NAME)
            openBtn.isVisible = false
            importedBtn.isVisible = false
            return
        }
        val file = displayName(this, uri)
        val pre = getString(
            if (Store.prerelease(this)) R.string.prerelease_on else R.string.prerelease_off
        )
        instructions.text =
            getString(R.string.import_written, file, entries.size, pre) +
            "\n\n" + getString(R.string.import_help, file)
        written = entries.map { it.url }
        openBtn.isVisible = true
        importedBtn.isVisible = true
    }

    private fun markImported() {
        val urls = written ?: return
        Store.setSynced(this, urls)
        openBtn.isVisible = false
        importedBtn.isVisible = false
        instructions.text = getString(R.string.import_marked, urls.size)
        snack(getString(R.string.synced_sources, urls.size))
    }
}
