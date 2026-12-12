package com.ganesh.gallery

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** iOS-style Photos home-screen widget: a 2×2 collage, refreshed every 30 min.
 *  Source is configurable per widget instance (see WidgetConfigActivity):
 *  auto (On This Day → Recent), onthisday, fav, album:<name>. */
class PhotosWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (widgetId in appWidgetIds) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val views = buildViewsFor(context.applicationContext, widgetId)
                    appWidgetManager.updateAppWidget(widgetId, views)
                } catch (_: Exception) {
                } finally {
                    pending.finish()
                }
            }
        }
    }

    companion object {
        suspend fun buildViews(context: Context): RemoteViews =
            buildViewsFor(context.applicationContext, null)

        suspend fun buildViewsFor(context: Context, widgetId: Int?): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_photos)
            val allItems = withContext(Dispatchers.IO) { PhotoRepository.loadAll(context) }
            val source = if (widgetId != null) GalleryStore.widgetSource(context, widgetId) else "auto"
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
            val (picked, label) = when {
                source == "fav" -> allItems.filter { GalleryStore.isFavorite(context, it) }.take(4) to "Favorites"
                source == "onthisday" -> onThisDay.take(4) to "On This Day"
                source.startsWith("album:") -> {
                    val name = source.removePrefix("album:")
                    val album = GalleryStore.albums(context).firstOrNull { it.name == name }
                    val byKey = allItems.associateBy { it.key }
                    val items = album?.keys?.mapNotNull { byKey[it] }?.take(4) ?: emptyList()
                    items to name
                }
                else -> (onThisDay + allItems).distinctBy { it.uri.toString() }.take(4) to
                    if (onThisDay.isNotEmpty()) "On This Day" else "Recent photos"
            }
            views.setTextViewText(R.id.widget_label, label)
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
                        for (id in ids) {
                            val views = buildViewsFor(context.applicationContext, id)
                            manager.updateAppWidget(id, views)
                        }
                    } catch (_: Exception) {
                        // a failed widget refresh must never crash the app at startup
                    }
                }
            }
        }
    }
}

/** 4×1 people strip widget: covers cached by ensurePeople (no detection in the provider). */
class PhotosPeopleWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (widgetId in appWidgetIds) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val views = buildViews(context.applicationContext)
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
            val views = RemoteViews(context.packageName, R.layout.widget_people)
            val cached = GalleryStore.widgetPeople(context)
            val picked: List<Pair<String?, MediaItem?>> = if (cached.isNotEmpty()) {
                cached.take(4).map { (name, uriStr) ->
                    name to withContext(Dispatchers.IO) { PhotoRepository.itemForUri(context, Uri.parse(uriStr)) }
                }
            } else {
                withContext(Dispatchers.IO) {
                    PhotoRepository.loadAll(context).filter { !it.isVideo }.take(4).map { null to it }
                }
            }
            val ids = intArrayOf(R.id.people_img1, R.id.people_img2, R.id.people_img3, R.id.people_img4)
            val bitmaps = withContext(Dispatchers.IO) {
                picked.map { (_, item) -> item?.let { PhotoRepository.loadThumbnail(context, it, 360) } }
            }
            bitmaps.forEachIndexed { i, bmp ->
                if (bmp != null) views.setImageViewBitmap(ids[i], bmp)
                val item = picked.getOrNull(i)?.second
                if (item != null) {
                    val openIntent = Intent(Intent.ACTION_VIEW).apply {
                        data = item.uri
                        type = "image/*"
                        setClass(context, MainActivity::class.java)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    val pi = PendingIntent.getActivity(
                        context, 200 + i, openIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(ids[i], pi)
                }
            }
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            views.setOnClickPendingIntent(
                R.id.people_root,
                PendingIntent.getActivity(context, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )
            return views
        }
    }
}
