# Morphe Source Sync

An Android app that feeds [Morphe Manager](https://github.com/MorpheApp/morphe-manager) the whole
patch-source catalog from [morphe-patches.software](https://morphe-patches.software/) in one import
file.

Morphe Manager keeps the sources it already has up to date on its own, but it cannot discover new
ones or forget ones that vanished. This app resolves every bundle in the catalog, filters it the
way you want, and writes a settings-import file that puts Morphe's custom sources exactly in line
with the catalog.

```
dev.parideboy.morphesync · minSdk 29 · targetSdk 36 · Material 3 Expressive · ~2.7 MB
```

## What it does

1. **Check catalog** — downloads `https://morphe-patches.software/data/bundles.json` and resolves
   each bundle's `patches-bundle.json` URL (declared branch first, then `main` / `master` / `dev`).
   Every source is listed with its maintainer's picture, patch count, stars, and a check mark when a
   target app is on this phone. Tap a row to copy its bundle URL. The list is saved, so the app opens
   on the last check; the first run checks by itself.
2. **Scope** — the only filter:
   - **All repos** — every catalog bundle.
   - **Installed apps** — only bundles whose `targetApps` are installed here. Bundles that declare
     no targets are kept, because missing metadata must never be read as "not installed".
3. **Write import file** — always writes every source in scope (plus anything from *Always keep*) to
   `Download/morphe-settings-import.json`. Import it in Morphe via
   *Settings → Backup & restore → Import manager settings → **Replace*** with only the **Sources**
   section ticked.
4. **Daily background check** (optional) — one WorkManager job a day that notifies you only when the
   catalog itself changed since the last look.

## Why Replace

Morphe's import has **Merge** and **Replace**. Only Replace makes the source list match the file —
it deletes custom sources that are not in it. That is what lets the catalog be mirrored at all, and
it has one consequence the UI makes explicit:

- **Always keep these sources** — Replace would also delete *your* sources that are not in the
  catalog (a private patch repo, for example). Any URL listed in Settings → *Always keep* is written
  into every import file regardless of the catalog, so it survives Replace.
- **Pre-release patches** — written as `"prerelease"` on every source in the import file. It is a
  single setting in the Settings sheet, applied at write time.

The pre-installed Morphe source and local bundles are untouched by Replace.

## Build

Requires JDK 21 and an Android SDK with platform 37 + build-tools 36. Point `local.properties` at it:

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
  Catalog.kt       catalog fetch, branch resolution, installed-only filter
  Delivery.kt      import-file JSON, MediaStore write
  Store.kt         keep list, toggles, timestamps, the saved catalog and its fingerprint
  MainActivity.kt  the single screen + Settings and import bottom sheets
  SourceAdapter.kt RecyclerView rows for the source list
  Avatars.kt       maintainer pictures, memory + disk cache
  SyncWorker.kt    daily WorkManager job + notification
  SyncApp.kt       Material You dynamic colour
app/src/test/java/dev/parideboy/morphesync/CatalogTest.kt
```

Networking is `HttpURLConnection` with a 16-permit coroutine gate over ~800 probes; JSON is
`org.json`; state is `SharedPreferences`. No analytics, no crash reporter, and no network calls
other than the catalog, the bundle probes and the maintainer pictures (GitHub, GitLab, Codeberg or
Gravatar, as listed in the catalog), which are cached on the phone.

## Permissions

| Permission | Why |
| --- | --- |
| `INTERNET`, `ACCESS_NETWORK_STATE` | catalog, bundle probes, maintainer pictures |
| `POST_NOTIFICATIONS` | the optional daily check |
| `QUERY_ALL_PACKAGES` | the Installed apps scope; on Android 11+ without it `getInstalledPackages()` only sees packages named in `<queries>` |
| `<queries>` for `app.morphe.manager` | to detect Morphe and open it |

Writes go through `MediaStore.Downloads`, so no storage permission is requested.

## Notes and limits

- The app cannot read Morphe's current source list; the import file is the only channel, and the
  import is completed by you in Morphe.
- Unit tests cover the catalog/filter/URL logic. Anything touching `org.json`, `MediaStore` or
  WorkManager would need instrumentation, which this repo does not ship.
