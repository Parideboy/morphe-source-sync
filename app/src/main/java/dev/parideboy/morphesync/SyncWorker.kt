package dev.parideboy.morphesync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Daily catalog check. WorkManager handles persistence, reboot and retry. */
class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        runCatching {
            val entries = fetchCatalog()
            val all = resolveAll(entries)
            val scoped = if (Store.onlyInstalled(applicationContext)) {
                onlyInstalled(all, installedPackages(applicationContext))
            } else all
            val res = diff(scoped, Store.synced(applicationContext))
            Store.setLastCheck(applicationContext, System.currentTimeMillis())
            Store.setCatalogCount(applicationContext, all.size)
            if (res.added.size + res.removed.size > 0) notifyChange(res)
        }.fold(onSuccess = { Result.success() }, onFailure = { Result.retry() })
    }

    private fun notifyChange(res: Resolved) {
        val nm = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, applicationContext.getString(R.string.channel_catalog), NotificationManager.IMPORTANCE_DEFAULT)
        )
        if (applicationContext.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED && android.os.Build.VERSION.SDK_INT >= 33
        ) return
        val open = android.app.PendingIntent.getActivity(
            applicationContext, 0,
            Intent(applicationContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_sync)
            .setContentTitle(
                applicationContext.getString(R.string.notify_title, res.added.size, res.removed.size)
            )
            .setContentText(applicationContext.getString(R.string.notify_text))
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(applicationContext).notify(NOTIFICATION_ID, n) }
    }

    companion object {
        const val NAME = "catalog-check"
        private const val CHANNEL = "morphe-catalog"
        private const val NOTIFICATION_ID = 1

        fun schedule(ctx: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.DAYS)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .build()
            WorkManager.getInstance(ctx)
                .enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        fun cancel(ctx: Context) {
            WorkManager.getInstance(ctx).cancelUniqueWork(NAME)
        }
    }
}
