package com.ganesh.gallery

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.Calendar
import kotlin.random.Random

/**
 * Daily background jobs via JobScheduler (no WorkManager dependency):
 *  - Daily wallpaper shuffle: picks a random photo once a day and sets it.
 *  - Weekly rediscovery: at most once a week, posts an "On This Day" /
 *    rediscover notification that deep-links into the viewer.
 */
object DailyJobs {
    const val WALLPAPER_JOB = 4101
    const val REDISCOVERY_JOB = 4102

    fun scheduleWallpaper(ctx: Context, enabled: Boolean) {
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return
        if (!enabled) {
            js.cancel(WALLPAPER_JOB)
            return
        }
        val info = JobInfo.Builder(WALLPAPER_JOB, ComponentName(ctx, DailyWallpaperService::class.java))
            .setPeriodic(24L * 3600 * 1000, 2L * 3600 * 1000)
            .setPersisted(true)
            .build()
        js.schedule(info)
    }

    fun scheduleRediscovery(ctx: Context, enabled: Boolean) {
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return
        if (!enabled) {
            js.cancel(REDISCOVERY_JOB)
            return
        }
        val info = JobInfo.Builder(REDISCOVERY_JOB, ComponentName(ctx, RediscoveryService::class.java))
            .setPeriodic(24L * 3600 * 1000, 6L * 3600 * 1000)
            .setPersisted(true)
            .build()
        js.schedule(info)
    }
}

class DailyWallpaperService : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        Thread {
            try {
                val items = PhotoRepository.loadAll(applicationContext).filter { !it.isVideo && !it.isVault }
                if (items.isNotEmpty()) {
                    val pick = items[Random.nextInt(items.size)]
                    val bmp = PhotoRepository.loadBitmap(applicationContext, pick, 1600)
                    if (bmp != null) PhotoActions.setWallpaper(applicationContext, bmp)
                }
            } catch (_: Exception) {
            } finally {
                jobFinished(params, false)
            }
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean = false
}

class RediscoveryService : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        Thread {
            try {
                val now = System.currentTimeMillis()
                val last = GalleryStore.rediscoveryLastMs(applicationContext)
                if (now - last > 6L * 24 * 3600 * 1000) {
                    val all = PhotoRepository.loadAll(applicationContext)
                    val cal = Calendar.getInstance()
                    val month = cal.get(Calendar.MONTH); val day = cal.get(Calendar.DAY_OF_MONTH); val year = cal.get(Calendar.YEAR)
                    val onThisDay = all.filter { item ->
                        if (item.isVideo) false else {
                            val c = Calendar.getInstance().apply { timeInMillis = item.dateTakenMs }
                            c.get(Calendar.MONTH) == month && c.get(Calendar.DAY_OF_MONTH) == day && c.get(Calendar.YEAR) < year
                        }
                    }
                    val pick = onThisDay.firstOrNull()
                        ?: all.filter { !it.isVideo && now - it.dateTakenMs > 7L * 86400000L }.randomOrNull()
                    if (pick != null) {
                        postNotification(pick, onThisDay.isNotEmpty())
                        GalleryStore.setRediscoveryLastMs(applicationContext, now)
                    }
                }
            } catch (_: Exception) {
            } finally {
                jobFinished(params, false)
            }
        }.start()
        return true
    }

    // The SDK>=33 permission check at the top is the runtime guard; lint can't
    // prove the early-return dominates notify() across the helper call.
    @SuppressLint("NotificationPermission")
    private fun postNotification(item: MediaItem, isOnThisDay: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                this, android.Manifest.permission.POST_NOTIFICATIONS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channelId = "rediscoveries"
        nm.createNotificationChannel(
            NotificationChannel(channelId, "Rediscoveries", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            data = item.uri
            type = if (item.isVideo) "video/*" else "image/*"
            setClass(this@RediscoveryService, MainActivity::class.java)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pi = PendingIntent.getActivity(
            this, 4102, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = Notification.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(if (isOnThisDay) "On This Day" else "Rediscover this photo")
            .setContentText(fmtDate(item.dateTakenMs) + " • " + item.displayName)
            .setStyle(Notification.BigTextStyle().bigText(fmtDate(item.dateTakenMs) + " • " + item.displayName))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            nm.notify(4102, notif)
        } catch (_: Exception) {
            // POST_NOTIFICATIONS not granted (API 33+) — silently skip.
        }
    }

    override fun onStopJob(params: JobParameters?): Boolean = false
}
