package com.lypix66.carnetvente

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Daily check: listings that are not selling, and sold items that still need to be shipped. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = Repository(applicationContext)
        val s = repo.settings.value
        if (!s.remindersOn) return Result.success()
        val now = System.currentTimeMillis()
        val items = repo.items.value
        val stale = items.filter { (it.daysListed(now) ?: 0) >= s.staleDays }
        val toShip = items.filter { it.status == Status.SOLD && it.soldDate != null && (now - it.soldDate) / 86_400_000L >= s.shipReminderDays }
        if (stale.isNotEmpty()) {
            notify(1, "${stale.size} annonce(s) ne partent pas",
                "En vente depuis plus de ${s.staleDays} jours : " + stale.take(3).joinToString { it.name } + ". Pense à baisser le prix ou à republier.")
        }
        if (toShip.isNotEmpty()) {
            notify(2, "${toShip.size} colis à expédier", toShip.take(3).joinToString { it.name } + " — vendu(s) mais pas encore marqué(s) expédié(s).")
        }
        return Result.success()
    }

    private fun notify(id: Int, title: String, text: String) {
        val ctx = applicationContext
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_agenda)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }

    companion object {
        const val CHANNEL = "rappels"

        fun schedule(context: Context) {
            if (Build.VERSION.SDK_INT >= 26) {
                context.getSystemService(NotificationManager::class.java)
                    .createNotificationChannel(NotificationChannel(CHANNEL, "Rappels de vente", NotificationManager.IMPORTANCE_DEFAULT))
            }
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "rappels", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS).build(),
            )
        }
    }
}
