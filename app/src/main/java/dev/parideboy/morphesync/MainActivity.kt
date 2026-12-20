package dev.parideboy.morphesync

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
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
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
    private lateinit var wrapper: View
    private lateinit var statCount: TextView
    private lateinit var statLabel: TextView
    private lateinit var statCheck: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var scopeGroup: MaterialButtonToggleGroup
    private lateinit var sourceList: RecyclerView
    private lateinit var emptyState: TextView
    private lateinit var checkBtn: MaterialButton
    private lateinit var syncBtn: MaterialButton
    private val sourceAdapter = SourceAdapter(::copySource)

    private var busy = false
    private var resolved: List<CatalogEntry>? = null
    private var installed: Set<String> = emptySet()
    private var unreachable = 0
    private var scopeInstalled = false

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        appBar = findViewById(R.id.appBar)
        wrapper = findViewById(R.id.wrapper)
        statCount = findViewById(R.id.statCount)
        statLabel = findViewById(R.id.statLabel)
        statCheck = findViewById(R.id.statCheck)
        progress = findViewById(R.id.progress)
        scopeGroup = findViewById(R.id.scopeGroup)
        sourceList = findViewById(R.id.sourceList)
        emptyState = findViewById(R.id.emptyState)
        checkBtn = findViewById(R.id.checkBtn)
        syncBtn = findViewById(R.id.syncBtn)
        sourceList.adapter = sourceAdapter

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.actionSettings) openSettings()
            true
        }

        // Edge-to-edge: bars on the shell, keyboard on the content.
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            appBar.updatePadding(top = bars.top, left = bars.left, right = bars.right)
            wrapper.updatePadding(left = bars.left, right = bars.right, bottom = maxOf(bars.bottom, ime))
            insets
        }

        scopeInstalled = Store.onlyInstalled(this)
        scopeGroup.check(if (scopeInstalled) R.id.scopeInstalled else R.id.scopeAll)
        scopeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val next = checkedId == R.id.scopeInstalled
            if (next == scopeInstalled) return@addOnButtonCheckedListener
            scopeInstalled = next
            Store.setOnlyInstalled(this, next)
            render()
        }

        checkBtn.setOnClickListener { runCheck() }
        syncBtn.setOnClickListener { writeImport() }

        refreshStatus()
        render()
    }

    private fun snack(message: String) =
        Snackbar.make(findViewById(R.id.root), message, Snackbar.LENGTH_SHORT).show()

    private fun stamp(millis: Long): String {
        if (millis <= 0) return getString(R.string.never)
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
    }

    private fun refreshStatus() {
        val line = StringBuilder(getString(R.string.last_check, stamp(Store.lastCheck(this))))
        if (unreachable > 0) {
            line.append(" \u00b7 ").append(getString(R.string.last_check_unreachable, unreachable))
        }
        val lastWrite = Store.lastWrite(this)
        if (lastWrite > 0) {
            line.append('\n').append(getString(R.string.last_write, stamp(lastWrite)))
        }
        statCheck.text = line
    }

    private fun setBusy(on: Boolean) {
        busy = on
        checkBtn.isEnabled = !on
        progress.isVisible = on
        if (!on) {
            progress.isIndeterminate = false
            progress.setProgressCompat(0, false)
        }
        render()
    }

    private fun runCheck() {
        if (busy) return
        setBusy(true)
        progress.isIndeterminate = false
        progress.setProgressCompat(0, false)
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
                    Triple(all, installedPackages(this@MainActivity), entries.size - all.count { it.ok })
                }
            }
            outcome.onFailure { e ->
                setBusy(false)
                statCheck.text = getString(R.string.check_failed, e.message ?: e.toString())
            }.onSuccess { (all, pkgs, bad) ->
                resolved = all
                installed = pkgs
                unreachable = bad
                Store.setLastCheck(this@MainActivity, System.currentTimeMillis())
                Store.setCatalogCount(this@MainActivity, all.size)
                Store.setSignature(this@MainActivity, catalogSignature(all))
                setBusy(false)
                refreshStatus()
                render()
            }
        }
    }

    /** Entries in the current scope, or null before the first check. */
    private fun scopedEntries(): List<CatalogEntry>? {
        val all = resolved ?: return null
        return if (scopeInstalled) onlyInstalled(all, installed) else all
    }

    private fun render() {
        val scoped = scopedEntries()
        val labelRes = if (scopeInstalled) R.string.sources_scoped else R.string.sources_all
        statLabel.setText(labelRes)
        statCount.text = when {
            scoped != null -> scoped.size.toString()
            Store.catalogCount(this) > 0 -> Store.catalogCount(this).toString()
            else -> getString(R.string.dash)
        }
        if (scoped == null) {
            sourceAdapter.submitList(emptyList())
            emptyState.isVisible = true
            emptyState.setText(R.string.empty_before_check)
            syncBtn.isEnabled = false
            return
        }
        val rows = scoped.map { e ->
            val target = when {
                e.apps.isEmpty() -> TargetState.UNKNOWN
                e.apps.any { it in installed } -> TargetState.INSTALLED
                else -> TargetState.MISSING
            }
            SourceRow(e.displayName, e.repo, e.url.orEmpty(), target)
        }.sortedBy { it.name.lowercase() }
        sourceAdapter.submitList(rows)
        emptyState.isVisible = rows.isEmpty()
        emptyState.setText(R.string.empty_none)
        syncBtn.isEnabled = rows.isNotEmpty() && !busy
    }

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
        refreshStatus()
        val file = displayName(this, uri)
        val pre = getString(
            if (Store.prerelease(this)) R.string.prerelease_on else R.string.prerelease_off
        )
        val message = getString(R.string.import_written, file, entries.size, pre) + "\n\n" +
            getString(R.string.import_help)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.import_title)
            .setMessage(message)
            .setPositiveButton(R.string.open_morphe) { _, _ -> openMorphe() }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun openMorphe() {
        val i = openManagerIntent(this)
        if (i == null) snack(getString(R.string.manager_not_installed)) else startActivity(i)
    }

    private fun openSettings() {
        val sheet = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.sheet_settings, null)
        sheet.setContentView(view)

        val prereleaseSwitch = view.findViewById<MaterialSwitch>(R.id.switchPrerelease)
        val dailySwitch = view.findViewById<MaterialSwitch>(R.id.switchDaily)
        val keepEdit = view.findViewById<TextInputEditText>(R.id.keepEdit)

        prereleaseSwitch.isChecked = Store.prerelease(this)
        prereleaseSwitch.setOnCheckedChangeListener { _, checked ->
            Store.setPrerelease(this, checked)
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

        keepEdit.setText(Store.keep(this))
        keepEdit.doAfterTextChanged { Store.setKeep(this, it?.toString() ?: "") }

        view.findViewById<MaterialButton>(R.id.doneBtn).setOnClickListener { sheet.dismiss() }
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
