# Morphe Source Sync

An Android app that keeps [Morphe Manager](https://github.com/MorpheApp/morphe-manager)'s
patch sources in step with the official [morphe-patches.software](https://morphe-patches.software/)
catalog: it finds bundles you have not added yet, notices bundles that have left the catalog,
and hands the result to Morphe — either as add-source links or as a settings-import file.

Morphe Manager already updates the sources it knows about on its own. What it cannot do is
discover new ones or forget ones that no longer exist. That is the whole job of this app.

```
dev.parideboy.morphesync · minSdk 29 · targetSdk 36 · Material 3 · ~2.4 MB
```

## What it does

1. **Check catalog** — downloads `https://morphe-patches.software/data/bundles.json`, resolves
   each bundle's `patches-bundle.json` URL (declared branch first, then `main` / `master` / `dev`),
   and diffs that list against the baseline it handed to Morphe last time.
2. **Sync to Morphe** — delivers the difference the cheapest correct way:
   - **Add-source links** when nothing was removed and at most 5 bundles are new. Morphe opens on
     each one; you confirm, come back, and the app fires the next.
   - **Import file** otherwise (first run, any removal, more than 5 new):
     `Download/morphe-settings-import.json`, which you import in Morphe via
     *Settings → Backup & restore → Import manager settings → Replace*, with only the
     **Sources** section ticked. Afterwards you tap **I imported it** and that file becomes
     the new baseline.
3. **Daily background check** (optional) — one WorkManager job a day that notifies you only when
   the catalog gained or lost a bundle.

## Why Replace, and why the toggles exist

Morphe's import has a **Merge** and a **Replace** mode. Only Replace deletes custom sources that
are absent from the file, which is what makes removals possible at all — so this app always asks
for Replace. Two consequences are surfaced in the UI rather than hidden:

- **Always keep these sources** — Replace also deletes *your* sources if they are not in the
  catalog (a private patch repo, for example). Anything listed here is always written into the
  import file, whatever the catalog says.
- **Only installed apps** — restricts the sync to bundles whose `targetApps` are installed on this
  phone. Bundles with no target metadata are kept, because missing metadata must never be read as
  "no installed target". Switching this changes the scope, so the previous diff is discarded.
- **Pre-release patches** — written as `"prerelease"` per source in the import file. Add-source
  links cannot carry it, so those always follow Morphe's own setting.

The app cannot see what Morphe currently holds (no shared storage between the two). The baseline
is therefore the set of URLs it last delivered, stored in local preferences and updated when you
confirm a sync.

## Safety properties

- A bundle still listed in the catalog keeps the URL it was synced with, **even if its probe failed**
  (timeout, rate limit, offline). A transient failure must never look like "left the catalog" —
  with Replace that would delete a live source. Covered by
  [`DiffTest.failedProbeKeepsTheUrlItWasSyncedWith`](app/src/test/java/dev/parideboy/morphesync/DiffTest.kt).
- Bundles with unknown target apps survive the installed-only filter.
- The known-good URLs are recorded from the file that was actually written, and the help text
  shows the file name Android really used (`… (1).json` included).

## Build

Requires JDK 21 and an Android SDK with platform + build-tools 36. Point `local.properties` at it:

```properties
sdk.dir=/path/to/Android/sdk
```

```sh
./gradlew :app:assembleRelease        # release APK, R8 + resource shrinking, debug-signed
./gradlew :app:testDebugUnitTest      # unit tests (pure Kotlin, no device)
```

On Windows, `release.cmd` and `debug.cmd` do the same and print the APK path. On a machine with
little free RAM, add `--no-daemon --no-parallel`; AAPT2 otherwise times out during resource linking.

Install over adb:

```sh
adb install -r app/build/outputs/apk/release/app-release.apk
```

The release build is signed with the debug key so it can be sideloaded; there is no Play upload
key in this repo.

## Layout

```
app/src/main/java/dev/parideboy/morphesync/
  Catalog.kt       catalog fetch, branch resolution, diff, installed-only filter
  Delivery.kt      import-file JSON, MediaStore write, add-source intent
  Store.kt         persisted baseline, keep list, toggles, last-check stamp
  MainActivity.kt  the single screen
  SourceAdapter.kt RecyclerView rows for the diff
  SyncWorker.kt    daily WorkManager job + notification
  SyncApp.kt       Material You dynamic colour
app/src/test/java/dev/parideboy/morphesync/DiffTest.kt
```

Networking is `HttpURLConnection` with a 16-permit coroutine gate over ~800 probes; JSON is
`org.json`; state is `SharedPreferences`. No third-party runtime libraries beyond AndroidX and
Material Components — the APK has no analytics, no crash reporter and no network calls other than
the catalog, the bundle probes and Morphe's deep-link scheme.

## Permissions

| Permission | Why |
| --- | --- |
| `INTERNET`, `ACCESS_NETWORK_STATE` | catalog + bundle probes |
| `POST_NOTIFICATIONS` | the optional daily check |
| `<queries>` for `app.morphe.manager` | to detect Morphe and open it |

Writes go through `MediaStore.Downloads`, so no storage permission is requested.

## Notes and limits

- The add-source deep link (`https://morphe.software/add-source?github=owner/repo`) takes one
  source at a time and always asks for confirmation, which is why the 1–5 bundle case exists.
- Import-file delivery needs two manual taps in Morphe; there is no API for it.
- Unit tests cover the diff/filter/URL logic only. Anything touching `org.json`, `MediaStore` or
  WorkManager would need instrumentation, which this repo does not ship.
