package com.ganesh.gallery

import android.app.WallpaperManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import java.io.FileOutputStream
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

// ---------------------------------------------------------------- thumbnail

@Composable
fun MediaThumb(item: MediaItem, modifier: Modifier = Modifier, requestPx: Int = 320, contentScale: ContentScale = ContentScale.Crop, showVideoBadge: Boolean = false) {
    val ctx = LocalContext.current
    val palette = LocalIosPalette.current
    var bmp by remember(item.key, requestPx) { mutableStateOf<Bitmap?>(ThumbCache.get(ThumbLoader.cacheKey(item, requestPx))) }
    LaunchedEffect(item.key, requestPx) {
        if (bmp == null) {
            val loaded = ThumbLoader.awaitThumb(ctx, item, requestPx)
            if (loaded != null) bmp = loaded
        }
    }
    val fadeAlpha by animateFloatAsState(if (bmp != null) 1f else 0f, androidx.compose.animation.core.tween(220), label = "thumbFade")
    Box(modifier = modifier.background(palette.surfaceElevated), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) {
            Image(
                bitmap = b.asImageBitmap(), contentDescription = item.displayName,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fadeAlpha },
                contentScale = contentScale
            )
        }
        // (no shimmer animation: dozens of infinite transitions during a fling
        //  were a measurable jank source; the flat placeholder reads just as well
        //  because thumbs usually land within ~100ms)
        if (item.isVideo && showVideoBadge) {
            Box(Modifier.align(Alignment.Center).size(34.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "Video", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
fun FaceCropThumb(hitItem: MediaItem, cx: Float, cy: Float, modifier: Modifier = Modifier) {
    // centre-crop on the detected face: scale about the face point as transform origin
    Box(modifier.clip(CircleShape).background(LocalIosPalette.current.surfaceElevated), contentAlignment = Alignment.Center) {
        MediaThumb(
            hitItem,
            Modifier.fillMaxSize().androidxGraphicsLayer(cx, cy)
        )
    }
}

private fun Modifier.androidxGraphicsLayer(cx: Float, cy: Float): Modifier =
    this.then(androidx.compose.ui.Modifier.graphicsLayer {
        scaleX = 1.85f; scaleY = 1.85f
        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(cx, (cy - 0.05f).coerceIn(0.12f, 0.85f))
    })

// ---------------------------------------------------------------- grid

// Static formatters: creating a SimpleDateFormat per item per recomposition was a
// measurable cost on a 2,000+ photo library. DateTimeFormatter is thread-safe.
private val FMT_MONTH_LABEL = java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())
private val FMT_DAY_LABEL = java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.getDefault())

fun sectionKey(item: MediaItem, grouping: String): Pair<String, String> {
    val date = java.time.Instant.ofEpochMilli(item.dateTakenMs).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    return when (grouping) {
        "Years" -> date.year.toString() to date.year.toString()
        "Days" -> date.toString() to FMT_DAY_LABEL.format(date)
        else -> "%04d-%02d".format(date.year, date.monthValue) to FMT_MONTH_LABEL.format(date)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaGrid(
    items: List<MediaItem>,
    columns: Int,
    modifier: Modifier = Modifier,
    grouping: String = "All",
    showHeaders: Boolean = true,
    selectionMode: Boolean = false,
    selected: Set<String> = emptySet(),
    liveKeys: Set<String> = emptySet(),
    onHeroTap: ((MediaItem, androidx.compose.ui.geometry.Rect?) -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    ratings: Map<String, Pair<Int, Int>> = emptyMap(),
    collapseBursts: Boolean = false,
    showScrubber: Boolean = false,
    topContent: (@Composable () -> Unit)? = null,
    emptyContent: (@Composable () -> Unit)? = null,
    onTap: (MediaItem) -> Unit,
    onLongPress: (MediaItem) -> Unit = {},
    onScrollingChanged: ((Boolean) -> Unit)? = null
) {
    val palette = LocalIosPalette.current
    // plain map (not snapshot state): written from layout callbacks on every
    // scroll frame; snapshot writes + reads here only add churn
    val tileBounds = remember { mutableMapOf<String, androidx.compose.ui.geometry.Rect>() }
    if (items.isEmpty() && emptyContent != null && topContent == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { emptyContent() }
        return
    }
    // Burst stacks: collapse each burst to its largest member (badge shows the count);
    // tapping still opens the full uncropped list in the viewer.
    val collapsed = remember(items, collapseBursts) {
        if (!collapseBursts) items to emptyMap<String, Int>()
        else {
            val groups = DuplicateFinder.bursts(items)
            val counts = groups.associate { g -> g.maxByOrNull { it.sizeBytes }!!.key to g.size }
            val hidden = groups.flatMap { g ->
                val rep = g.maxByOrNull { it.sizeBytes }!!
                g.filter { it.key != rep.key }
            }.map { it.key }.toSet()
            items.filter { it.key !in hidden } to counts
        }
    }
    val displayItems = collapsed.first
    val burstCounts = collapsed.second
    // build rows: headers + chunked item rows (header counts precomputed here,
    // not rescanned per header during composition)
    data class Row(val header: String?, val rowItems: List<MediaItem>?, val sectionLabel: String, val headerCount: Int = 0)
    val rows = remember(displayItems, columns, grouping, showHeaders) {
        val out = mutableListOf<Row>()
        if (!showHeaders) {
            displayItems.chunked(columns).forEach { out += Row(null, it, "") }
        } else {
            val sections = linkedMapOf<String, Pair<String, MutableList<MediaItem>>>()
            for (it in displayItems) {
                val (k, label) = sectionKey(it, grouping)
                val e = sections.getOrPut(k) { label to mutableListOf() }
                e.second += it
            }
            for ((_, v) in sections) {
                out += Row(v.first, null, v.first, v.second.size)
                v.second.chunked(columns).forEach { out += Row(null, it, v.first) }
            }
        }
        out
    }
    // thumbnail size matched to the actual on-screen tile width for this column count
    val gridCtx = LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val screenWidthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val thumbPx = remember(columns, density.density, screenWidthDp) {
        ((screenWidthDp / columns) * density.density).toInt().coerceIn(160, 384)
    }
    // NOTE: scroll position is observed via snapshotFlow below, never read directly
    // in composition — reading firstVisibleItemIndex here recomposed the whole
    // grid on every scroll frame.
    val headerIndexForRow = remember(rows) {
        val out = ArrayList<String>(rows.size)
        var last = ""
        for (r in rows) { if (r.header != null) last = r.header; out += last }
        out
    }
    var scrubbing by remember { mutableStateOf(false) }
    var lastScrubTarget by remember { mutableIntStateOf(-1) }
    val scrubHaptic = LocalHapticFeedback.current
    var scrubLabel by remember { mutableStateOf("") }
    var isScrolling by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(listState, rows, thumbPx) {
        snapshotFlow { listState.firstVisibleItemIndex }.collect { idx ->
            if (rows.isNotEmpty()) {
                scrubLabel = headerIndexForRow.getOrElse(idx.coerceIn(0, rows.lastIndex)) { "" }
                // prefetch the next few rows so tiles are already decoded when scrolled to
                // (subList loop: drop(idx) copied the whole row list on every index change)
                val from = idx.coerceAtLeast(0)
                val to = minOf(rows.size, from + 6)
                val upcoming = mutableListOf<MediaItem>()
                for (ri in from until to) rows[ri].rowItems?.let { upcoming.addAll(it) }
                if (upcoming.isNotEmpty()) ThumbLoader.prefetch(gridCtx, upcoming, thumbPx)
            }
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect {
            isScrolling = it
            onScrollingChanged?.invoke(it)
        }
    }

    Box(modifier.fillMaxSize()) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 110.dp)) {
            if (topContent != null) item(key = "top") { topContent() }
            itemsIndexed(rows, key = { idx, row -> row.header ?: row.rowItems?.firstOrNull()?.key ?: "row_$idx" }) { _, row ->
                if (row.header != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Text(row.header, color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        if (row.headerCount > 0) Text("  ${row.headerCount}", color = palette.textSecondary, fontSize = 13.sp)
                    }
                } else if (row.rowItems != null) {
                    Row(Modifier.fillMaxWidth()) {
                        row.rowItems.forEach { item ->
                            MediaTile(
                                item = item,
                                selectionMode = selectionMode,
                                isSelected = item.key in selected,
                                showLive = item.key in liveKeys || item.isLiveCandidate,
                                stars = ratings[item.key]?.first ?: 0,
                                colorLabel = ratings[item.key]?.second ?: -1,
                                burstCount = burstCounts[item.key] ?: 0,
                                thumbPx = thumbPx,
                                modifier = Modifier.weight(1f),
                                // skip bounds churn while scrolling: rects refresh in the
                                // final layout pass once the fling settles, before any tap
                                onTileBounds = { rect -> if (!isScrolling) tileBounds[item.key] = rect },
                                onTap = {
                                    if (!selectionMode) onHeroTap?.invoke(item, tileBounds[item.key])
                                    onTap(item)
                                },
                                onLongPress = { onLongPress(item) }
                            )
                            Spacer(Modifier.width(1.dp))
                        }
                        repeat(columns - row.rowItems.size) { Spacer(Modifier.weight(1f)); Spacer(Modifier.width(1.dp)) }
                    }
                    Spacer(Modifier.height(1.dp))
                }
            }
            if (items.isEmpty() && emptyContent != null) {
                item(key = "empty") {
                    Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) { emptyContent() }
                }
            }
        }
        if (showScrubber && rows.isNotEmpty()) {
            // iOS date scrubber on the right edge
            Box(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(26.dp)
                    .pointerInput(rows.size) {
                        detectVerticalDragGestures(
                            onDragStart = { off ->
                                scrubbing = true
                                val frac = (off.y / size.height).coerceIn(0f, 1f)
                                val target = (frac * rows.lastIndex).toInt().coerceIn(0, rows.lastIndex)
                                lastScrubTarget = target
                                scope.launch { listState.scrollToItem(target) }
                            },
                            onDragEnd = { scrubbing = false },
                            onDragCancel = { scrubbing = false },
                            onVerticalDrag = { change, _ ->
                                change.consume()
                                val frac = (change.position.y / size.height).coerceIn(0f, 1f)
                                val target = (frac * rows.lastIndex).toInt().coerceIn(0, rows.lastIndex)
                                if (target != lastScrubTarget) {
                                    lastScrubTarget = target
                                    scrubHaptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                }
                                scope.launch { listState.scrollToItem(target) }
                            }
                        )
                    }
            ) {
                // bubble shown while scrubbing / scrolling
                if (scrubbing || isScrolling) {
                    Box(
                        Modifier.align(Alignment.CenterEnd).padding(end = 34.dp)
                            .clip(RoundedCornerShape(14.dp)).background(palette.surfaceElevated.copy(alpha = 0.92f))
                            .border(1.dp, palette.separator.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(scrubLabel.substringBefore("  "), color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaTile(
    item: MediaItem,
    selectionMode: Boolean,
    isSelected: Boolean,
    showLive: Boolean,
    stars: Int = 0,
    colorLabel: Int = -1,
    burstCount: Int = 0,
    modifier: Modifier = Modifier,
    thumbPx: Int = 320,
    onTileBounds: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null,
    onTap: () -> Unit,
    onLongPress: () -> Unit = {}
) {
    val palette = LocalIosPalette.current
    val tileInteraction = remember { MutableInteractionSource() }
    val tilePressed by tileInteraction.collectIsPressedAsState()
    val checkScale by animateFloatAsState(if (isSelected) 1f else 0.4f, spring(), label = "checkPop")
    Box(
        modifier.aspectRatio(1f)
            .graphicsLayer {
                val s = if (tilePressed) 0.96f else 1f
                scaleX = s; scaleY = s
            }
            .then(if (onTileBounds != null) Modifier.onGloballyPositioned { onTileBounds(it.boundsInWindow()) } else Modifier)
            .combinedClickable(
                interactionSource = tileInteraction,
                indication = null,
                onClick = onTap,
                onLongClick = onLongPress
            )
    ) {
        MediaThumb(item, Modifier.fillMaxSize(), requestPx = thumbPx)
        if (burstCount > 1 && !selectionMode) {
            Box(
                Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 3.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.BurstMode, contentDescription = "Burst", tint = Color.White, modifier = Modifier.size(11.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("$burstCount", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (stars > 0 && !selectionMode) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 3.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Star, contentDescription = "Rating", tint = Color(0xFFFF9F0A), modifier = Modifier.size(11.dp))
                    Spacer(Modifier.width(2.dp))
                    Text("$stars", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (colorLabel in 0..4) {
            val labelColors = listOf(Color(0xFFFF3B30), Color(0xFFFFCC00), Color(0xFF34C759), Color(0xFF0A84FF), Color(0xFFBF5AF2))
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(11.dp).clip(CircleShape)
                    .background(labelColors[colorLabel])
                    .border(1.dp, Color.White.copy(alpha = 0.9f), CircleShape)
            )
        }
        if (isSelected && selectionMode) Box(Modifier.fillMaxSize().background(palette.blue.copy(alpha = 0.28f)))
        if (selectionMode) {
            Box(
                Modifier.align(Alignment.TopStart).padding(7.dp).size(26.dp).clip(CircleShape)
                    .background(if (isSelected) palette.blue else Color.White.copy(alpha = 0.28f))
                    .border(1.5.dp, if (isSelected) palette.blue else Color.White.copy(alpha = 0.85f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) Icon(
                    Icons.Filled.Check, contentDescription = "Selected", tint = Color.White,
                    modifier = Modifier.size(16.dp).graphicsLayer { scaleX = checkScale; scaleY = checkScale }
                )
            }
        } else {
            if (showLive) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 5.dp, vertical = 2.dp)
                ) { Text("LIVE", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
            }
            if (item.isVideo) {
                Box(
                    Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(11.dp))
                        Text(fmtDuration(item.durationMs), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- glass sheet / dialog

@Composable
fun AnchoredPopover(
    onDismiss: () -> Unit,
    alignment: Alignment = Alignment.TopEnd,
    topPadding: androidx.compose.ui.unit.Dp = 76.dp,
    endPadding: androidx.compose.ui.unit.Dp = 14.dp,
    startPadding: androidx.compose.ui.unit.Dp = 14.dp,
    width: androidx.compose.ui.unit.Dp = 292.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalIosPalette.current
    val scaleAnim = remember { Animatable(0.85f) }
    val alphaAnim = remember { Animatable(0f) }
    val popScope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        popScope.launch { scaleAnim.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow)) }
        popScope.launch { alphaAnim.animateTo(1f, tween(160)) }
    }
    androidx.activity.compose.BackHandler { onDismiss() }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.22f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() }
        )
        Column(
            Modifier.align(alignment)
                .padding(start = startPadding, end = endPadding, top = topPadding)
                .width(width).heightIn(max = 560.dp)
                .graphicsLayer {
                    scaleX = scaleAnim.value; scaleY = scaleAnim.value
                    alpha = alphaAnim.value
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0f)
                }
                .shadow(18.dp, RoundedCornerShape(28.dp))
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(palette.surfaceElevated.copy(alpha = 0.97f), palette.surface.copy(alpha = 0.95f))))
                .border(1.dp, palette.glassBorderHighlight, RoundedCornerShape(28.dp))
                .padding(10.dp),
            content = content
        )
    }
}

@Composable
fun GlassSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalIosPalette.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var sheetOffset by remember { mutableFloatStateOf(1f) }
    var detent by remember { mutableFloatStateOf(0.88f) }
    val detentAnim by animateFloatAsState(detent, spring(stiffness = Spring.StiffnessMediumLow), label = "sheetDetent")
    var dismissed by remember { mutableStateOf(false) }
    val sheetScope = rememberCoroutineScope()
    fun animateOffsetTo(target: Float) {
        sheetScope.launch {
            val a = Animatable(sheetOffset)
            a.animateTo(target, spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.92f)) { sheetOffset = value }
        }
    }
    LaunchedEffect(Unit) { animateOffsetTo(0f) }
    fun dismiss() { if (!dismissed) { dismissed = true; onDismiss() } }
    androidx.activity.compose.BackHandler { dismiss() }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.38f))
                .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { dismiss() }
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(detentAnim)
                .androidxGraphicsLayerY(sheetOffset)
                .shadow(16.dp, RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .background(Brush.verticalGradient(listOf(palette.surfaceElevated.copy(alpha = 0.995f), palette.surface.copy(alpha = 0.99f))))
                .border(1.dp, palette.glassBorderHighlight, RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .pointerInput(Unit) {
                    var accum = 0f
                    detectVerticalDragGestures(
                        onDragStart = { accum = 0f },
                        onVerticalDrag = { change, drag ->
                            change.consume()
                            accum += drag
                            sheetOffset = (accum / 1000f).coerceIn(-0.15f, 1f)
                        },
                        onDragEnd = {
                            val acc = accum
                            when {
                                acc < -140f -> { detent = 0.94f; animateOffsetTo(0f) }
                                acc > 140f && detent > 0.8f -> { detent = 0.55f; animateOffsetTo(0f) }
                                acc > 140f -> dismiss()
                                acc > 40f && detent > 0.8f -> { detent = 0.55f; animateOffsetTo(0f) }
                                acc > 40f -> dismiss()
                                else -> animateOffsetTo(0f)
                            }
                        },
                        onDragCancel = { animateOffsetTo(0f) }
                    )
                }
                .padding(horizontal = 18.dp, vertical = 10.dp)
        ) {
            Box(
                Modifier.align(Alignment.CenterHorizontally).width(42.dp).height(24.dp)
                    .clickable {
                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        detent = if (detent > 0.8f) 0.55f else 0.92f
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.width(42.dp).height(5.dp).clip(RoundedCornerShape(50)).background(palette.textSecondary.copy(alpha = 0.55f)))
            }
            content()
        }
    }
}

private fun Modifier.androidxGraphicsLayerY(frac: Float): Modifier =
    this.then(androidx.compose.ui.Modifier.graphicsLayer { translationY = frac * 1000f })

@Composable
fun PhotoPreviewOverlay(
    item: MediaItem,
    isFav: Boolean,
    companionItem: MediaItem? = null,
    stars: Int = 0,
    colorLabel: Int = -1,
    onSetRating: ((Int, Int) -> Unit)? = null,
    onSetCover: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onFavoriteToggle: () -> Unit,
    onDelete: () -> Unit,
    onSelect: (() -> Unit)?,
    onInfo: () -> Unit
) {
    val palette = LocalIosPalette.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scaleAnim = remember(item.key) { Animatable(0.82f) }
    val alphaAnim = remember(item.key) { Animatable(0f) }
    val overlayScope = rememberCoroutineScope()
    // Without this, system Back exits the app instead of closing the preview:
    // the root BackHandlers only cover viewer/detail/settings states.
    androidx.activity.compose.BackHandler { onDismiss() }
    LaunchedEffect(item.key) {
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        overlayScope.launch { scaleAnim.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow)) }
        overlayScope.launch { alphaAnim.animateTo(1f, androidx.compose.animation.core.tween(160)) }
    }
    // Videos (and Live Photo motion companions) play muted+looping inside the preview
    val playItem = if (item.isVideo) item else companionItem
    val rawAspect = if (item.width > 0 && item.height > 0) item.width.toFloat() / item.height else null
    val previewCtx = LocalContext.current
    // Stored width/height ignore rotation; correct the card aspect for rotated media
    val displayAspect by produceState<Float?>(rawAspect, item.key, playItem?.key) {
        value = withContext(Dispatchers.IO) {
            try {
                val rot = if (playItem != null) {
                    val r = android.media.MediaMetadataRetriever()
                    try {
                        r.setDataSource(previewCtx, playItem.uri)
                        r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    } finally {
                        try { r.release() } catch (_: Exception) {}
                    }
                } else {
                    previewCtx.contentResolver.openInputStream(item.uri)?.use { ins ->
                        val ex = android.media.ExifInterface(ins)
                        when (ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)) {
                            android.media.ExifInterface.ORIENTATION_ROTATE_90,
                            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 90
                            else -> 0
                        }
                    } ?: 0
                }
                if ((rot == 90 || rot == 270) && rawAspect != null && rawAspect > 0f) 1f / rawAspect else rawAspect
            } catch (_: Exception) { rawAspect }
        }
    }
    val aspect = (displayAspect ?: 1f).coerceIn(0.35f, 2.8f)
    val isPlayingMedia = playItem != null
    var previewPlaying by remember(item.key) { mutableStateOf(true) }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.42f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() }
    ) {
        BoxWithConstraints(
            Modifier.align(Alignment.Center)
                .graphicsLayer {
                    scaleX = scaleAnim.value; scaleY = scaleAnim.value
                    alpha = alphaAnim.value
                }
        ) {
            val maxW = maxWidth * 0.86f
            val maxH = (maxHeight * 0.74f - 84.dp).coerceAtLeast(120.dp)
            val dispW = minOf(maxW, maxH * aspect)
            val dispH = dispW / aspect
        Column(
            Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier.size(width = dispW, height = dispH).clip(RoundedCornerShape(24.dp))
                    .shadow(20.dp, RoundedCornerShape(24.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        if (isPlayingMedia) previewPlaying = !previewPlaying else onDismiss()
                    }
            ) {
                MediaThumb(item, Modifier.fillMaxSize(), requestPx = 900)
                if (playItem != null) {
                    VideoPlayer(playItem, active = previewPlaying, modifier = Modifier.fillMaxSize(), showControls = false, loop = true, startMuted = true)
                }
                if (companionItem != null) {
                    Box(
                        Modifier.align(Alignment.TopStart).padding(10.dp).clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text("LIVE", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (item.isVideo && item.durationMs > 0) {
                    Box(
                        Modifier.align(Alignment.BottomStart).padding(10.dp).clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text("\u25B6 ${fmtDuration(item.durationMs)}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (isPlayingMedia && !previewPlaying) {
                    Box(
                        Modifier.align(Alignment.Center).size(56.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            if (onSetRating != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    for (i in 1..5) {
                        Icon(
                            if (i <= stars) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = "$i stars",
                            tint = if (i <= stars) Color(0xFFFF9F0A) else Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.size(28.dp).padding(2.dp).clip(CircleShape).clickable {
                                onSetRating(if (i == stars) 0 else i, colorLabel)
                            }
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    val labelColors = listOf(Color(0xFFFF3B30), Color(0xFFFFCC00), Color(0xFF34C759), Color(0xFF0A84FF), Color(0xFFBF5AF2))
                    labelColors.forEachIndexed { idx, cv ->
                        Box(
                            Modifier.size(22.dp).clip(CircleShape).background(cv)
                                .border(if (colorLabel == idx) 2.dp else 0.dp, Color.White, CircleShape)
                                .clickable { onSetRating(stars, if (colorLabel == idx) -1 else idx) }
                        )
                        Spacer(Modifier.width(5.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            if (onSetCover != null) {
                Text(
                    "Set as album cover", color = Color(0xFF409CFF), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onSetCover() }.padding(horizontal = 10.dp, vertical = 6.dp)
                )
                Spacer(Modifier.height(8.dp))
            }
            Row(
                Modifier.align(Alignment.CenterHorizontally)
                    .clip(RoundedCornerShape(50))
                    .liquidGlass(RoundedCornerShape(50), palette, elevated = true, tintColor = palette.surfaceElevated)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                @Composable fun PBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, onClick: () -> Unit) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clip(RoundedCornerShape(14.dp))
                            .clickable {
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                onClick()
                            }.padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
                        Text(label, color = tint, fontSize = 9.sp)
                    }
                }
                PBtn(Icons.Filled.Share, "Share", palette.textPrimary) { onShare() }
                PBtn(
                    if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Favorite",
                    if (isFav) Color(0xFFFF2D55) else palette.textPrimary
                ) { onFavoriteToggle() }
                PBtn(Icons.Filled.Info, "Info", palette.textPrimary) { onInfo() }
                PBtn(Icons.Filled.DeleteOutline, "Delete", palette.red) { onDelete() }
                if (onSelect != null) {
                    PBtn(Icons.Filled.CheckCircle, "Select", palette.textPrimary) { onSelect() }
                }
            }
        }
        }
    }
}

@Composable
fun GlassDialog(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalIosPalette.current
    androidx.activity.compose.BackHandler { onDismiss() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.42f)).clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { onDismiss() })
        Column(
            Modifier.fillMaxWidth(0.86f)
                .shadow(16.dp, RoundedCornerShape(26.dp))
                .clip(RoundedCornerShape(26.dp))
                .background(Brush.verticalGradient(listOf(palette.surfaceElevated.copy(alpha = 0.995f), palette.surface.copy(alpha = 0.99f))))
                .border(1.dp, palette.glassBorderHighlight, RoundedCornerShape(26.dp))
                .padding(20.dp),
            content = content
        )
    }
}

@Composable
fun GlassConfirmDialog(
    title: String, message: String, confirmLabel: String, destructive: Boolean = false,
    onDismiss: () -> Unit, onConfirm: () -> Unit
) {
    val palette = LocalIosPalette.current
    GlassDialog(onDismiss) {
        Text(title, color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(message, color = palette.textSecondary, fontSize = 15.sp, lineHeight = 20.sp)
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiquidGlassPillButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                Text("Cancel", color = palette.blue, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            LiquidGlassPillButton(
                onClick = onConfirm, modifier = Modifier.weight(1f),
                tintColor = if (destructive) palette.red else palette.blue
            ) {
                Text(confirmLabel, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun MenuRow(
    icon: ImageVector?, title: String, subtitle: String? = null, destructive: Boolean = false,
    checked: Boolean = false, showChevron: Boolean = false, onClick: () -> Unit
) {
    val palette = LocalIosPalette.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { onClick() }
            .padding(horizontal = 6.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = when { destructive -> palette.red; else -> palette.blue }, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = if (destructive) palette.red else palette.textPrimary, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, color = palette.textSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (checked) Icon(Icons.Filled.Check, contentDescription = "Selected", tint = palette.blue, modifier = Modifier.size(20.dp))
        if (showChevron) Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun SegmentedGlass(options: List<String>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalIosPalette.current
    Row(
        modifier.clip(RoundedCornerShape(50)).liquidGlass(RoundedCornerShape(50), palette, elevated = true).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { opt ->
            val sel = opt == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(50))
                    .background(if (sel) palette.glassSelectedCapsule else Color.Transparent)
                    .clickable(interactionSource = remember(opt) { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { onSelect(opt) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(opt, color = if (sel) palette.textPrimary else palette.textSecondary, fontSize = 14.sp,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

@Composable
fun GlassSearchField(query: String, onQuery: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val palette = LocalIosPalette.current
    Row(
        modifier.clip(RoundedCornerShape(50)).liquidGlass(RoundedCornerShape(50), palette, elevated = true)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.Search, contentDescription = "Search", tint = palette.textSecondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query, onValueChange = onQuery, modifier = Modifier.weight(1f),
            textStyle = TextStyle(color = palette.textPrimary, fontSize = 16.sp),
            singleLine = true, cursorBrush = SolidColor(palette.blue),
            decorationBox = { inner ->
                Box {
                    if (query.isEmpty()) Text(placeholder, color = palette.textSecondary, fontSize = 16.sp)
                    inner()
                }
            }
        )
        if (query.isNotEmpty()) {
            Box(
                Modifier.size(22.dp).clip(CircleShape).background(palette.textSecondary.copy(alpha = 0.35f))
                    .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { onQuery("") },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.Close, contentDescription = "Clear", tint = Color.White, modifier = Modifier.size(13.dp)) }
        }
    }
}

@Composable
fun GlassTextField(value: String, onValue: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, singleLine: Boolean = true, password: Boolean = false) {
    val palette = LocalIosPalette.current
    Box(
        modifier.clip(RoundedCornerShape(16.dp)).background(palette.surfaceElevated.copy(alpha = 0.75f))
            .border(1.dp, palette.separator.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        BasicTextField(
            value = value, onValueChange = onValue, modifier = Modifier.fillMaxWidth(),
            textStyle = TextStyle(color = palette.textPrimary, fontSize = 16.sp),
            singleLine = singleLine, cursorBrush = SolidColor(palette.blue),
            visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) Text(placeholder, color = palette.textSecondary, fontSize = 16.sp)
                    inner()
                }
            }
        )
    }
}

@Composable
fun GlassToast(message: String, actionLabel: String?, onAction: (() -> Unit)?, onDismiss: () -> Unit) {
    val palette = LocalIosPalette.current
    LaunchedEffect(message) {
        kotlinx.coroutines.delay(3800); onDismiss()
    }
    Box(Modifier.fillMaxSize().padding(bottom = 96.dp), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier.padding(horizontal = 18.dp)
                .shadow(12.dp, RoundedCornerShape(24.dp))
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.verticalGradient(listOf(palette.surfaceElevated.copy(alpha = 0.995f), palette.surface.copy(alpha = 0.99f))))
                .border(1.dp, palette.glassBorderHighlight, RoundedCornerShape(24.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(message, Modifier.weight(1f, fill = false), color = palette.textPrimary, fontSize = 14.sp, maxLines = 2)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.width(10.dp))
                Text(actionLabel, color = palette.blue, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onAction(); onDismiss() }.padding(horizontal = 6.dp, vertical = 4.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- photo actions

object PhotoActions {
    fun copyPhoto(ctx: Context, item: MediaItem): Boolean = try {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newUri(ctx.contentResolver, item.displayName, item.uri))
        Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show(); true
    } catch (_: Exception) { false }

    fun copyText(ctx: Context, text: String, label: String = "Photos") {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun printItem(ctx: Context, item: MediaItem, bmp: Bitmap) {
        try {
            val pm = ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager
            val adapter = object : PrintDocumentAdapter() {
                override fun onLayout(oldAttrs: PrintAttributes?, newAttrs: PrintAttributes, signal: CancellationSignal?, callback: LayoutResultCallback, bundle: android.os.Bundle?) {
                    val info = PrintDocumentInfo.Builder("photo").setContentType(PrintDocumentInfo.CONTENT_TYPE_PHOTO)
                        .setPageCount(1).build()
                    callback.onLayoutFinished(info, true)
                }
                override fun onWrite(pages: Array<PageRange>, destination: ParcelFileDescriptor, signal: CancellationSignal?, callback: WriteResultCallback) {
                    try {
                        FileOutputStream(destination.fileDescriptor).use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 92, out) }
                        callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    } catch (e: Exception) { callback.onWriteFailed(e.message) }
                }
            }
            pm.print(item.displayName, adapter, null)
        } catch (_: Exception) { Toast.makeText(ctx, "Couldn't print this photo", Toast.LENGTH_SHORT).show() }
    }

    fun setWallpaper(ctx: Context, bmp: Bitmap): Boolean = try {
        WallpaperManager.getInstance(ctx).setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM)
        true
    } catch (_: Exception) { false }

    /** Writes GPS EXIF into an owned media file via its writable fd; false when not writable. */
    fun applyGps(ctx: Context, item: MediaItem, lat: Double, lon: Double): Boolean {
        if (item.isDemo || item.isVault || item.isVideo) return false
        return try {
            val pfd = ctx.contentResolver.openFileDescriptor(item.uri, "rw") ?: return false
            pfd.use {
                val ex = android.media.ExifInterface(it.fileDescriptor)
                fun dms(abs: Double): String {
                    val deg = abs.toInt()
                    val minFull = (abs - deg) * 60
                    val min = minFull.toInt()
                    val sec = ((minFull - min) * 60 * 1000).roundToInt()
                    return "$deg/1,$min/1,$sec/1000"
                }
                ex.setAttribute(android.media.ExifInterface.TAG_GPS_LATITUDE, dms(kotlin.math.abs(lat)))
                ex.setAttribute(android.media.ExifInterface.TAG_GPS_LATITUDE_REF, if (lat >= 0) "N" else "S")
                ex.setAttribute(android.media.ExifInterface.TAG_GPS_LONGITUDE, dms(kotlin.math.abs(lon)))
                ex.setAttribute(android.media.ExifInterface.TAG_GPS_LONGITUDE_REF, if (lon >= 0) "E" else "W")
                ex.setAttribute(android.media.ExifInterface.TAG_GPS_VERSION_ID, "2.2.0.0")
                ex.saveAttributes()
            }
            true
        } catch (_: Exception) { false }
    }

    fun openInMaps(ctx: Context, lat: Double, lon: Double) {
        try {
            val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon")
            ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) { Toast.makeText(ctx, "No maps app found", Toast.LENGTH_SHORT).show() }
    }

    fun openWith(ctx: Context, item: MediaItem) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(item.uri, if (item.isVideo) "video/*" else "image/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(intent, "Open With"))
        } catch (_: Exception) { Toast.makeText(ctx, "No app can open this", Toast.LENGTH_SHORT).show() }
    }
}

fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

@Composable
fun rememberToastState(): MutableState<Pair<String, String?>?> = remember { mutableStateOf(null) }

// ---------------------------------------------------------------- iOS-style share sheet

data class ShareTarget(val pkg: String, val cls: String, val label: String, val icon: Bitmap?)

private fun drawableToBitmap(d: android.graphics.drawable.Drawable?, size: Int = 96): Bitmap? {
    if (d == null) return null
    return try {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        d.setBounds(0, 0, size, size); d.draw(c)
        bmp
    } catch (_: Exception) { null }
}

@Composable
fun ShareSheet(
    ctrl: GalleryController,
    items: List<MediaItem>,
    onDismiss: () -> Unit,
    onAddToAlbum: () -> Unit,
    onAddSharedAlbum: () -> Unit
) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var included by remember(items) { mutableStateOf(items.map { it.key }.toSet()) }
    val shareList = items.filter { it.key in included }
    var includeLocation by remember { mutableStateOf(true) }
    var blurFaces by remember { mutableStateOf(false) }
    var stripMetadata by remember { mutableStateOf(false) }
    val privacyOn = blurFaces && stripMetadata && !includeLocation
    var nearbyItems by remember { mutableStateOf<List<MediaItem>?>(null) }
    var showOptions by remember { mutableStateOf(false) }
    var hasLocation by remember(items) { mutableStateOf(false) }
    LaunchedEffect(items) {
        hasLocation = withContext(Dispatchers.IO) {
            items.take(6).any { it.lat != null || PhotoRepository.exifLatLon(ctx, it) != null }
        }
    }
    val targets by produceState<List<ShareTarget>>(emptyList(), items.isNotEmpty()) {
        value = withContext(Dispatchers.IO) {
            try {
                val intent = Intent(Intent.ACTION_SEND).setType(if (items.any { it.isVideo }) "video/*" else "image/*")
                val resolved = ctx.packageManager.queryIntentActivities(intent, 0)
                resolved.distinctBy { it.activityInfo.packageName }.take(9).map { ri ->
                    ShareTarget(
                        ri.activityInfo.packageName, ri.activityInfo.name,
                        ri.loadLabel(ctx.packageManager).toString(),
                        drawableToBitmap(ri.loadIcon(ctx.packageManager))
                    )
                }
            } catch (_: Exception) { emptyList() }
        }
    }

    suspend fun prepare(): List<MediaItem> = withContext(Dispatchers.IO) {
        val needsReencode = !includeLocation || stripMetadata || blurFaces
        if (!needsReencode) {
            mediaForSharing(ctx, shareList)
        } else {
            shareList.mapNotNull { item ->
                when {
                    item.isDemo -> mediaForSharing(ctx, listOf(item)).firstOrNull()
                    item.isVideo -> item
                    else -> {
                        var bmp = PhotoRepository.loadBitmap(ctx, item, 1600)
                        if (bmp != null && blurFaces) bmp = AiVision.blurFacesBitmap(bmp)
                        val uri = bmp?.let { shareUriFile(ctx, it) }
                        if (uri != null) item.copy(uri = uri, demoSeed = null) else item
                    }
                }
            }
        }
    }

    @Composable fun PrivacySwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(palette.surface.copy(alpha = 0.7f)).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = palette.textPrimary, fontSize = 15.sp)
                Text(subtitle, color = palette.textSecondary, fontSize = 12.sp)
            }
            androidx.compose.material3.Switch(
                checked = checked, onCheckedChange = onChange,
                colors = androidx.compose.material3.SwitchDefaults.colors(
                    checkedThumbColor = Color.White, checkedTrackColor = palette.green,
                    uncheckedThumbColor = Color.White, uncheckedTrackColor = palette.switchOffTrack
                )
            )
        }
    }

    fun send(target: ShareTarget?) {
        if (shareList.isEmpty()) { toast(ctx, "Select at least one photo"); return }
        scope.launch {
            val prep = prepare()
            if (prep.isEmpty()) { toast(ctx, "Nothing to share"); return@launch }
            val type = if (prep.all { it.isVideo }) "video/*" else "image/*"
            val intent = if (prep.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    putExtra(Intent.EXTRA_STREAM, prep.first().uri); this.type = type
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(prep.map { it.uri })); this.type = type
                }
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            try {
                if (target != null) {
                    intent.component = android.content.ComponentName(target.pkg, target.cls)
                    ctx.startActivity(intent)
                } else {
                    ctx.startActivity(Intent.createChooser(intent, "Share"))
                }
                onDismiss()
            } catch (_: Exception) { toast(ctx, "Couldn't open that app") }
        }
    }

    GlassSheet(onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.size(60.dp).clip(RoundedCornerShape(14.dp)).background(palette.surfaceElevated)) {
                    if (shareList.isNotEmpty()) MediaThumb(shareList.first(), Modifier.fillMaxSize(), requestPx = 240)
                    else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Photo, contentDescription = null, tint = palette.textSecondary) }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("${shareList.size} Photo${if (shareList.size == 1) "" else "s"} Selected", color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.LocationOn, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(
                            when { !hasLocation -> "No location info"; includeLocation -> "Location included"; else -> "Location excluded" },
                            color = palette.textSecondary, fontSize = 13.sp
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                    Row(
                        Modifier.clip(RoundedCornerShape(8.dp)).clickable { showOptions = !showOptions }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Options", color = palette.textSecondary, fontSize = 13.sp)
                        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(15.dp))
                    }
                }
                LiquidGlassCircleButton(onClick = onDismiss, size = 36.dp) {
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = palette.textPrimary, modifier = Modifier.size(17.dp))
                }
            }
            if (showOptions) {
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrivacySwitchRow(
                        "Privacy Mode", "Blur faces, remove location & all metadata", privacyOn
                    ) { on ->
                        blurFaces = on; stripMetadata = on; includeLocation = !on
                    }
                    PrivacySwitchRow(
                        "Include Location", "Share the photo's GPS location metadata", includeLocation
                    ) { includeLocation = it }
                    PrivacySwitchRow(
                        "Blur Faces", "Pixelate detected faces before sharing", blurFaces
                    ) { blurFaces = it }
                    PrivacySwitchRow(
                        "Remove All Metadata", "Re-encode photos without EXIF (videos keep theirs)", stripMetadata
                    ) { stripMetadata = it }
                }
            }
            Spacer(Modifier.height(16.dp))
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(items, key = { it.key }) { item ->
                    val inc = item.key in included
                    Box(
                        Modifier.width(104.dp).height(118.dp).clip(RoundedCornerShape(16.dp)).background(palette.surfaceElevated)
                            .clickable { included = if (inc) included - item.key else included + item.key }
                    ) {
                        MediaThumb(item, Modifier.fillMaxSize(), requestPx = 300)
                        Box(
                            Modifier.align(Alignment.BottomEnd).padding(8.dp).size(26.dp).clip(CircleShape)
                                .background(if (inc) Color(0xFF007AFF) else Color.White.copy(alpha = 0.85f))
                                .border(1.5.dp, if (inc) Color(0xFF007AFF) else Color.Gray.copy(alpha = 0.5f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (inc) Icon(Icons.Filled.Check, contentDescription = "Included", tint = Color.White, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            if (targets.isNotEmpty()) {
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(targets, key = { it.pkg }) { t ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(68.dp).clip(RoundedCornerShape(14.dp)).clickable { send(t) }.padding(vertical = 4.dp)) {
                            Box(Modifier.size(56.dp).clip(CircleShape).background(palette.surfaceElevated), contentAlignment = Alignment.Center) {
                                val icon = t.icon
                                if (icon != null) Image(icon.asImageBitmap(), contentDescription = t.label, modifier = Modifier.size(34.dp), contentScale = ContentScale.Fit)
                                else Text(t.label.take(1), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(5.dp))
                            Text(t.label, color = palette.textPrimary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    item {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(68.dp).clip(RoundedCornerShape(14.dp)).clickable { send(null) }.padding(vertical = 4.dp)) {
                            Box(Modifier.size(56.dp).clip(CircleShape).background(palette.surfaceElevated), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.MoreHoriz, contentDescription = "More apps", tint = palette.textPrimary, modifier = Modifier.size(26.dp))
                            }
                            Spacer(Modifier.height(5.dp))
                            Text("More", color = palette.textPrimary, fontSize = 11.sp)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            // action grid row 1 (like image 5)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ShareTool(Icons.Filled.ContentCopy, "Copy Photo") {
                    if (shareList.isNotEmpty() && PhotoActions.copyPhoto(ctx, shareList.first())) onDismiss()
                }
                ShareTool(Icons.Filled.GroupAdd, "Add to Shared Album") { onAddSharedAlbum() }
                ShareTool(Icons.Filled.CreateNewFolder, "Add to Album") { onAddToAlbum() }
                ShareTool(Icons.Filled.Cast, "Nearby") {
                    if (shareList.isEmpty()) toast(ctx, "Select at least one photo")
                    else scope.launch { nearbyItems = prepare() }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ShareTool(Icons.Filled.Print, "Print") {
                    val first = shareList.firstOrNull()
                    if (first != null) scope.launch {
                        val bmp = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, first, 1400) }
                        if (bmp != null) PhotoActions.printItem(ctx, first, bmp)
                        onDismiss()
                    }
                }
                ShareTool(Icons.Filled.Wallpaper, "Wallpaper") {
                    val first = shareList.firstOrNull()
                    if (first != null) scope.launch {
                        val bmp = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, first, 1400) }
                        val ok = bmp != null && PhotoActions.setWallpaper(ctx, bmp)
                        toast(ctx, if (ok) "Wallpaper set" else "Couldn't set wallpaper"); if (ok) onDismiss()
                    }
                }
                ShareTool(Icons.Filled.Download, "Save a Copy") {
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) { shareList.count { PhotoRepository.duplicateItem(ctx, it) != null } }
                        if (saved > 0) { toast(ctx, "Saved to Pictures/GaneshGallery"); ctrl.reload(force = true) }
                        onDismiss()
                    }
                }
                ShareTool(Icons.Filled.Share, "More…") { send(null) }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
    nearbyItems?.let { prepared ->
        NearbyShareDialog(prepared) { nearbyItems = null }
    }
}

@Composable
private fun ShareTool(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val palette = LocalIosPalette.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(80.dp).clip(RoundedCornerShape(14.dp)).clickable { onClick() }.padding(vertical = 4.dp)
    ) {
        Box(Modifier.size(54.dp).clip(CircleShape).background(palette.surface), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = palette.textPrimary, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = palette.textPrimary, fontSize = 11.sp, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
