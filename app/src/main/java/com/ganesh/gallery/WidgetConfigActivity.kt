package com.ganesh.gallery

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Per-widget source picker (Recent / On This Day / Favorites / an album). */
class WidgetConfigActivity : ComponentActivity() {

    private var widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        widgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val albums = GalleryStore.albums(applicationContext).map { it.name }
        val sources = listOf(
            "auto" to "Recent + On This Day",
            "onthisday" to "On This Day",
            "fav" to "Favorites"
        ) + albums.map { name -> "album:$name" to name }
        setContent {
            GaneshGalleryTheme(
                appearanceMode = GalleryStore.appearance(applicationContext),
                glassTint = GalleryStore.glassTint(applicationContext)
            ) {
                WidgetConfigScreen(sources) { source -> choose(source) }
            }
        }
    }

    private fun choose(source: String) {
        GalleryStore.setWidgetSource(applicationContext, widgetId, source)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        setResult(RESULT_OK, result)
        val appCtx = applicationContext
        val id = widgetId
        CoroutineScope(Dispatchers.Main).launch {
            try {
                val views = withContext(Dispatchers.IO) { PhotosWidgetProvider.buildViewsFor(appCtx, id) }
                AppWidgetManager.getInstance(appCtx).updateAppWidget(id, views)
            } catch (_: Exception) {
            }
            finish()
        }
    }
}

@Composable
private fun WidgetConfigScreen(sources: List<Pair<String, String>>, onPick: (String) -> Unit) {
    val palette = LocalIosPalette.current
    Column(
        Modifier.fillMaxSize().background(palette.background).padding(20.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text("Choose widget photos", color = palette.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Shown in your Photos widget. You can change this later by removing and re-adding the widget.", color = palette.textSecondary, fontSize = 14.sp)
        Spacer(Modifier.height(18.dp))
        sources.forEach { (source, label) ->
            Text(
                label, color = palette.textPrimary, fontSize = 16.sp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onPick(source) }
                    .padding(horizontal = 14.dp, vertical = 14.dp)
            )
        }
    }
}
