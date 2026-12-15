# Morphe Source Sync — spec

Android app that mirrors the community catalog at https://morphe-patches.software
into Morphe Manager (package `app.morphe.manager`) as patch sources: adds new
bundles, removes bundles that left the catalog.

## Constraints
- Kotlin, single module `:app`, package/applicationId `dev.parideboy.morphesync`.
- **Zero third-party dependencies** (no AndroidX, no Compose, no WorkManager, no OkHttp).
  Platform only: `android.app.Activity`, plain Views built in code or XML layouts,
  `HttpURLConnection`, `org.json`, `java.util.concurrent`, `JobScheduler`,
  `NotificationManager`, `MediaStore`, `SharedPreferences`.
- AGP 9.1.0 (built-in Kotlin, no `org.jetbrains.kotlin.android` plugin needed with AGP 9;
  if the build demands it use Kotlin 2.4.10), Gradle wrapper 9.9.2, compileSdk/targetSdk 36,
  minSdk 29. JDK 21. SDK at `G:/Programmi Aggiuntivi/Apk/Androidsdk` (local.properties,
  forward slashes). Builds must work offline from the Gradle cache.
- Release build signed with the debug keystore so it installs (signingConfig debug), minify off.

## Data source
`GET https://morphe-patches.software/data/bundles.json` → `{"bundles":[{...}]}`. Per entry:
`source` ("github" | "gitlab" | "codeberg", default github), `repo` ("owner/name"),
optional `branch`, `name`, `author`, `patchCount`, `deepLink`
(e.g. `https://morphe.software/add-source?github=owner/name`).
Use a User-Agent like `Mozilla/5.0 morphe-source-sync`.

## Resolving each bundle to a bundle URL (port of tools/morphe_sources.py `resolve`)
Candidate branches: declared `branch` first, then `main`, `master`, `dev` (dedup).
Raw URL per host:
- github: `https://raw.githubusercontent.com/{owner}/{name}/{branch}/patches-bundle.json`
- gitlab: `https://gitlab.com/{owner}/{name}/-/raw/{branch}/patches-bundle.json`
- codeberg: `https://codeberg.org/{owner}/{name}/raw/branch/{branch}/patches-bundle.json`
Probe each: GET, parse JSON, read `created_at` or `createdAt` (ISO-8601, may end in `Z`) → epoch.
Pick the existing candidate with the newest timestamp; stop early if the first candidate
exists and has a timestamp. None exists → "unreachable" (skip it, report it).
Run probes in parallel (fixed pool of 16 threads), 25 s timeouts.

## State (SharedPreferences)
- `synced`: set of bundle URLs this app last delivered to Manager.
- `keep`: user-entered extra URLs (one per line, editable text box) that are always
  included in the import file so Replace never deletes them.
- `lastCheck` epoch, `lastCatalogCount`.

## Diff
`catalog` = resolved OK URLs (lowercased for comparison, keep original for output).
`added = catalog − synced`, `removed = synced − catalog`.

## Delivery ("both")
1. If `synced` is non-empty, `removed` is empty and 1 ≤ `added.size` ≤ 5 → **deep links**:
   fire `Intent(ACTION_VIEW, Uri.parse(entry.deepLink)).setPackage("app.morphe.manager")`
   for one bundle at a time; the next one fires from `onResume` when the user comes back
   (show "Adding 2/4…"). Add each to `synced` after its intent was started.
2. Otherwise → **import file**: write `morphe-settings-import.json` to
   `Download/` via MediaStore (overwrite previous one this app wrote; on API 29+ query
   by DISPLAY_NAME + RELATIVE_PATH and update, else insert). Content:
   ```json
   {"version":1,"settings":{"customBundles":[
     {"name":"<name or owner>","source":"<url>","autoUpdate":true,"enabled":true,
      "sortOrder":2000+i,"prerelease":true,"experimentalVersions":true}
   ]}}
   ```
   Entries = catalog ∪ keep, sorted by repo case-insensitively. **No `createdAt`/`updatedAt`
   fields** (Manager rejects timestamps ending in `Z`). No other settings keys.
   Then show instructions: "In Morphe: Settings → Backup & restore → Import manager
   settings → pick Download/morphe-settings-import.json → choose **Replace** (removes
   sources that left the catalog; the pre-installed source and local bundles are kept).
   Untick every section except Sources." and a button "Open Morphe"
   (`packageManager.getLaunchIntentForPackage("app.morphe.manager")`), plus a
   "I imported it" button that sets `synced = catalog ∪ keep`.
   If `synced` is empty (first run) also use the import file.

## UI (one Activity, simple, dark-friendly Material default theme `@android:style/Theme.DeviceDefault`)
- Header: catalog count, resolved/unreachable counts, last check time.
- "Check catalog" button → runs resolve on a background thread with a progress text (n/total).
- Result: "+N new, −M removed" with the two lists (repo names) in a scrollable TextView.
- "Sync to Morphe" button → delivery logic above.
- "Sources to always keep" multiline EditText (saved on change).
- Toggle "Daily background check" → schedules/cancels a periodic JobScheduler job
  (24 h, network required, persisted; needs RECEIVE_BOOT_COMPLETED permission).
  The job runs the resolve + diff and posts a notification "Morphe catalog: +N / −M"
  (only when N+M > 0) that opens the Activity. Request POST_NOTIFICATIONS at runtime
  when the toggle is turned on.
- Warn if `app.morphe.manager` is not installed.

## Files
`settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradlew`/`gradlew.bat`/
`gradle/wrapper/*` (copy from `G:/Programmi Aggiuntivi/Apk/macro-patches`, set
distributionUrl to gradle-9.9.2-bin), `local.properties`, `app/build.gradle.kts`,
`app/src/main/AndroidManifest.xml`, Kotlin sources under
`app/src/main/java/dev/parideboy/morphesync/` (keep it to ~4 files: `Catalog.kt`
(fetch+resolve+diff, pure logic), `Delivery.kt` (import file + deep links),
`MainActivity.kt`, `CheckJob.kt`), a launcher icon (adaptive vector), `.gitignore`.
Unit tests (JUnit 4 only if already in the Gradle cache, otherwise skip) for raw-URL
building and diff.

## Done when
`./gradlew :app:assembleRelease --offline` succeeds and produces
`app/build/outputs/apk/release/app-release.apk`.
