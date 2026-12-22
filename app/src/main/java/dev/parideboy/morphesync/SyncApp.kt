package dev.parideboy.morphesync

import android.app.Application
import com.google.android.material.color.DynamicColors

/** Material You: wallpaper colours on Android 12+, the Material 3 baseline palette below it. */
class SyncApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
        Avatars.install(this)
    }
}
