package com.ganesh.gallery

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ---------------------------------------------------------------- shared helpers

/** Keeps [top] where [mask] alpha is opaque, [bottom] elsewhere (mask scaled to fit). */
fun compositeMasked(top: Bitmap, bottom: Bitmap, mask: Bitmap): Bitmap {
    val m = if (mask.width != top.width || mask.height != top.height)
        Bitmap.createScaledBitmap(mask, top.width, top.height, true) else mask
    val out = bottom.copy(Bitmap.Config.ARGB_8888, true)
    val layer = Bitmap.createBitmap(top.width, top.height, Bitmap.Config.ARGB_8888)
    val lc = Canvas(layer)
    lc.drawBitmap(top, 0f, 0f, null)
    val mp = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    lc.drawBitmap(m, 0f, 0f, mp)
    Canvas(out).drawBitmap(layer, 0f, 0f, null)
    return out
}

/** Feathered radial alpha mask (255 inside, fading to 0 at [radius], normalized units). */
fun radialMask(src: Bitmap, cx: Float, cy: Float, radius: Float): Bitmap {
    val w = src.width; val h = src.height
    val out = IntArray(w * h)
    val aspect = w.toFloat() / max(1, h)
    for (y in 0 until h) {
        for (x in 0 until w) {
            val dx = (x.toFloat() / w - cx) * aspect
            val dy = y.toFloat() / h - cy
            val d = kotlin.math.sqrt(dx * dx + dy * dy) / max(0.001f, radius)
            val a = ((1f - d) / 0.45f).coerceIn(0f, 1f)
            val av = (a * 255).toInt()
            out[y * w + x] = AndroidColor.argb(av, av, av, av)
        }
    }
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
}

/** Sky = non-subject pixels above the subject's top edge in each column, feathered. */
fun skyMaskFromSubject(src: Bitmap, fg: Bitmap): Bitmap {
    val subj = subjectMaskFromFg(src, fg)
    val w = src.width; val h = src.height
    val px = IntArray(w * h)
    subj.getPixels(px, 0, w, 0, 0, w, h)
    val out = IntArray(w * h)
    for (x in 0 until w) {
        var firstSubject = h
        for (y in 0 until h) {
            if (AndroidColor.red(px[y * w + x]) > 110) { firstSubject = y; break }
        }
        val feather = max(6, h / 14)
        for (y in 0 until h) {
            val a = when {
                y < firstSubject - feather -> 255
                y < firstSubject -> ((firstSubject - y).toFloat() / feather * 255).toInt().coerceIn(0, 255)
                else -> 0
            }
            out[y * w + x] = AndroidColor.argb(a, a, a, a)
        }
    }
    val small = Bitmap.createScaledBitmap(Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888), max(8, w / 4), max(8, h / 4), true)
    return Bitmap.createScaledBitmap(small, w, h, true)
}

fun gradientSkyBitmap(w: Int, h: Int, stops: List<Int>): Bitmap {
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val gradient = android.graphics.LinearGradient(
        0f, 0f, 0f, h.toFloat(), stops.toIntArray(), null, android.graphics.Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = gradient })
    return bmp
}

/** Fit rect for an image inside a box: [left, top, width, height] in box pixels. */
fun fitRectF(boxW: Float, boxH: Float, imgW: Int, imgH: Int): FloatArray {
    val sc = min(boxW / imgW, boxH / imgH)
    val rw = imgW * sc; val rh = imgH * sc
    return floatArrayOf((boxW - rw) / 2f, (boxH - rh) / 2f, rw, rh)
}

fun toNormalized(off: Offset, boxW: Float, boxH: Float, imgW: Int, imgH: Int): Offset? {
    val r = fitRectF(boxW, boxH, imgW, imgH)
    val x = (off.x - r[0]) / r[2]; val y = (off.y - r[1]) / r[3]
    return if (x in 0f..1f && y in 0f..1f) Offset(x, y) else null
}

@Composable
private fun ColumnScope.ToolPreviewBox(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { content() }
}

// ---------------------------------------------------------------- Color Splash

