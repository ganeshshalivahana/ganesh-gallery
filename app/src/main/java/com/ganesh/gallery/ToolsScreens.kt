package com.ganesh.gallery

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.media.FaceDetector
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ---------------------------------------------------------------- shared stroke model

data class DrawStroke(val color: Color, val widthNorm: Float, val points: List<Offset>)

fun savePngCopy(ctx: Context, bitmap: Bitmap): Uri? {
    val name = "IMG_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(java.util.Date()) + ".png"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/GaneshGallery")
        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
    var saved = false
    try {
        ctx.contentResolver.openOutputStream(uri)?.use { out -> saved = bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
    } catch (_: Exception) { saved = false }
    if (!saved) {
        // don't leave an empty/corrupt IS_PENDING row behind (same B15 failure mode)
        try { ctx.contentResolver.delete(uri, null, null) } catch (_: Exception) {}
        return null
    }
    if (Build.VERSION.SDK_INT >= 29) {
        values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
        ctx.contentResolver.update(uri, values, null, null)
    }
    return uri
}

@Composable
fun ToolTopBar(title: String, onCancel: () -> Unit, onDone: () -> Unit, saving: Boolean = false) {
    val palette = LocalIosPalette.current
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "Cancel", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onCancel() }.padding(6.dp)
        )
        Spacer(Modifier.weight(1f))
        Text(title, color = palette.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFFFD60A)).clickable { onDone() }
                .padding(horizontal = 26.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            if (saving) androidx.compose.material3.CircularProgressIndicator(color = Color.Black, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            else Text("Done", color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

suspend fun saveEditedCopyAndOpen(ctx: Context, ctrl: GalleryController, saved: Uri?, onDone: () -> Unit) {
    withContext(Dispatchers.Main) {
        if (saved != null) {
            toast(ctx, "Saved edited copy")
            onDone()
            ctrl.reload(force = true)
            delay(900)
            val found = ctrl.allItems.firstOrNull { it.uri == saved }
            if (found != null) ctrl.openViewer(listOf(found), 0)
        } else toast(ctx, "Couldn't save")
    }
}

// ---------------------------------------------------------------- Markup

@Composable
fun MarkupScreen(ctrl: GalleryController, item: MediaItem) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var src by remember(item.key) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.key) { src = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, item, 1600) } }
    val strokes = remember(item.key) { mutableStateListOf<DrawStroke>() }
    var current by remember { mutableStateOf<DrawStroke?>(null) }
    var color by remember { mutableStateOf(Color.Red) }
    var widthNorm by remember { mutableFloatStateOf(0.012f) }
    var erasing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val colors = listOf(Color.Red, Color.Blue, Color.Green, Color.Yellow, Color.Black, Color.White, Color(0xFFFF9500))

    Column(Modifier.fillMaxSize().background(palette.background)) {
        ToolTopBar("MARKUP", onCancel = { ctrl.markupItem = null }, onDone = {
            if (saving) return@ToolTopBar
            val s = src ?: return@ToolTopBar
            if (strokes.isEmpty()) { toast(ctx, "Draw something first"); return@ToolTopBar }
            saving = true
            scope.launch {
                val saved = withContext(Dispatchers.IO) {
                    val out = s.copy(Bitmap.Config.ARGB_8888, true)
                    val canvas = Canvas(out)
                    val paint = Paint().apply { isAntiAlias = true; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
                    strokes.forEach { st ->
                        paint.color = st.color.toArgbCompat(); paint.strokeWidth = st.widthNorm * out.width
                        val path = Path()
                        st.points.forEachIndexed { i, p ->
                            val x = p.x * out.width; val y = p.y * out.height
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        canvas.drawPath(path, paint)
                    }
                    PhotoRepository.saveBitmapCopy(ctx, out, item.baseName)
                }
                saving = false
                saveEditedCopyAndOpen(ctx, ctrl, saved) { ctrl.markupItem = null }
            }
        }, saving = saving)

        Box(
            Modifier.weight(1f).fillMaxWidth()
                .pointerInput(item.key, color, widthNorm, erasing) {
                    fun toImage(off: Offset): Offset {
                        val bmp = src ?: return Offset(off.x / size.width, off.y / size.height)
                        val sc = min(size.width.toFloat() / bmp.width, size.height.toFloat() / bmp.height)
                        val rw = bmp.width * sc; val rh = bmp.height * sc
                        val left = (size.width - rw) / 2f; val top = (size.height - rh) / 2f
                        return Offset(((off.x - left) / rw).coerceIn(0f, 1f), ((off.y - top) / rh).coerceIn(0f, 1f))
                    }
                    detectDragGestures(
                        onDragStart = { off ->
                            val n = toImage(off)
                            if (erasing) {
                                strokes.removeAll { st -> st.points.any { (it - n).getDistance() < 0.05f } }
                                current = null
                            } else current = DrawStroke(color, widthNorm, listOf(n))
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val n = toImage(change.position)
                            val cur = current
                            if (cur != null) current = cur.copy(points = cur.points + n)
                        },
                        onDragEnd = { current?.let { if (it.points.size > 1) strokes += it }; current = null }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            val s = src
            if (s == null) androidx.compose.material3.CircularProgressIndicator(color = palette.blue)
            else {
                Image(s.asImageBitmap(), contentDescription = item.displayName, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                ComposeCanvas(Modifier.fillMaxSize()) {
                    // strokes were recorded against this box: the image is Fit, so the
                    // same box coordinates are used for drawing (image letterboxing
                    // means strokes over empty bands simply won't land on the photo,
                    // matching the flatten mapping which uses the full bitmap).
                    val all = if (current != null) strokes + current!! else strokes
                    val sc2 = min(size.width / s.width, size.height / s.height)
                    val rw2 = s.width * sc2; val rh2 = s.height * sc2
                    val left2 = (size.width - rw2) / 2f; val top2 = (size.height - rh2) / 2f
                    all.forEach { st ->
                        val path = androidx.compose.ui.graphics.Path()
                        st.points.forEachIndexed { i, p ->
                            val x = left2 + p.x * rw2; val y = top2 + p.y * rh2
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, st.color, style = Stroke(width = st.widthNorm * size.width, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().background(palette.surface).padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                colors.forEach { c ->
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(c)
                            .border(if (color == c && !erasing) 3.dp else 0.dp, palette.textPrimary, CircleShape)
                            .clickable { color = c; erasing = false }
                    )
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(if (erasing) palette.red.copy(alpha = 0.18f) else palette.surfaceElevated)
                        .clickable { erasing = !erasing },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Filled.AutoFixHigh, contentDescription = "Eraser", tint = if (erasing) palette.red else palette.textPrimary, modifier = Modifier.size(21.dp)) }
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(palette.surfaceElevated)
                        .clickable { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Filled.Undo, contentDescription = "Undo stroke", tint = palette.textPrimary, modifier = Modifier.size(21.dp)) }
            }
            Spacer(Modifier.height(10.dp))
            Text("Brush size", color = palette.textSecondary, fontSize = 12.sp)
            RulerSlider(widthNorm * 1000f, 4f..40f) { widthNorm = it / 1000f }
            Text("Draw over the photo to annotate. Eraser removes whole strokes.", color = palette.textSecondary, fontSize = 12.sp)
        }
    }
}

private fun Color.toArgbCompat(): Int = AndroidColor.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())

// ---------------------------------------------------------------- Clean Up (inpainting)

fun inpaintMask(src: Bitmap, strokesNorm: List<List<Offset>>, radiusNorm: Float): Bitmap {
    val maxDim = 640
    val scaleF = maxDim.toFloat() / max(src.width, src.height).coerceAtLeast(1)
    val w = (src.width * scaleF).roundToInt().coerceAtLeast(8)
    val h = (src.height * scaleF).roundToInt().coerceAtLeast(8)
    val small = Bitmap.createScaledBitmap(src, w, h, true)
    val pixels = IntArray(w * h)
    small.getPixels(pixels, 0, w, 0, 0, w, h)
    val mask = BooleanArray(w * h)
    val r = (radiusNorm * w).coerceAtLeast(2f)
    strokesNorm.forEach { stroke ->
        for (p in stroke) {
            val cx = (p.x * w).toInt(); val cy = (p.y * h).toInt()
            val rad = r.toInt()
            for (y in (cy - rad)..(cy + rad)) {
                if (y !in 0 until h) continue
                for (x in (cx - rad)..(cx + rad)) {
                    if (x !in 0 until w) continue
                    val dx = x - cx; val dy = y - cy
                    if (dx * dx + dy * dy <= rad * rad) mask[y * w + x] = true
                }
            }
        }
    }
    val filled = BooleanArray(w * h) { !mask[it] }
    val work = pixels.copyOf()
    var remaining = mask.count { it }
    var guard = 0
    while (remaining > 0 && guard < 400) {
        guard++
        val newly = mutableListOf<Int>()
        for (y in 0 until h) for (x in 0 until w) {
            val idx = y * w + x
            if (filled[idx]) continue
            var sr = 0L; var sg = 0L; var sb = 0L; var cnt = 0
            val neigh = intArrayOf(idx - 1, idx + 1, idx - w, idx + w)
            val nx = intArrayOf(x - 1, x + 1, x, x); val ny = intArrayOf(y, y, y - 1, y + 1)
            for (k in 0..3) {
                if (nx[k] in 0 until w && ny[k] in 0 until h && filled[neigh[k]]) {
                    val px = work[neigh[k]]
                    sr += AndroidColor.red(px); sg += AndroidColor.green(px); sb += AndroidColor.blue(px); cnt++
                }
            }
            if (cnt > 0) {
                work[idx] = AndroidColor.argb(255, (sr / cnt).toInt(), (sg / cnt).toInt(), (sb / cnt).toInt())
                newly += idx
            }
        }
        if (newly.isEmpty()) break
        newly.forEach { filled[it] = true }
        remaining -= newly.size
    }
    val filledBmp = Bitmap.createBitmap(work, w, h, Bitmap.Config.ARGB_8888)
    // composite: only masked areas of the upscaled inpainted image replace the original
    val out = src.copy(Bitmap.Config.ARGB_8888, true)
    val bigFilled = Bitmap.createScaledBitmap(filledBmp, src.width, src.height, true)
    val maskBig = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    val mc = Canvas(maskBig)
    val mp = Paint().apply { color = AndroidColor.WHITE; isAntiAlias = true }
    val radFull = radiusNorm * src.width
    strokesNorm.forEach { stroke ->
        stroke.forEach { p -> mc.drawCircle(p.x * src.width, p.y * src.height, radFull, mp) }
    }
    val overlay = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    val oc = Canvas(overlay)
    oc.drawBitmap(bigFilled, 0f, 0f, null)
    val dstIn = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    oc.drawBitmap(maskBig, 0f, 0f, dstIn)
    Canvas(out).drawBitmap(overlay, 0f, 0f, null)
    return out
}

@Composable
fun CleanupScreen(ctrl: GalleryController, item: MediaItem) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var src by remember(item.key) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.key) { src = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, item, 1400) } }
    val strokes = remember(item.key) { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var brush by remember { mutableFloatStateOf(0.07f) }
    var saving by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var autoPick by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(palette.background)) {
        ToolTopBar("CLEAN UP", onCancel = { ctrl.cleanupItem = null }, onDone = {
            if (saving) return@ToolTopBar
            val s = src ?: return@ToolTopBar
            if (strokes.isEmpty()) { toast(ctx, "Brush over the object to remove"); showHelp = true; return@ToolTopBar }
            saving = true
            scope.launch {
                val saved = withContext(Dispatchers.IO) {
                    val cleaned = inpaintMask(s, strokes, brush)
                    PhotoRepository.saveBitmapCopy(ctx, cleaned, item.baseName)
                }
                saving = false
                saveEditedCopyAndOpen(ctx, ctrl, saved) { ctrl.cleanupItem = null }
            }
        }, saving = saving)

        Box(
            Modifier.weight(1f).fillMaxWidth()
                .pointerInput(item.key, brush, autoPick) {
                    fun toImage(off: Offset): Offset {
                        val bmp = src ?: return Offset(off.x / size.width, off.y / size.height)
                        val sc = min(size.width.toFloat() / bmp.width, size.height.toFloat() / bmp.height)
                        val rw = bmp.width * sc; val rh = bmp.height * sc
                        val left = (size.width - rw) / 2f; val top = (size.height - rh) / 2f
                        return Offset(((off.x - left) / rw).coerceIn(0f, 1f), ((off.y - top) / rh).coerceIn(0f, 1f))
                    }
                    detectDragGestures(
                        onDragStart = { off ->
                            if (autoPick) {
                                autoPick = false
                                val n = toImage(off)
                                scope.launch {
                                    val objs = withContext(Dispatchers.IO) { AiVision.detectObjects(ctx, item) }
                                    val hit = objs.firstOrNull { o -> n.x in o.left..o.right && n.y in o.top..o.bottom }
                                    if (hit == null) {
                                        toast(ctx, "No object detected there — brush it manually")
                                    } else {
                                        val step = (brush * 0.9f).coerceAtLeast(0.012f)
                                        val pts = mutableListOf<Offset>()
                                        var yy = hit.top + step / 2f
                                        while (yy < hit.bottom - step / 2f) {
                                            var xx = hit.left + step / 2f
                                            while (xx < hit.right - step / 2f) {
                                                pts += Offset(xx, yy)
                                                xx += step
                                            }
                                            yy += step
                                        }
                                        if (pts.isNotEmpty()) strokes += pts
                                        toast(ctx, "Marked ${hit.label} for removal — tap Done")
                                    }
                                }
                            } else {
                                current = listOf(toImage(off))
                            }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            current = current + toImage(change.position)
                        },
                        onDragEnd = { if (current.isNotEmpty()) strokes += current; current = emptyList() }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            val s = src
            if (s == null) androidx.compose.material3.CircularProgressIndicator(color = palette.blue)
            else {
                Image(s.asImageBitmap(), contentDescription = item.displayName, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                ComposeCanvas(Modifier.fillMaxSize()) {
                    val sc3 = min(size.width / s.width, size.height / s.height)
                    val rw3 = s.width * sc3; val rh3 = s.height * sc3
                    val left3 = (size.width - rw3) / 2f; val top3 = (size.height - rh3) / 2f
                    val rad = brush * rw3
                    val all = (strokes + listOf(current)).filter { it.isNotEmpty() }
                    all.forEach { stroke ->
                        stroke.forEach { p ->
                            drawCircle(Color.Red.copy(alpha = 0.45f), radius = rad, center = Offset(left3 + p.x * rw3, top3 + p.y * rh3))
                        }
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().background(palette.surface).padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Brush size", color = palette.textSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text(
                    if (autoPick) "Tap an object…" else "Auto-remove",
                    color = if (autoPick) palette.textPrimary else palette.blue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { autoPick = !autoPick }.padding(6.dp)
                )
                Text("Undo", color = palette.blue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) }.padding(6.dp))
                Text("Clear", color = palette.red, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { strokes.clear() }.padding(6.dp))
            }
            RulerSlider(brush * 1000f, 20f..220f) { brush = it / 1000f }
            Text(
                when {
                    autoPick -> "Tap the object to remove — it will be detected and marked automatically."
                    showHelp -> "Paint over the unwanted object, then tap Done — Clean Up fills the area from surrounding pixels."
                    else -> "Brush over the object you want to remove, then tap Done. Or use Auto-remove and tap it."
                },
                color = palette.textSecondary, fontSize = 12.sp
            )
        }
    }
}

/** Per-pixel average of same-sized bitmaps (burst stack / long-exposure). */
fun averageBitmaps(bitmaps: List<Bitmap>): Bitmap? {
    if (bitmaps.isEmpty()) return null
    val first = bitmaps.first()
    val w = first.width; val h = first.height
    val sums = LongArray(w * h * 3)
    var count = 0
    for (src0 in bitmaps) {
        val src = if (src0.width != w || src0.height != h) Bitmap.createScaledBitmap(src0, w, h, true) else src0
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val c = px[i]
            sums[i * 3] += AndroidColor.red(c)
            sums[i * 3 + 1] += AndroidColor.green(c)
            sums[i * 3 + 2] += AndroidColor.blue(c)
        }
        count++
    }
    if (count == 0) return null
    val out = IntArray(w * h)
    for (i in out.indices) {
        out[i] = AndroidColor.argb(255, (sums[i * 3] / count).toInt(), (sums[i * 3 + 1] / count).toInt(), (sums[i * 3 + 2] / count).toInt())
    }
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
}

// ---------------------------------------------------------------- Portrait depth blur

fun applyPortraitBlur(src: Bitmap, strength: Float, cx: Float, cy: Float): Bitmap {
    if (strength <= 0.01f) return src
    val factor = (1f - strength * 0.93f).coerceIn(0.05f, 1f)
    val sw = (src.width * factor).roundToInt().coerceAtLeast(8)
    val sh = (src.height * factor).roundToInt().coerceAtLeast(8)
    val tiny = Bitmap.createScaledBitmap(src, sw, sh, true)
    val blurred = Bitmap.createScaledBitmap(tiny, src.width, src.height, true)
    val out = src.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(out)
    canvas.drawBitmap(blurred, 0f, 0f, null)
    // sharp subject region in the middle
    val layer = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    val lc = Canvas(layer)
    lc.drawBitmap(src, 0f, 0f, null)
    val gradient = android.graphics.RadialGradient(
        cx * src.width, cy * src.height, max(src.width, src.height) * 0.62f,
        intArrayOf(AndroidColor.WHITE, AndroidColor.WHITE, AndroidColor.TRANSPARENT),
        floatArrayOf(0f, 0.55f, 1f), android.graphics.Shader.TileMode.CLAMP
    )
    val maskPaint = Paint().apply { shader = gradient; xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    lc.drawRect(0f, 0f, src.width.toFloat(), src.height.toFloat(), maskPaint)
    canvas.drawBitmap(layer, 0f, 0f, null)
    return out
}

suspend fun detectFaceCenter(ctx: Context, item: MediaItem): Pair<Float, Float> {
    return withContext(Dispatchers.Default) {
        try {
            val bmp = PhotoRepository.loadBitmap(ctx, item, 480) ?: return@withContext 0.5f to 0.42f
            val rgb = if (bmp.config == Bitmap.Config.RGB_565) bmp else bmp.copy(Bitmap.Config.RGB_565, true)
            val detector = FaceDetector(rgb.width, rgb.height, 1)
            val faces = arrayOfNulls<FaceDetector.Face>(1)
            val n = detector.findFaces(rgb, faces)
            val f = if (n > 0) faces[0] else null
            if (f != null) {
                val mid = android.graphics.PointF(); f.getMidPoint(mid)
                (mid.x / rgb.width).coerceIn(0.1f, 0.9f) to (mid.y / rgb.height).coerceIn(0.1f, 0.9f)
            } else 0.5f to 0.42f
        } catch (_: Exception) { 0.5f to 0.42f }
    }
}

fun compositeLongExposure(ctx: Context, item: MediaItem): Bitmap? {
    val r = android.media.MediaMetadataRetriever()
    return try {
        r.setDataSource(ctx, item.uri)
        val durMs = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return null
        if (durMs <= 0) return null
        val frames = 12
        var acc: IntArray? = null
        var w = 0; var h = 0; var count = 0
        for (i in 0 until frames) {
            val tMs = if (frames == 1) 0L else durMs * i / (frames - 1)
            val f = r.getFrameAtTime(tMs * 1000) ?: continue
            val scaled = PhotoRepository.scaleBitmap(f, 900)
            if (scaled !== f) f.recycle()
            if (acc == null) { w = scaled.width; h = scaled.height; acc = IntArray(w * h * 3) }
            if (scaled.width != w || scaled.height != h) continue
            val px = IntArray(w * h)
            scaled.getPixels(px, 0, w, 0, 0, w, h)
            val a = acc!!
            for (idx in px.indices) {
                a[idx * 3] += android.graphics.Color.red(px[idx])
                a[idx * 3 + 1] += android.graphics.Color.green(px[idx])
                a[idx * 3 + 2] += android.graphics.Color.blue(px[idx])
            }
            count++
        }
        val sums = acc ?: return null
        if (count == 0) return null
        val out = IntArray(w * h)
        for (i in 0 until w * h) {
            out[i] = android.graphics.Color.rgb(sums[i * 3] / count, sums[i * 3 + 1] / count, sums[i * 3 + 2] / count)
        }
        Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    } catch (_: Exception) { null } finally {
        try { r.release() } catch (_: Exception) {}
    }
}

// ---------------------------------------------------------------- Lift subject (corner flood)

fun liftSubject(ctx: Context, item: MediaItem, tolerance: Int = 64): Bitmap? {
    val src = PhotoRepository.loadBitmap(ctx, item, 1200) ?: return null
    val w = src.width; val h = src.height
    val pixels = IntArray(w * h)
    src.getPixels(pixels, 0, w, 0, 0, w, h)
    fun cornerAvg(x: Int, y: Int): IntArray {
        var r = 0; var g = 0; var b = 0; var n = 0
        for (dy in 0..4) for (dx in 0..4) {
            val xx = (x + dx).coerceIn(0, w - 1); val yy = (y + dy).coerceIn(0, h - 1)
            val px = pixels[yy * w + xx]
            r += AndroidColor.red(px); g += AndroidColor.green(px); b += AndroidColor.blue(px); n++
        }
        return intArrayOf(r / n, g / n, b / n)
    }
    val bg = intArrayOf(0, 0, 0)
    val corners = listOf(cornerAvg(0, 0), cornerAvg(w - 5, 0), cornerAvg(0, h - 5), cornerAvg(w - 5, h - 5))
    for (i in 0..2) bg[i] = corners.map { it[i] }.average().toInt()
    fun dist(px: Int): Double {
        val dr = AndroidColor.red(px) - bg[0]; val dg = AndroidColor.green(px) - bg[1]; val db = AndroidColor.blue(px) - bg[2]
        return kotlin.math.sqrt((dr * dr + dg * dg + db * db).toDouble())
    }
    val isBg = BooleanArray(w * h)
    val queue = ArrayDeque<Int>()
    fun seed(x: Int, y: Int) {
        val idx = y * w + x
        if (!isBg[idx] && dist(pixels[idx]) < tolerance) { isBg[idx] = true; queue.add(idx) }
    }
    for (x in 0 until w) { seed(x, 0); seed(x, h - 1) }
    for (y in 0 until h) { seed(0, y); seed(w - 1, y) }
    while (queue.isNotEmpty()) {
        val idx = queue.removeFirst()
        val x = idx % w; val y = idx / w
        val neigh = intArrayOf(idx - 1, idx + 1, idx - w, idx + w)
        val nx = intArrayOf(x - 1, x + 1, x, x); val ny = intArrayOf(y, y, y - 1, y + 1)
        for (k in 0..3) {
            if (nx[k] in 0 until w && ny[k] in 0 until h) {
                val ni = neigh[k]
                if (!isBg[ni] && dist(pixels[ni]) < tolerance) { isBg[ni] = true; queue.add(ni) }
            }
        }
    }
    val out = IntArray(w * h)
    for (i in pixels.indices) {
        val px = pixels[i]
        val alpha = when {
            isBg[i] -> 0
            else -> (dist(px) / tolerance).coerceIn(0.15, 1.0).let { (it * 255).toInt() }
        }
        out[i] = AndroidColor.argb(alpha, AndroidColor.red(px), AndroidColor.green(px), AndroidColor.blue(px))
    }
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
}

// ---------------------------------------------------------------- Collage

data class CellRect(val left: Float, val top: Float, val width: Float, val height: Float)

fun collageCells(template: Int, count: Int): List<CellRect> = when (count) {
    0 -> emptyList()
    1 -> listOf(CellRect(0f, 0f, 1f, 1f))
    else -> when (template % 4) {
        0 -> { // grid
            val cols = kotlin.math.ceil(kotlin.math.sqrt(count.toDouble())).toInt()
            val rows = kotlin.math.ceil(count.toDouble() / cols).toInt()
            (0 until count).map { i ->
                CellRect((i % cols) / cols.toFloat(), (i / cols) / rows.toFloat(), 1f / cols, 1f / rows)
            }
        }
        1 -> // vertical strip
            (0 until count).map { i -> CellRect(i / count.toFloat(), 0f, 1f / count, 1f) }
        2 -> // horizontal strip
            (0 until count).map { i -> CellRect(0f, i / count.toFloat(), 1f, 1f / count) }
        else -> { // big left + stacked right
            val cells = mutableListOf(CellRect(0f, 0f, 0.62f, 1f))
            val rest = count - 1
            for (i in 0 until rest) cells += CellRect(0.62f, i / rest.toFloat(), 0.38f, 1f / rest)
            cells
        }
    }
}

fun renderCollage(bitmaps: List<Bitmap>, cells: List<CellRect>, bg: Int, gapPx: Int): Bitmap {
    val size = 1600
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(bg)
    val paint = Paint().apply { isFilterBitmap = true }
    bitmaps.zip(cells).forEach { (bmp, cell) ->
        val dst = RectF(
            cell.left * size + gapPx / 2, cell.top * size + gapPx / 2,
            (cell.left + cell.width) * size - gapPx / 2, (cell.top + cell.height) * size - gapPx / 2
        )
        // center-crop source into the cell
        val targetRatio = dst.width() / dst.height().coerceAtLeast(1f)
        val srcRatio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
        val srcRect = if (srcRatio > targetRatio) {
            val sw = (bmp.height * targetRatio).toInt().coerceIn(1, bmp.width)
            val x = (bmp.width - sw) / 2
            Rect(x, 0, x + sw, bmp.height)
        } else {
            val sh = (bmp.width / targetRatio).toInt().coerceIn(1, bmp.height)
            val y = (bmp.height - sh) / 2
            Rect(0, y, bmp.width, y + sh)
        }
        canvas.drawBitmap(bmp, srcRect, dst, paint)
    }
    return out
}

@Composable
fun CollageScreen(ctrl: GalleryController, items: List<MediaItem>) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var template by remember { mutableIntStateOf(0) }
    var bgIndex by remember { mutableIntStateOf(0) }
    var gapDp by remember { mutableFloatStateOf(6f) }
    var saving by remember { mutableStateOf(false) }
    val bgs = listOf(AndroidColor.WHITE, AndroidColor.BLACK, AndroidColor.rgb(0xEE, 0xEE, 0xF0))
    var bitmaps by remember(items) { mutableStateOf<List<Bitmap>>(emptyList()) }
    LaunchedEffect(items) {
        bitmaps = withContext(Dispatchers.IO) {
            items.mapNotNull { PhotoRepository.loadBitmap(ctx, it, 900) }
        }
    }
    val cells = collageCells(template, items.size)
    Column(Modifier.fillMaxSize().background(palette.background)) {
        ToolTopBar("COLLAGE", onCancel = { ctrl.collageItems = null }, onDone = {
            if (saving) return@ToolTopBar
            if (bitmaps.isEmpty()) return@ToolTopBar
            saving = true
            scope.launch {
                val saved = withContext(Dispatchers.IO) {
                    val collage = renderCollage(bitmaps, cells, bgs[bgIndex], (gapDp * 3).roundToInt())
                    PhotoRepository.saveBitmapCopy(ctx, collage, "Collage")
                }
                saving = false
                saveEditedCopyAndOpen(ctx, ctrl, saved) { ctrl.collageItems = null }
            }
        }, saving = saving)
        Box(Modifier.weight(1f).fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
            BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))) {
                val bw = maxWidth; val bh = maxHeight
                Box(Modifier.fillMaxSize().background(if (bgIndex == 1) Color.Black else Color.White))
                cells.forEachIndexed { i, cell ->
                    val item = items.getOrNull(i) ?: return@forEachIndexed
                    Box(
                        Modifier.offset(x = bw * cell.left + (gapDp / 2).dp, y = bh * cell.top + (gapDp / 2).dp)
                            .size(width = bw * cell.width - gapDp.dp, height = bh * cell.height - gapDp.dp)
                    ) {
                        MediaThumb(item, Modifier.fillMaxSize(), requestPx = 480)
                    }
                }
                if (bitmaps.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.CircularProgressIndicator(color = palette.blue)
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(palette.surface).padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Grid", "Vertical", "Horizontal", "Big + Side").forEachIndexed { i, label ->
                    val sel = template == i
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(if (sel) palette.textPrimary else palette.surfaceElevated)
                            .clickable { template = i }.padding(horizontal = 16.dp, vertical = 10.dp)
                    ) { Text(label, color = if (sel) palette.background else palette.textPrimary, fontSize = 13.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal) }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Background", color = palette.textSecondary, fontSize = 13.sp)
                bgs.forEachIndexed { i, c ->
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(Color(c))
                            .border(if (bgIndex == i) 3.dp else 1.dp, if (bgIndex == i) palette.blue else palette.separator, CircleShape)
                            .clickable { bgIndex = i }
                    )
                }
                Spacer(Modifier.weight(1f))
                Text("Spacing ${gapDp.toInt()}dp", color = palette.textSecondary, fontSize = 13.sp)
            }
            RulerSlider(gapDp, 0f..24f) { gapDp = it }
        }
    }
}

