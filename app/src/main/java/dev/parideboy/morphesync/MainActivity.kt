package dev.parideboy.morphesync

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.CollapsingToolbarLayout
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.listitem.ListItemLayout
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {
    private lateinit var collapsing: CollapsingToolbarLayout
    private lateinit var checkItem: MenuItem
    private lateinit var progress: LinearProgressIndicator
    private lateinit var emptyState: TextView
    private lateinit var syncBtn: ExtendedFloatingActionButton
    private val sourceAdapter by lazy { SourceAdapter(lifecycleScope, ::copySource) }

    private var busy = false
    private var failed = false
    private var resolved: List<CatalogEntry>? = null
    private var installed: Set<String> = emptySet()
    private var scopeInstalled = false

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        collapsing = findViewById(R.id.collapsing)
        progress = findViewById(R.id.progress)
        emptyState = findViewById(R.id.emptyState)
        syncBtn = findViewById(R.id.syncBtn)
        syncBtn.setOnClickListener { writeImport() }

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        checkItem = toolbar.menu.findItem(R.id.actionCheck)
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.actionCheck -> runCheck()
                R.id.actionSettings -> openSettings()
            }
            true
        }

        val sourceList = findViewById<RecyclerView>(R.id.sourceList)
        sourceList.adapter = sourceAdapter
        sourceList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0) syncBtn.shrink() else if (dy < 0) syncBtn.extend()
            }
        })

        // Edge-to-edge: the list scrolls under the navigation bar and clears the floating button.
        val appBar = findViewById<View>(R.id.appBar)
        val side = resources.getDimensionPixelSize(R.dimen.screen_margin)
        val fabSpace = resources.getDimensionPixelSize(R.dimen.fab_space)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            appBar.updatePadding(top = bars.top, left = bars.left, right = bars.right)
            sourceList.updatePadding(
                left = side + bars.left, right = side + bars.right, bottom = fabSpace + bars.bottom
            )
            syncBtn.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = side + bars.bottom
                rightMargin = side + bars.right
            }
            WindowInsetsCompat.CONSUMED
        }

        scopeInstalled = Store.onlyInstalled(this)
        val scopeGroup = findViewById<MaterialButtonToggleGroup>(R.id.scopeGroup)
        scopeGroup.check(if (scopeInstalled) R.id.scopeInstalled else R.id.scopeAll)
        scopeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            scopeInstalled = checkedId == R.id.scopeInstalled
            Store.setOnlyInstalled(this, scopeInstalled)
            render()
        }
    }

    /**
     * Opens on the last saved list and checks by itself only when there is none. Runs on every
     * return to the app, so it also picks up the daily check's list and newly installed apps.
     */
    override fun onStart() {
        super.onStart()
        lifecycleScope.launch {
            val (saved, pkgs) = withContext(Dispatchers.IO) {
                Store.savedCatalog(this@MainActivity) to installedPackages(this@MainActivity)
            }
            if (busy) return@launch
            resolved = saved ?: resolved
            installed = pkgs
            if (resolved == null) runCheck() else render()
        }
    }

    private fun snack(message: String) =
        Snackbar.make(findViewById(R.id.root), message, Snackbar.LENGTH_SHORT)
            .apply { if (syncBtn.isVisible) anchorView = syncBtn }
            .show()

    private fun runCheck() {
        if (busy) return
        busy = true
        failed = false
        progress.setProgressCompat(0, false)
        render()
        lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val all = resolveAll(fetchCatalog()) { done, total ->
                        runOnUiThread {
                            if (!busy) return@runOnUiThread
                            progress.setProgressCompat(done * 100 / total.coerceAtLeast(1), true)
                            collapsing.subtitle = getString(R.string.checking_progress, done, total)
                        }
                    }
                    Store.saveCheck(this@MainActivity, all)
                    all to installedPackages(this@MainActivity)
                }
            }
            busy = false
            outcome.onFailure {
                failed = true
                snack(getString(R.string.check_failed))
            }.onSuccess { (all, pkgs) ->
                resolved = all
                installed = pkgs
            }
            render()
        }
    }

    /** Entries in the current scope, or null before the first check. */
    private fun scopedEntries(): List<CatalogEntry>? {
        val all = resolved ?: return null
        return if (scopeInstalled) onlyInstalled(all, installed) else all
    }

    private fun render() {
        val scoped = scopedEntries()
        checkItem.isEnabled = !busy
        progress.isVisible = busy
        collapsing.subtitle = when {
            busy -> getString(R.string.checking)
            scoped == null -> getString(R.string.status_never)
            else -> status(scoped)
        }
        val rows = scoped.orEmpty().map(::toRow).sortedBy { it.name.lowercase() }
        sourceAdapter.submitList(rows)
        emptyState.isVisible = rows.isEmpty()
        emptyState.setText(
            when {
                scoped != null -> R.string.empty_none
                failed -> R.string.empty_failed
                else -> R.string.empty_first_check
            }
        )
        if (rows.isNotEmpty() && !busy) syncBtn.show() else syncBtn.hide()
    }

    private fun status(scoped: List<CatalogEntry>): String {
        val count = resources.getQuantityString(R.plurals.sources, scoped.size, scoped.size)
        val line = getString(R.string.status, count, ago(Store.lastCheck(this)))
        val unreachable = scoped.count { !it.ok }
        return if (unreachable == 0) line else getString(R.string.status_unreachable, line, unreachable)
    }

    private fun toRow(e: CatalogEntry) = SourceRow(
        name = e.displayName,
        repo = e.repo,
        url = e.url.orEmpty(),
        details = listOfNotNull(
            getString(R.string.no_target).takeIf { _ -> e.apps.isEmpty() },
            resources.getQuantityString(R.plurals.patches, e.patches, e.patches),
            getString(R.string.stars, shortCount(e.stars)).takeIf { _ -> e.stars > 0 },
            e.repo.substringAfter('/'),
        ).joinToString(" \u00b7 "),
        avatar = e.avatar,
        onPhone = e.apps.any { it in installed },
    )

    private fun writeImport() {
        val scoped = scopedEntries() ?: return
        if (scoped.isEmpty()) return
        val entries = importEntries(scoped, Store.keepList(this))
        val uri = writeImportFile(this, buildImportJson(entries, Store.prerelease(this)))
        if (uri == null) {
            snack(getString(R.string.import_write_failed, IMPORT_FILE_NAME))
            return
        }
        Store.setLastWrite(this, System.currentTimeMillis())
        showImportSheet(displayName(this, uri), entries.size)
    }

    private fun showImportSheet(file: String, count: Int) {
        val sheet = sheet(R.layout.sheet_import)
        sheet.findViewById<TextView>(R.id.importSummary)!!.text = getString(
            R.string.import_summary,
            resources.getQuantityString(R.plurals.sources, count, count),
            getString(if (Store.prerelease(this)) R.string.prerelease_on else R.string.prerelease_off),
            file,
        )
        sheet.findViewById<TextView>(R.id.step2)!!.text = getString(R.string.import_step2, file)
        sheet.findViewById<View>(R.id.openMorphe)!!.setOnClickListener {
            sheet.dismiss()
            openMorphe()
        }
        sheet.show()
    }

    /** A fully expanded bottom sheet whose `group` children read as one segmented list. */
    private fun sheet(layout: Int): BottomSheetDialog {
        val sheet = BottomSheetDialog(this)
        sheet.setContentView(layout)
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.behavior.skipCollapsed = true
        val group = sheet.findViewById<ViewGroup>(R.id.group)!!
        group.children.forEachIndexed { i, item ->
            (item as ListItemLayout).updateAppearance(i, group.childCount)
        }
        return sheet
    }

    private fun openMorphe() {
        val i = openManagerIntent(this)
        if (i == null) snack(getString(R.string.manager_not_installed)) else startActivity(i)
    }

    private fun openSettings() {
        val sheet = sheet(R.layout.sheet_settings)
        val prerelease = sheet.findViewById<MaterialSwitch>(R.id.switchPrerelease)!!
        val daily = sheet.findViewById<MaterialSwitch>(R.id.switchDaily)!!
        val keep = sheet.findViewById<TextInputEditText>(R.id.keepEdit)!!

        val written = Store.lastWrite(this)
        sheet.findViewById<TextView>(R.id.lastWrite)!!.text =
            if (written > 0) getString(R.string.last_write, ago(written))
            else getString(R.string.last_write_never)

        prerelease.isChecked = Store.prerelease(this)
        prerelease.setOnCheckedChangeListener { _, checked -> Store.setPrerelease(this, checked) }
        sheet.findViewById<View>(R.id.rowPrerelease)!!.setOnClickListener { prerelease.toggle() }

        daily.isChecked = Store.dailyJob(this)
        daily.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                askNotifications()
                SyncWorker.schedule(this)
            } else {
                SyncWorker.cancel(this)
            }
            Store.setDailyJob(this, checked)
        }
        sheet.findViewById<View>(R.id.rowDaily)!!.setOnClickListener { daily.toggle() }

        keep.setText(Store.keep(this))
        keep.doAfterTextChanged { Store.setKeep(this, it?.toString() ?: "") }
        sheet.show()
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** Tapping a row copies the bundle URL, which is what an import file needs. */
    private fun copySource(row: SourceRow) {
        val clip = getSystemService(ClipboardManager::class.java) ?: return
        clip.setPrimaryClip(ClipData.newPlainText(row.name, row.url))
        snack(getString(R.string.copied, row.repo))
    }
}
