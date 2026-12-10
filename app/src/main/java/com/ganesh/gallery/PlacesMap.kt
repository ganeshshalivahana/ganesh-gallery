package com.ganesh.gallery

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

private fun lonToWorldX(lon: Double, zoom: Int): Double = (lon + 180.0) / 360.0 * 2.0.pow(zoom)
private fun latToWorldY(lat: Double, zoom: Int): Double {
    val rad = lat * PI / 180.0
    return (1.0 - ln(tan(rad) + 1.0 / kotlin.math.cos(rad)) / PI) / 2.0 * 2.0.pow(zoom)
}

private fun fitZoom(places: List<PlaceGroup>, maxTiles: Int = 5): Int {
    val minLat = places.minOf { it.lat }; val maxLat = places.maxOf { it.lat }
    val minLon = places.minOf { it.lon }; val maxLon = places.maxOf { it.lon }
    for (z in 12 downTo 2) {
        val dx = kotlin.math.abs(lonToWorldX(maxLon, z) - lonToWorldX(minLon, z))
        val dy = kotlin.math.abs(latToWorldY(maxLat, z) - latToWorldY(minLat, z))
        if (dx <= maxTiles && dy <= maxTiles && (dx > 0.1 || dy > 0.1 || z == 2)) {
            // require some spread for tighter zooms; single-place case handled by caller default
            if (places.size == 1) return 13
            return z
        }
    }
    return 2
}

private fun loadTile(z: Int, x: Int, y: Int): android.graphics.Bitmap? {
    val url = URL("https://tile.openstreetmap.org/$z/$x/$y.png")
    val conn = url.openConnection() as HttpURLConnection
    return try {
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.setRequestProperty("User-Agent", "GaneshGallery/1.0 (personal photos app)")
        conn.inputStream.use { BitmapFactory.decodeStream(it) }
    } catch (_: Exception) { null } finally { conn.disconnect() }
}

/**
 * Zoomable OpenStreetMap-backed places map with place-cluster dots.
 * Falls back to dots on a plain background when tiles can't load (offline).
 */