// ---------------------------------------------------------------- Memory editor

@Composable
fun MemoryEditScreen(ctrl: GalleryController, initialItems: List<MediaItem>, title: String) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    var items by remember(initialItems) { mutableStateOf(initialItems) }
    var editableTitle by remember(title) { mutableStateOf(title) }
    var showAdd by remember { mutableStateOf(false) }
    var addSelected by remember { mutableStateOf<Set<String>>(emptySet()) }

    Column(Modifier.fillMaxSize().background(palette.background)) {
        ToolTopBar("EDIT MEMORY", onCancel = { ctrl.memoryEditItems = null }, onDone = {
            ctrl.createAlbum(editableTitle.ifBlank { "Memory" }, items.map { it.key })
            toast(ctx, "Memory saved to Albums")
            ctrl.memoryEditItems = null
        })
        Column(Modifier.padding(horizontal = 18.dp)) {
            GlassTextField(editableTitle, { editableTitle = it }, "Memory title", Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Text("${items.size} photos • Saved as an album when you tap Done", color = palette.textSecondary, fontSize = 13.sp)
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(items, key = { it.key }) { item ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(palette.surfaceElevated).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(56.dp).clip(RoundedCornerShape(10.dp))) { MediaThumb(item, Modifier.fillMaxSize(), requestPx = 200) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.displayName, color = palette.textPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(fmtDateShort(item.dateTakenMs), color = palette.textSecondary, fontSize = 12.sp)
                    }
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(palette.red.copy(alpha = 0.15f))
                            .clickable { items = items.filter { it.key != item.key } },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Filled.Close, contentDescription = "Remove", tint = palette.red, modifier = Modifier.size(17.dp)) }
                }
            }
            item {
                LiquidGlassPillButton(onClick = { showAdd = true; addSelected = emptySet() }, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = palette.blue, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Photos", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
    if (showAdd) {
        GlassSheet(onDismiss = { showAdd = false }) {
            Text("Add Photos", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(420.dp)) {
                MediaGrid(
                    items = ctrl.visibleItems().filter { v -> items.none { it.key == v.key } },
                    columns = ctrl.gridCols, showHeaders = false,
                    selectionMode = true, selected = addSelected,
                    onTap = { addSelected = addSelected.toggleKey(it.key) },
                    onLongPress = { addSelected = addSelected.toggleKey(it.key) }
                )
            }
            Spacer(Modifier.height(12.dp))
            LiquidGlassPillButton(
                onClick = {
                    val add = ctrl.visibleItems().filter { it.key in addSelected }
                    items = items + add
                    showAdd = false
                },
                modifier = Modifier.fillMaxWidth(), tintColor = if (addSelected.isEmpty()) null else palette.blue
            ) {
                Text("Add ${addSelected.size} Photos", color = if (addSelected.isEmpty()) palette.textSecondary else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun Set<String>.toggleKey(k: String): Set<String> = if (k in this) this - k else this + k
