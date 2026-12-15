# progress

- gradle scaffold written (settings/build/gradle.properties/local.properties/app build, gitignore)

- Catalog.kt, Delivery.kt, CheckJob.kt, MainActivity.kt written
- manifest + adaptive icon + res written
- build: AGP 9.1.0 deps primed online (30 artifacts missing offline), lint checkReleaseBuilds=false (lint-gradle:32.1.0 not cached)
- fixed: Bundle->CatalogEntry (clash with android.os.Bundle), Future<CatalogEntry> generics
- ./gradlew :app:assembleRelease --offline => BUILD SUCCESSFUL, app-release.apk (2.1 MB, debug-signed)
