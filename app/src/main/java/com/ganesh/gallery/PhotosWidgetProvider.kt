package com.ganesh.gallery

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** iOS-style Photos home-screen widget: a 2×2 collage of recent photos, refreshed every 30 min. */
class PhotosWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (widgetId in appWidgetIds) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val views = buildViews(context)
                    appWidgetManager.updateAppWidget(widgetId, views)
                } catch (_: Exception) {
                } finally {
                    pending.finish()
                }
            }
        }
    }

    companion object {
        suspend fun buildViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_photos)
            val allItems = withContext(Dispatchers.IO) { PhotoRepository.loadAll(context) }
            // Prefer "On This Day" (same month/day, earlier years), fill with recents.
            val now = java.util.Calendar.getInstance()
            val month = now.get(java.util.Calendar.MONTH); val day = now.get(java.util.Calendar.DAY_OF_MONTH); val thisYear = now.get(java.util.Calendar.YEAR)
            val onThisDay = allItems.filter { item ->
                if (item.isVideo) false else {
                    val c = java.util.Calendar.getInstance().apply { timeInMillis = item.dateTakenMs }
                    c.get(java.util.Calendar.MONTH) == month &&
                        c.get(java.util.Calendar.DAY_OF_MONTH) == day &&
                        c.get(java.util.Calendar.YEAR) < thisYear
                }
            }
            val picked = (onThisDay + allItems).distinctBy { it.uri.toString() }.take(4)
            views.setTextViewText(R.id.widget_label, if (onThisDay.isNotEmpty()) "On This Day" else "Recent photos")
            val bitmaps = if (picked.isNotEmpty()) {
                withContext(Dispatchers.IO) { picked.map { PhotoRepository.loadThumbnail(context, it, 360) } }
            } else {
                (0 until 4).map { SampleArt.bitmap(it, 360) }
            }
            val ids = intArrayOf(R.id.widget_img1, R.id.widget_img2, R.id.widget_img3, R.id.widget_img4)
            bitmaps.forEachIndexed { i, bmp ->
                if (bmp != null) views.setImageViewBitmap(ids[i], bmp)
                // Each tile opens exactly that photo in the app (delivered via onNewIntent when running).
                val item = picked.getOrNull(i)
                if (item != null) {
                    val openIntent = Intent(Intent.ACTION_VIEW).apply {
                        data = item.uri
                        type = if (item.isVideo) "video/*" else "image/*"
                        setClass(context, MainActivity::class.java)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    val pi = PendingIntent.getActivity(
                        context, 100 + i, openIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(ids[i], pi)
                }
            }
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            val pendingIntent = PendingIntent.getActivity(
                context, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)
            return views
        }

        fun requestUpdateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, PhotosWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isNotEmpty()) {
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val views = buildViews(context)
                        ids.forEach { manager.updateAppWidget(it, views) }
                    } catch (_: Exception) {
                        // a failed widget refresh must never crash the app at startup
                    }
                }
            }
        }
    }
}