@Composable
fun RealMapView(
    places: List<PlaceGroup>,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    onPlaceTap: ((PlaceGroup) -> Unit)? = null
) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    if (places.isEmpty()) {
        Box(modifier.background(palette.surfaceElevated), contentAlignment = Alignment.Center) {
            Text("No locations", color = palette.textSecondary, fontSize = 13.sp)
        }
        return
    }
    var zoom by remember(places) { mutableIntStateOf(if (places.size == 1) 13 else fitZoom(places)) }
    val centerLat = remember(places) { (places.minOf { it.lat } + places.maxOf { it.lat }) / 2 }
    val centerLon = remember(places) { (places.minOf { it.lon } + places.maxOf { it.lon }) / 2 }

    BoxWithConstraints(modifier.clip(RoundedCornerShape(20.dp)).background(palette.surfaceElevated)) {
        val density = LocalDensity.current
        val viewWpx = with(density) { maxWidth.toPx() }
        val viewHpx = with(density) { maxHeight.toPx() }
        val centerWX = lonToWorldX(centerLon, zoom) * 256.0
        val centerWY = latToWorldY(centerLat, zoom) * 256.0
        val tileMinX = kotlin.math.floor((centerWX - viewWpx / 2) / 256.0).toInt()
        val tileMaxX = kotlin.math.floor((centerWX + viewWpx / 2) / 256.0).toInt()
        val tileMinY = kotlin.math.floor((centerWY - viewHpx / 2) / 256.0).toInt()
        val tileMaxY = kotlin.math.floor((centerWY + viewHpx / 2) / 256.0).toInt()
        val tileKeys = remember(zoom, tileMinX, tileMaxX, tileMinY, tileMaxY) {
            buildList {
                for (ty in tileMinY..tileMaxY) for (tx in tileMinX..tileMaxX) {
                    if (tx in 0 until (1 shl zoom) && ty in 0 until (1 shl zoom)) add(ty * 100000 + tx)
                }
            }
        }
        // keyed by zoom: tile keys (ty*100000+tx) collide across zoom levels, so
        // tiles from the previous zoom must not be reused/drawn at the new zoom
        val tiles = remember(zoom) { mutableStateMapOf<Int, androidx.compose.ui.graphics.ImageBitmap>() }
        LaunchedEffect(tileKeys) {
            tileKeys.forEach { key ->
                if (key in tiles) return@forEach
                val ty = key / 100000; val tx = key % 100000
                val cacheKey = "tile_${zoom}_$tx,$ty"
                val cached = ThumbCache.get(cacheKey)
                if (cached != null) {
                    tiles[key] = cached.asImageBitmap()
                } else {
                    launch(Dispatchers.IO) {
                        val bmp = loadTile(zoom, tx, ty)
                        if (bmp != null) {
                            ThumbCache.put(cacheKey, bmp)
                            withContext(Dispatchers.Main) { tiles[key] = bmp.asImageBitmap() }
                        }
                    }
                }
            }
        }

        Canvas(
            Modifier.fillMaxSize().then(
                if (interactive && onPlaceTap != null) Modifier.pointerInput(places, zoom) {
                    detectTapGestures(onTap = { tap ->
                        val wx = centerWX - viewWpx / 2 + tap.x
                        val wy = centerWY - viewHpx / 2 + tap.y
                        var best: PlaceGroup? = null
                        var bestDist = 48.dp.toPx()
                        places.forEach { p ->
                            val px = lonToWorldX(p.lon, zoom) * 256.0
                            val py = latToWorldY(p.lat, zoom) * 256.0
                            val d = kotlin.math.hypot(px - wx, py - wy).toFloat()
                            if (d < bestDist) { bestDist = d; best = p }
                        }
                        best?.let(onPlaceTap)
                    })
                } else Modifier
            )
        ) {
            // tiles
            tiles.forEach { (key, bmp) ->
                val ty = key / 100000; val tx = key % 100000
                val left = (tx * 256.0 - centerWX + viewWpx / 2).toFloat()
                val top = (ty * 256.0 - centerWY + viewHpx / 2).toFloat()
                drawImage(bmp, topLeft = Offset(left, top))
            }
            if (tiles.isEmpty()) {
                drawRect(palette.surfaceElevated)
            }
            // place clusters
            places.forEach { p ->
                val sx = (lonToWorldX(p.lon, zoom) * 256.0 - centerWX + viewWpx / 2).toFloat()
                val sy = (latToWorldY(p.lat, zoom) * 256.0 - centerWY + viewHpx / 2).toFloat()
                val r = (10f + minOf(8f, p.items.size / 25f)) * density.density
                drawCircle(Color(0xFF007AFF).copy(alpha = 0.25f), radius = r + 7.dp.toPx(), center = Offset(sx, sy))
                drawCircle(Color(0xFF007AFF), radius = r, center = Offset(sx, sy))
                drawCircle(Color.White, radius = r * 0.4f, center = Offset(sx, sy))
            }
        }

        if (interactive) {
            Column(Modifier.align(Alignment.TopEnd).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MapZoomBtn(Icons.Filled.Add, "Zoom in") { zoom = (zoom + 1).coerceAtMost(16) }
                MapZoomBtn(Icons.Filled.Remove, "Zoom out") { zoom = (zoom - 1).coerceAtLeast(2) }
            }
        }
        Text(
            "© OpenStreetMap contributors",
            color = palette.textSecondary.copy(alpha = 0.85f), fontSize = 9.sp,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 6.dp)
                .clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.75f)).padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun MapZoomBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    val palette = LocalIosPalette.current
    Box(
        Modifier.size(38.dp).clip(CircleShape).background(palette.surfaceElevated.copy(alpha = 0.95f))
            .border(1.dp, palette.separator.copy(alpha = 0.6f), CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription = desc, tint = palette.textPrimary, modifier = Modifier.size(19.dp)) }
}