@Composable
fun ColorSplashScreen(ctrl: GalleryController, item: MediaItem) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var inverse by remember(item.key) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val splashBmp by produceState<Bitmap?>(null, item.key, inverse) {
        try {
            val s = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, item, 1600) }
            if (s != null) {
                value = withContext(Dispatchers.IO) {
                    val fg = AiVision.segmentSubject(ctx, item)
                    val m = if (fg != null) subjectMaskFromFg(s, fg) else radialMask(s, 0.5f, 0.45f, 0.62f)
                    val gray = applyEdits(s, 0, false, false, 0f, 0, 0, 0, "Mono", "Free")
                    if (inverse) compositeMasked(gray, s, m) else compositeMasked(s, gray, m)
                }
            }
        } catch (_: Exception) { value = null }
    }
    Column(Modifier.fillMaxSize().background(palette.background)) {
        ToolTopBar("COLOR SPLASH", onCancel = { ctrl.splashItem = null }, onDone = {
            val bmp = splashBmp ?: return@ToolTopBar
            if (saving) return@ToolTopBar
            saving = true
            scope.launch {
                val saved = withContext(Dispatchers.IO) { PhotoRepository.saveBitmapCopy(ctx, bmp, item.baseName) }
                saving = false
                saveEditedCopyAndOpen(ctx, ctrl, saved) { ctrl.splashItem = null }
            }
        }, saving = saving)
        ToolPreviewBox {
            val b = splashBmp
            if (b == null) androidx.compose.material3.CircularProgressIndicator(color = palette.blue)
            else Image(b.asImageBitmap(), contentDescription = item.displayName, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        Column(Modifier.fillMaxWidth().background(palette.surface).padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(false to "Color subject", true to "Color background").forEach { (inv, label) ->
                    val sel = inverse == inv
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(if (sel) palette.textPrimary else palette.surfaceElevated)
                            .clickable { inverse = inv }.padding(horizontal = 16.dp, vertical = 10.dp)
                    ) { Text(label, color = if (sel) palette.background else palette.textPrimary, fontSize = 14.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("The subject keeps its color while the background goes black & white${if (inverse) " — inverted here" else ""}. Detected on-device.", color = palette.textSecondary, fontSize = 12.sp)
        }
    }
}

// ---------------------------------------------------------------- Sky Replacement

@Composable
fun SkyReplaceScreen(ctrl: GalleryController, item: MediaItem) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val presets = listOf(
        "Sunset" to listOf(0xFF2E1A47.toInt(), 0xFFB83A5A.toInt(), 0xFFF7A531.toInt()),
        "Clear Day" to listOf(0xFF1B6CA8.toInt(), 0xFF5DB9E8.toInt(), 0xFFCDEFFD.toInt()),
        "Golden Hour" to listOf(0xFF35507A.toInt(), 0xFFE8956D.toInt(), 0xFFF7C873.toInt()),
        "Storm" to listOf(0xFF23282E.toInt(), 0xFF4A5568.toInt(), 0xFF8A97A5.toInt()),
        "Dusk" to listOf(0xFF1B1035.toInt(), 0xFF5B2A72.toInt(), 0xFFC86DD7.toInt())
    )
    var presetIndex by remember(item.key) { mutableIntStateOf(0) }
    val skyBmp by produceState<Bitmap?>(null, item.key, presetIndex) {
        try {
            val s = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, item, 1600) }
            if (s != null) {
                value = withContext(Dispatchers.IO) {
                    val fg = AiVision.segmentSubject(ctx, item)
                    val mask = if (fg != null) skyMaskFromSubject(s, fg) else buildSkyMask(s)
                    val sky = gradientSkyBitmap(s.width, s.height, presets[presetIndex].second)
                    compositeMasked(sky, s, mask)
                }
            }
        } catch (_: Exception) { value = null }
    }
    Column(Modifier.fillMaxSize().background(palette.background)) {
        ToolTopBar("REPLACE SKY", onCancel = { ctrl.skyItem = null }, onDone = {
            val bmp = skyBmp ?: return@ToolTopBar
            if (saving) return@ToolTopBar
            saving = true
            scope.launch {
                val saved = withContext(Dispatchers.IO) { PhotoRepository.saveBitmapCopy(ctx, bmp, item.baseName) }
                saving = false
                saveEditedCopyAndOpen(ctx, ctrl, saved) { ctrl.skyItem = null }
            }
        }, saving = saving)
        ToolPreviewBox {
            val b = skyBmp
            if (b == null) androidx.compose.material3.CircularProgressIndicator(color = palette.blue)
            else Image(b.asImageBitmap(), contentDescription = item.displayName, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        Column(Modifier.fillMaxWidth().background(palette.surface).padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                presets.forEachIndexed { idx, (label, stops) ->
                    val sel = idx == presetIndex
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp).clip(RoundedCornerShape(14.dp)).clickable { presetIndex = idx }) {
                        Box(
                            Modifier.size(52.dp).clip(CircleShape)
                                .background(Brush.verticalGradient(stops.map { Color(it) }))
                                .then(if (sel) Modifier.background(Color.Transparent) else Modifier)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(label, color = if (sel) palette.textPrimary else palette.textSecondary, fontSize = 11.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Replaces the sky above the subject with a gradient sky. Detected on-device.", color = palette.textSecondary, fontSize = 12.sp)
        }
    }
}

// ---------------------------------------------------------------- Smart Crop

@Composable
fun SmartCropScreen(ctrl: GalleryController, item: MediaItem) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var src by remember(item.key) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.key) { src = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, item, 1600) } }
    val aspects = listOf("1:1" to 1f, "4:5" to 0.8f, "3:4" to 0.75f, "9:16" to 0.5625f, "16:9" to 1.7778f)
    var aspectIdx by remember(item.key) { mutableIntStateOf(0) }
    val centroid by produceState(0.5f to 0.5f, item.key) {
        value = withContext(Dispatchers.IO) {
            try {
                val fg = AiVision.segmentSubject(ctx, item)
                if (fg != null) {
                    var sx = 0.0; var sy = 0.0; var sa = 0.0
                    val px = IntArray(fg.width * fg.height)
                    fg.getPixels(px, 0, fg.width, 0, 0, fg.width, fg.height)
                    var idx = 0
                    while (idx < px.size) {
                        val a = AndroidColor.alpha(px[idx]).toDouble()
                        if (a > 10) {
                            sx += (idx % fg.width) * a; sy += (idx / fg.width) * a; sa += a
                        }
                        idx += 6
                    }
                    if (sa > 0) return@withContext ((sx / sa / fg.width).toFloat() to (sy / sa / fg.height).toFloat())
                }
            } catch (_: Exception) {}
            try {
                val s = PhotoRepository.loadBitmap(ctx, item, 900)
                val faces = if (s != null) AiVision.facesForBitmap(s) else emptyList()
                if (faces.isNotEmpty()) {
                    val cx = faces.map { (it.left + it.right) / 2f }.average().toFloat()
                    val cy = faces.map { (it.top + it.bottom) / 2f }.average().toFloat()
                    return@withContext cx to cy
                }
            } catch (_: Exception) {}
            0.5f to 0.5f
        }
    }
    var userCenter by remember(item.key, aspectIdx) { mutableStateOf<Pair<Float, Float>?>(null) }
    var saving by remember { mutableStateOf(false) }
    val density = LocalDensity.current

    fun cropWinFracs(s: Bitmap, aspect: Float): Pair<Float, Float> {
        val imgAspect = s.width.toFloat() / s.height
        return if (aspect > imgAspect) 1f to (imgAspect / aspect) else (aspect / imgAspect) to 1f
    }
    fun clampedCenter(c: Pair<Float, Float>, s: Bitmap, aspect: Float): Pair<Float, Float> {
        val (wf, hf) = cropWinFracs(s, aspect)
        return c.first.coerceIn(wf / 2f, 1f - wf / 2f) to c.second.coerceIn(hf / 2f, 1f - hf / 2f)
    }

    Column(Modifier.fillMaxSize().background(palette.background)) {
        ToolTopBar("SMART CROP", onCancel = { ctrl.smartCropItem = null }, onDone = {
            val s = src ?: return@ToolTopBar
            if (saving) return@ToolTopBar
            saving = true
            scope.launch {
                val aspect = aspects[aspectIdx].second
                val center = clampedCenter(userCenter ?: centroid, s, aspect)
                val (wf, hf) = cropWinFracs(s, aspect)
                val cw = (s.width * wf).toInt().coerceIn(1, s.width)
                val ch = (s.height * hf).toInt().coerceIn(1, s.height)
                val x = ((center.first * s.width - cw / 2f).roundToInt()).coerceIn(0, s.width - cw)
                val y = ((center.second * s.height - ch / 2f).roundToInt()).coerceIn(0, s.height - ch)
                val saved = withContext(Dispatchers.IO) {
                    try {
                        val cropped = Bitmap.createBitmap(s, x, y, cw, ch)
                        PhotoRepository.saveBitmapCopy(ctx, cropped, item.baseName)
                    } catch (_: Exception) { null }
                }
                saving = false
                saveEditedCopyAndOpen(ctx, ctrl, saved) { ctrl.smartCropItem = null }
            }
        }, saving = saving)
        ToolPreviewBox {
            val s = src
            if (s == null) {
                androidx.compose.material3.CircularProgressIndicator(color = palette.blue)
            } else {
                val aspect = aspects[aspectIdx].second
                val center = clampedCenter(userCenter ?: centroid, s, aspect)
                val (wf, hf) = cropWinFracs(s, aspect)
                BoxWithConstraints(
                    Modifier.fillMaxSize()
                        .pointerInput(item.key, aspectIdx, s.width) {
                            detectDragGestures(onDrag = { change, _ ->
                                change.consume()
                                val n = toNormalized(change.position, size.width.toFloat(), size.height.toFloat(), s.width, s.height)
                                if (n != null) userCenter = clampedCenter(n.x to n.y, s, aspect)
                            })
                        }
                ) {
                    Image(s.asImageBitmap(), contentDescription = item.displayName, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    val fit = fitRectF(with(LocalDensity.current) { maxWidth.toPx() }, with(LocalDensity.current) { maxHeight.toPx() }, s.width, s.height)
                    val cropL = fit[0] + (center.first - wf / 2f) * fit[2]
                    val cropT = fit[1] + (center.second - hf / 2f) * fit[3]
                    val cropW = wf * fit[2]; val cropH = hf * fit[3]
                    ComposeCanvas(Modifier.fillMaxSize()) {
                        val dim = Color.Black.copy(alpha = 0.45f)
                        drawRect(dim, Offset(fit[0], fit[1]), Size(fit[2], cropT - fit[1]))
                        drawRect(dim, Offset(fit[0], cropT + cropH), Size(fit[2], fit[1] + fit[3] - (cropT + cropH)))
                        drawRect(dim, Offset(fit[0], cropT), Size(cropL - fit[0], cropH))
                        drawRect(dim, Offset(cropL + cropW, cropT), Size(fit[0] + fit[2] - (cropL + cropW), cropH))
                        drawRect(Color.White, Offset(cropL, cropT), Size(cropW, cropH), style = Stroke(width = 2.5f))
                        val third = Color.White.copy(alpha = 0.35f)
                        for (i in 1..2) {
                            drawLine(third, Offset(cropL + cropW * i / 3f, cropT), Offset(cropL + cropW * i / 3f, cropT + cropH), 1f)
                            drawLine(third, Offset(cropL, cropT + cropH * i / 3f), Offset(cropL + cropW, cropT + cropH * i / 3f), 1f)
                        }
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(palette.surface).padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                aspects.forEachIndexed { idx, (label, _) ->
                    val sel = idx == aspectIdx
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(if (sel) palette.textPrimary else palette.surfaceElevated)
                            .clickable { aspectIdx = idx }.padding(horizontal = 14.dp, vertical = 9.dp)
                    ) { Text(label, color = if (sel) palette.background else palette.textPrimary, fontSize = 13.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Framed on the subject automatically — drag the photo to adjust the crop.", color = palette.textSecondary, fontSize = 12.sp)
        }
    }
}

// ---------------------------------------------------------------- Hue Shift

fun hueShiftBitmap(src: Bitmap, targetHue: Float, shiftDeg: Float): Bitmap {
    val w = src.width; val h = src.height
    val px = IntArray(w * h)
    src.getPixels(px, 0, w, 0, 0, w, h)
    val hsv = FloatArray(3)
    val out = IntArray(px.size)
    for (i in px.indices) {
        val c = px[i]
        AndroidColor.RGBToHSV(AndroidColor.red(c), AndroidColor.green(c), AndroidColor.blue(c), hsv)
        var dh = abs(hsv[0] - targetHue)
        if (dh > 180f) dh = 360f - dh
        val falloff = (1f - dh / 55f).coerceIn(0f, 1f)
        val satWeight = 0.25f + 0.75f * hsv[1]
        hsv[0] = (hsv[0] + shiftDeg * falloff * satWeight + 360f) % 360f
        out[i] = AndroidColor.HSVToColor(AndroidColor.alpha(c), hsv)
    }
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
}

@Composable
fun HueShiftScreen(ctrl: GalleryController, item: MediaItem) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var srcLo by remember(item.key) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.key) { srcLo = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, item, 900) } }
    var pickedHue by remember(item.key) { mutableStateOf<Float?>(null) }
    var pickedColor by remember(item.key) { mutableStateOf<Int?>(null) }
    var shift by remember(item.key) { mutableFloatStateOf(-90f) }
    var saving by remember { mutableStateOf(false) }
    val preview by produceState<Bitmap?>(null, srcLo, pickedHue, (shift / 5f).roundToInt()) {
        val s = srcLo; val hue = pickedHue
        if (s != null && hue != null) {
            value = withContext(Dispatchers.IO) {
                try { hueShiftBitmap(s, hue, shift) } catch (_: Exception) { null }
            }
        }
    }
    Column(Modifier.fillMaxSize().background(palette.background)) {
        ToolTopBar("HUE SHIFT", onCancel = { ctrl.hueItem = null }, onDone = {
            val hue = pickedHue ?: run { toast(ctx, "Tap a color in the photo first"); return@ToolTopBar }
            if (saving) return@ToolTopBar
            saving = true
            scope.launch {
                val saved = withContext(Dispatchers.IO) {
                    val full = PhotoRepository.loadBitmap(ctx, item, 1600)
                    if (full == null) null else PhotoRepository.saveBitmapCopy(ctx, hueShiftBitmap(full, hue, shift), item.baseName)
                }
                saving = false
                saveEditedCopyAndOpen(ctx, ctrl, saved) { ctrl.hueItem = null }
            }
        }, saving = saving)
        ToolPreviewBox {
            val lo = srcLo
            if (lo == null) {
                androidx.compose.material3.CircularProgressIndicator(color = palette.blue)
            } else {
                Box(
                    Modifier.fillMaxSize().pointerInput(item.key) {
                        detectTapGestures(onTap = { off ->
                            val n = toNormalized(off, size.width.toFloat(), size.height.toFloat(), lo.width, lo.height)
                            if (n != null) {
                                val px = (n.x * lo.width).toInt().coerceIn(0, lo.width - 1)
                                val py = (n.y * lo.height).toInt().coerceIn(0, lo.height - 1)
                                val c = lo.getPixel(px, py)
                                val hsv = FloatArray(3)
                                AndroidColor.RGBToHSV(AndroidColor.red(c), AndroidColor.green(c), AndroidColor.blue(c), hsv)
                                pickedHue = hsv[0]
                                pickedColor = c
                            }
                        })
                    }
                ) {
                    Image(
                        (preview ?: lo).asImageBitmap(), contentDescription = item.displayName,
                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit
                    )
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(palette.surface).padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val pc = pickedColor
                if (pc != null) {
                    Box(Modifier.size(26.dp).clip(CircleShape).background(Color(pc)).border(1.5.dp, palette.separator, CircleShape))
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    if (pc == null) "Tap a color in the photo to pick it" else "Picked color — drag to shift its hue",
                    color = palette.textSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(6.dp))
            EditSliderRow("Hue shift", "${shift.toInt()}°", shift, -180f..180f) { shift = it }
        }
    }
}

// ---------------------------------------------------------------- 3D Parallax

@Composable
fun ParallaxScreen(ctrl: GalleryController, item: MediaItem) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(-1f) }
    var exportCancelled by remember { mutableStateOf(false) }
    val layers by produceState<Pair<Bitmap, Bitmap>?>(null, item.key) {
      try {
        value = withContext(Dispatchers.IO) {
            val s = PhotoRepository.loadBitmap(ctx, item, 1280) ?: return@withContext null
            val fg = AiVision.segmentSubject(ctx, item)
            val bgSmall = Bitmap.createScaledBitmap(s, max(8, s.width / 8), max(8, s.height / 8), true)
            val bg = Bitmap.createScaledBitmap(bgSmall, s.width, s.height, true)
            val fgLayer: Bitmap = if (fg != null) {
                val mask = subjectMaskFromFg(s, fg)
                val w = s.width; val h = s.height
                val sp = IntArray(w * h); s.getPixels(sp, 0, w, 0, 0, w, h)
                val mp = IntArray(w * h); mask.getPixels(mp, 0, w, 0, 0, w, h)
                val out = IntArray(w * h)
                for (i in sp.indices) {
                    out[i] = AndroidColor.argb(AndroidColor.red(mp[i]), AndroidColor.red(sp[i]), AndroidColor.green(sp[i]), AndroidColor.blue(sp[i]))
                }
                Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
            } else s
            bg to fgLayer
        }
      } catch (_: Exception) { value = null }
    }
    val phase = remember(item.key) { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(item.key) {
        while (true) {
            phase.animateTo(1f, androidx.compose.animation.core.tween(2800))
            phase.animateTo(0f, androidx.compose.animation.core.tween(2800))
        }
    }
    val densityPx = LocalDensity.current.density
    fun drawLayer(canvas: Canvas, layer: Bitmap, zoom: Float, panX: Float, panY: Float, w: Int, h: Int) {
        val scale = max(w.toFloat() / layer.width, h.toFloat() / layer.height) * zoom
        val dw = layer.width * scale; val dh = layer.height * scale
        val m = android.graphics.Matrix().apply {
            setScale(scale, scale)
            postTranslate((w - dw) / 2f + panX, (h - dh) / 2f + panY)
        }
        canvas.drawBitmap(layer, m, Paint().apply { isFilterBitmap = true })
    }
    fun startExport(asGif: Boolean) {
        val pair = layers ?: return
        if (saving) return
        saving = true
        exportCancelled = false
        exportProgress = 0f
        scope.launch {
            val (bg, fgLayer) = pair
            val saved = withContext(Dispatchers.IO) {
                if (asGif) {
                    val frames = (0 until 24).map { idx ->
                        val u = idx / 23f
                        val out = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(out)
                        canvas.drawColor(AndroidColor.BLACK)
                        val pan = (0.5f - u)
                        drawLayer(canvas, bg, 1.18f, pan * 36f, pan * 12f, 640, 360)
                        drawLayer(canvas, fgLayer, 1.08f, pan * 10f, pan * 4f, 640, 360)
                        out
                    }
                    GifEncoder.saveGif(ctx, frames, 8, item.baseName + "_3d")
                } else {
                    val fps = 20; val total = 60
                    VideoRender.FrameEncoder(ctx, 1280, 720, fps).encode(total, frameAt = { idx ->
                        val u = idx / (total - 1).toFloat()
                        val out = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(out)
                        canvas.drawColor(AndroidColor.BLACK)
                        val pan = (0.5f - u)
                        drawLayer(canvas, bg, 1.18f, pan * 72f, pan * 24f, 1280, 720)
                        drawLayer(canvas, fgLayer, 1.08f, pan * 20f, pan * 8f, 1280, 720)
                        out
                    }, onProgress = { p -> exportProgress = p }, isCancelled = { exportCancelled })
                }
            }
            saving = false
            exportProgress = -1f
            saveEditedCopyAndOpen(ctx, ctrl, saved) { ctrl.parallaxItem = null }
        }
    }
    Column(Modifier.fillMaxSize().background(palette.background)) {
        ToolTopBar("3D PARALLAX", onCancel = { ctrl.parallaxItem = null }, onDone = { startExport(false) }, saving = saving)
        ToolPreviewBox {
            val pair = layers
            if (pair == null) {
                androidx.compose.material3.CircularProgressIndicator(color = palette.blue)
            } else {
                val (bg, fgLayer) = pair
                val pan = 0.5f - phase.value
                Box(Modifier.fillMaxSize().padding(18.dp).clip(RoundedCornerShape(20.dp))) {
                    Image(
                        bg.asImageBitmap(), contentDescription = null,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            translationX = pan * 34f * densityPx; translationY = pan * 12f * densityPx
                            scaleX = 1.18f; scaleY = 1.18f
                        },
                        contentScale = ContentScale.Crop
                    )
                    Image(
                        fgLayer.asImageBitmap(), contentDescription = item.displayName,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            translationX = pan * 10f * densityPx; translationY = pan * 4f * densityPx
                            scaleX = 1.08f; scaleY = 1.08f
                        },
                        contentScale = ContentScale.Crop
                    )
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(palette.surface).padding(horizontal = 18.dp, vertical = 14.dp)) {
            Text("The subject floats in front of a moving background. Done exports an MP4 movie.", color = palette.textSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            LiquidGlassPillButton(onClick = { startExport(true) }, modifier = Modifier.fillMaxWidth()) {
                Text("Export as GIF instead", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    if (exportProgress >= 0f) {
        GlassDialog(onDismiss = { exportCancelled = true }) {
            Text("Rendering 3D photo…", color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            androidx.compose.material3.LinearProgressIndicator(progress = { exportProgress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Text("${(exportProgress.coerceIn(0f, 1f) * 100).toInt()}%", color = palette.textSecondary, fontSize = 13.sp)
            Spacer(Modifier.height(14.dp))
            LiquidGlassPillButton(onClick = { exportCancelled = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Cancel", color = palette.blue, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// ---------------------------------------------------------------- Text & Translate

@Composable
fun TextTranslateScreen(ctrl: GalleryController, item: MediaItem) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var src by remember(item.key) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.key) { src = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, item, 1400) } }
    val lines by produceState<List<AiVision.OcrLine>>(emptyList(), src) {
        val s = src
        if (s != null) value = withContext(Dispatchers.IO) { AiVision.ocrLines(s) }
    }
    var showBoxes by remember(item.key) { mutableStateOf(true) }
    var translating by remember(item.key) { mutableStateOf(false) }
    val languages = listOf(
        "en" to "English", "hi" to "Hindi", "te" to "Telugu", "es" to "Spanish", "fr" to "French",
        "de" to "German", "ja" to "Japanese", "ko" to "Korean", "zh" to "Chinese", "ar" to "Arabic",
        "pt" to "Portuguese", "it" to "Italian", "ru" to "Russian"
    )
    var targetLang by remember(item.key) { mutableStateOf("en") }
    val translations by produceState<List<String>?>(null, item.key, targetLang, translating, lines) {
        if (!translating || lines.isEmpty()) {
            value = null
        } else {
            value = withContext(Dispatchers.IO) {
                val full = lines.joinToString(" ") { it.text }
                val source = AiVision.identifyLanguageCode(full) ?: "en"
                val srcCode = if (source == "und") "en" else source
                lines.map { line -> AiVision.translateText(line.text, srcCode, targetLang) ?: line.text }
            }
        }
    }
    fun copyText(text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Photo text", text))
        toast(ctx, "Copied")
    }
    Column(Modifier.fillMaxSize().background(palette.background)) {
        ToolTopBar("TEXT & TRANSLATE", onCancel = { ctrl.textItem = null }, onDone = {
            val text = if (translating && translations != null) translations!!.joinToString("\n")
                else lines.joinToString("\n") { it.text }
            if (text.isBlank()) toast(ctx, "No text detected in this photo")
            else { copyText(text); ctrl.textItem = null }
        })
        ToolPreviewBox {
            val s = src
            if (s == null) {
                androidx.compose.material3.CircularProgressIndicator(color = palette.blue)
            } else {
                Box(
                    Modifier.fillMaxSize().pointerInput(item.key, lines) {
                        detectTapGestures(onTap = { off ->
                            val n = toNormalized(off, size.width.toFloat(), size.height.toFloat(), s.width, s.height) ?: return@detectTapGestures
                            val word = lines.flatMap { it.words }.firstOrNull { w ->
                                n.x in w.left..w.right && n.y in w.top..w.bottom
                            }
                            if (word != null) copyText(word.text)
                        })
                    }
                ) {
                    Image(s.asImageBitmap(), contentDescription = item.displayName, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    ComposeCanvas(Modifier.fillMaxSize()) {
                        val fit = fitRectF(size.width, size.height, s.width, s.height)
                        fun px(nx: Float) = fit[0] + nx * fit[2]
                        fun py(ny: Float) = fit[1] + ny * fit[3]
                        val linePaint = Paint().apply { isAntiAlias = true }
                        lines.forEachIndexed { li, line ->
                            val l = px(line.left); val t = py(line.top)
                            val r = px(line.right); val b = py(line.bottom)
                            if (showBoxes && !translating) {
                                drawRect(Color.White.copy(alpha = 0.85f), Offset(l, t), Size(r - l, b - t), style = Stroke(width = 1.5f))
                            }
                            val translated = if (translating) translations?.getOrNull(li) else null
                            if (translated != null) {
                                val textPaint = android.graphics.Paint().apply {
                                    isAntiAlias = true
                                    color = AndroidColor.WHITE
                                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                                    textSize = max(10f, (b - t) * 0.72f)
                                    setShadowLayer(4f, 0f, 1f, AndroidColor.BLACK)
                                }
                                val words = translated.split(" ")
                                var lineText = ""
                                var yy = t + textPaint.textSize
                                val maxW = (r - l).coerceAtLeast(40f)
                                fun drawBg(txt: String, yBase: Float) {
                                    val wdt = textPaint.measureText(txt)
                                    val bg = android.graphics.RectF(l - 4f, yBase - textPaint.textSize - 4f, l + wdt + 8f, yBase + 5f)
                                    drawContext.canvas.nativeCanvas.drawRoundRect(bg, 6f, 6f, android.graphics.Paint().apply { color = AndroidColor.argb(170, 0, 0, 0) })
                                    drawContext.canvas.nativeCanvas.drawText(txt, l, yBase, textPaint)
                                }
                                for (word in words) {
                                    val trial = if (lineText.isEmpty()) word else "$lineText $word"
                                    if (textPaint.measureText(trial) > maxW && lineText.isNotEmpty()) {
                                        drawBg(lineText, yy)
                                        lineText = word
                                        yy += textPaint.textSize * 1.25f
                                    } else {
                                        lineText = trial
                                    }
                                }
                                if (lineText.isNotEmpty()) drawBg(lineText, yy)
                            }
                        }
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(palette.surface).padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(false to "Original", true to "Translate").forEach { (tr, label) ->
                    val sel = translating == tr
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(if (sel) palette.textPrimary else palette.surfaceElevated)
                            .clickable { translating = tr }.padding(horizontal = 14.dp, vertical = 9.dp)
                    ) { Text(label, color = if (sel) palette.background else palette.textPrimary, fontSize = 13.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal) }
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    if (showBoxes) "Hide boxes" else "Show boxes", color = palette.blue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { showBoxes = !showBoxes }.padding(6.dp)
                )
            }
            if (translating) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    languages.forEach { (code, name) ->
                        val sel = targetLang == code
                        Box(
                            Modifier.clip(RoundedCornerShape(50)).background(if (sel) palette.blue else palette.surfaceElevated)
                                .clickable { targetLang = code }.padding(horizontal = 12.dp, vertical = 8.dp)
                        ) { Text(name, color = if (sel) Color.White else palette.textPrimary, fontSize = 12.sp) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Tap any word to copy it. Done copies all text (translated when in Translate mode).", color = palette.textSecondary, fontSize = 12.sp)
        }
    }
}
