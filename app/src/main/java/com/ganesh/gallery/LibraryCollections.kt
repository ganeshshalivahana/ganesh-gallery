package com.ganesh.gallery

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

// --------------------------------------------------------------- shared helpers

fun liveKeySet(items: List<MediaItem>): Set<String> {
    val videoBases = items.filter { it.isVideo }.map { it.baseName.lowercase() }.toSet()
    return items.filter { !it.isVideo && (it.isLiveCandidate || it.baseName.lowercase() in videoBases) }.map { it.key }.toSet()
}

fun companionVideo(item: MediaItem, all: List<MediaItem>): MediaItem? =
    all.firstOrNull { it.isVideo && it.baseName.equals(item.baseName, ignoreCase = true) && it.bucket == item.bucket }

fun filterByLibraryFilter(items: List<MediaItem>, filter: String, ctrl: GalleryController): List<MediaItem> = when (filter) {
    "Favorites" -> items.filter { ctrl.isFav(it) }
    "Videos" -> items.filter { it.isVideo }
    "Live Photos" -> { val lk = liveKeySet(items); items.filter { it.key in lk } }
    "Screenshots" -> items.filter { it.isScreenshot }
    "Selfies" -> items.filter { it.isSelfie }
    "Portraits" -> items.filter { it.isPortraitOrientation }
    "Panoramas" -> items.filter { it.isPanorama }
    else -> items
}

@Composable
fun SelectionActionBar(
    ctrl: GalleryController, selectedItems: List<MediaItem>, trashMode: Boolean = false,
    onFinished: () -> Unit
) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var showAlbumPicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var previewItem by remember { mutableStateOf<MediaItem?>(null) }
    var previewShareItem by remember { mutableStateOf<MediaItem?>(null) }
    var previewAlbumItem by remember { mutableStateOf<MediaItem?>(null) }
    var showPreviewAlbumPicker by remember { mutableStateOf(false) }
    var showPreviewShared by remember { mutableStateOf(false) }
    var showCreateShared by remember { mutableStateOf(false) }
    val allFav = selectedItems.isNotEmpty() && selectedItems.all { ctrl.isFav(it) }
    val enabled = selectedItems.isNotEmpty()

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(32.dp)).liquidGlass(RoundedCornerShape(32.dp), ctrlPalette(), elevated = true)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically
    ) {
        @Composable fun BarAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, enabled: Boolean = true, onClick: () -> Unit) {
            val barHaptic = LocalHapticFeedback.current
            Column(horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable(enabled = enabled && selectedItems.isNotEmpty()) {
                    barHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick()
                }.padding(horizontal = 8.dp, vertical = 4.dp).alphaIf(!enabled || selectedItems.isEmpty())) {
                Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(23.dp))
                Text(label, color = tint, fontSize = 10.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (trashMode) {
            BarAction(Icons.Filled.Restore, "Recover", palette.textPrimary) {
                ctrl.restoreFromTrash(selectedItems.map { it.key }); onFinished()
            }
            BarAction(Icons.Filled.DeleteForever, "Delete", palette.red) { confirmDelete = true }
        } else {
            BarAction(Icons.Filled.Share, "Share", palette.blue) { showShare = true }
            BarAction(if (allFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Favorite",
                if (allFav) Color(0xFFFF2D55) else palette.textPrimary) {
                selectedItems.forEach { ctrl.setFav(it, !allFav) }
                ctrl.showToast(if (allFav) "Removed from Favorites" else "Added to Favorites")
                onFinished()
            }
            BarAction(Icons.Filled.CreateNewFolder, "Album", palette.textPrimary) { showAlbumPicker = true }
            BarAction(Icons.Filled.GridOn, "Collage", palette.textPrimary) {
                ctrl.collageItems = selectedItems; onFinished()
            }
            BarAction(Icons.Filled.Edit, "Rename", palette.textPrimary) { showRename = true }
            BarAction(Icons.Filled.Delete, "Delete", palette.red) { confirmDelete = true }
        }
    }
    if (showShare) {
        ShareSheet(ctrl, selectedItems,
            onDismiss = { showShare = false },
            onAddToAlbum = { showShare = false; showAlbumPicker = true },
            onAddSharedAlbum = { showShare = false; showCreateShared = true })
    }
    if (showCreateShared) {
        CreateAlbumDialog(onDismiss = { showCreateShared = false },
            onCreate = { name ->
                showCreateShared = false
                ctrl.createAlbum(name, selectedItems.map { it.key }); ctrl.setAlbumShared(name, true)
                toast(ctx, "Added to shared album $name"); onFinished()
            })
    }
    if (showAlbumPicker) {
        AlbumPickerSheet(ctrl, selectedItems) { showAlbumPicker = false; onFinished() }
    }
    if (confirmDelete) {
        GlassConfirmDialog(
            title = if (trashMode) "Delete Permanently?" else "Delete Photos?",
            message = if (trashMode) "These ${selectedItems.size} item(s) will be permanently deleted from your device. This can't be undone."
            else "${selectedItems.size} item(s) will move to Recently Deleted. They'll stay there for 30 days.",
            confirmLabel = if (trashMode) "Delete" else "Delete",
            destructive = true,
            onDismiss = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                if (trashMode) ctrl.requestPermanentDelete?.invoke(selectedItems) ?: ctrl.showToast("Can't delete these items")
                else ctrl.moveToTrash(selectedItems)
                onFinished()
            }
        )
    }
    if (showRename) {
        BatchRenameDialog(ctrl, selectedItems, onDismiss = { showRename = false }, onDone = { showRename = false; onFinished() })
    }
}

private fun Modifier.alphaIf(cond: Boolean): Modifier = if (cond) this.alpha(0.35f) else this

@Composable
private fun ctrlPalette() = LocalIosPalette.current

fun mediaForSharing(ctx: android.content.Context, items: List<MediaItem>): List<MediaItem> {
    if (items.none { it.isDemo }) return items
    return items.mapNotNull { item ->
        if (!item.isDemo) item else {
            val bmp = PhotoRepository.loadBitmap(ctx, item, 1400) ?: return@mapNotNull null
            val uri = shareUriFile(ctx, bmp) ?: return@mapNotNull null
            item.copy(uri = uri, demoSeed = null)
        }
    }
}

@Composable
fun AlbumPickerSheet(ctrl: GalleryController, items: List<MediaItem>, onDismiss: () -> Unit) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    var showCreate by remember { mutableStateOf(false) }
    GlassSheet(onDismiss) {
        Text("Add to Album", color = palette.textPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text("${items.size} photo(s) selected", color = palette.textSecondary, fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))
        Column(Modifier.verticalScroll(rememberScrollState())) {
            ctrl.albums.forEach { album ->
                val covers = ctrl.albumItems(album).take(1)
                val already = items.all { it.key in album.keys }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .clickable { ctrl.addKeysToAlbum(album.name, items.map { it.key }); toast(ctx, "Added to ${album.name}"); onDismiss() }
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp))) {
                        if (covers.isNotEmpty()) MediaThumb(covers.first(), Modifier.fillMaxSize())
                        else Box(Modifier.fillMaxSize().background(palette.surfaceElevated), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Photo, contentDescription = null, tint = palette.textSecondary)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(album.name, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${album.keys.size} photos", color = palette.textSecondary, fontSize = 13.sp)
                    }
                    if (already) Icon(Icons.Filled.Check, contentDescription = "Already in album", tint = palette.blue)
                }
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { showCreate = true }.padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(palette.blue.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Add, contentDescription = "New Album", tint = palette.blue)
                }
                Spacer(Modifier.width(12.dp))
                Text("New Album", color = palette.blue, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
    if (showCreate) {
        CreateAlbumDialog(
            onDismiss = { showCreate = false },
            onCreate = { name ->
                showCreate = false
                ctrl.createAlbum(name, items.map { it.key })
                toast(ctx, "Added to $name"); onDismiss()
            }
        )
    }
}

@Composable
fun CreateAlbumDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit, initial: String = "", title: String = "New Album") {
    val palette = LocalIosPalette.current
    var name by remember { mutableStateOf(initial) }
    GlassDialog(onDismiss) {
        Text(title, color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        GlassTextField(name, { name = it }, "Album name", Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiquidGlassPillButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                Text("Cancel", color = palette.blue, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            LiquidGlassPillButton(onClick = { if (name.isNotBlank()) onCreate(name.trim()) }, modifier = Modifier.weight(1f),
                tintColor = if (name.isBlank()) null else palette.blue) {
                Text(if (title == "New Album") "Create" else "Save", color = if (name.isBlank()) palette.textSecondary else Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun BatchRenameDialog(ctrl: GalleryController, items: List<MediaItem>, onDismiss: () -> Unit, onDone: () -> Unit) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pattern by remember { mutableStateOf("IMG_{n}") }
    var busy by remember { mutableStateOf(false) }
    fun previewName(item: MediaItem, idx: Int, total: Int): String {
        val width = maxOf(3, total.toString().length)
        val base = pattern
            .replace("{n}", (idx + 1).toString().padStart(width, '0'))
            .replace("{date}", SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(item.dateTakenMs)))
            .replace("{name}", item.baseName)
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (item.extension.isNotBlank()) "$base.${item.extension}" else base
    }
    val sorted = remember(items) { items.sortedBy { it.dateTakenMs } }
    GlassDialog(onDismiss) {
        Text("Rename ${items.size} item(s)", color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Tokens: {n} number, {date} yyyyMMdd, {name} current name. Only your own photos can be renamed.", color = palette.textSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))
        GlassTextField(pattern, { pattern = it }, "Pattern — e.g. Trip_{date}_{n}", Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        sorted.take(3).forEachIndexed { idx, item ->
            Text("${item.displayName}  →  ${previewName(item, idx, sorted.size)}", color = palette.textSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiquidGlassPillButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                Text("Cancel", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            LiquidGlassPillButton(onClick = {
                if (busy || pattern.isBlank()) return@LiquidGlassPillButton
                busy = true
                scope.launch {
                    val done = withContext(Dispatchers.IO) { ctrl.batchRename(items, pattern.trim()) }
                    busy = false
                    toast(ctx, "Renamed $done of ${items.size} (others are owned by another app)")
                    ctrl.reload(force = true)
                    onDone()
                }
            }, modifier = Modifier.weight(1f), tintColor = if (pattern.isBlank()) null else palette.blue) {
                if (busy) androidx.compose.material3.CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text("Rename", color = if (pattern.isBlank()) palette.textSecondary else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun SmartAlbumDialog(onDismiss: () -> Unit, onCreate: (SmartAlbum) -> Unit) {
    var name by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var person by remember { mutableStateOf("") }
    var minStars by remember { mutableIntStateOf(0) }
    var color by remember { mutableIntStateOf(-1) }
    var kind by remember { mutableStateOf("All") }
    var favOnly by remember { mutableStateOf(false) }
    var screenshotsIdx by remember { mutableIntStateOf(0) }
    val palette = LocalIosPalette.current
    val colorNames = listOf("Red", "Yellow", "Green", "Blue", "Purple")
    val colorVals = listOf(Color(0xFFFF3B30), Color(0xFFFFCC00), Color(0xFF34C759), Color(0xFF0A84FF), Color(0xFFBF5AF2))
    GlassDialog(onDismiss) {
        Text("New Smart Album", color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text("Auto-updates as your library changes.", color = palette.textSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassTextField(name, { name = it }, "Album name", Modifier.fillMaxWidth())
            GlassTextField(label, { label = it }, "Contains text / label (e.g. dog, beach)", Modifier.fillMaxWidth())
            GlassTextField(person, { person = it }, "Person's name (optional)", Modifier.fillMaxWidth())
            Text("Minimum rating", color = palette.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (s in 0..5) {
                    val sel = minStars == s
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(if (sel) palette.textPrimary else palette.surfaceElevated)
                            .clickable { minStars = s }.padding(horizontal = 11.dp, vertical = 7.dp)
                    ) { Text(if (s == 0) "Any" else "$s★", color = if (sel) palette.background else palette.textPrimary, fontSize = 12.sp) }
                }
            }
            Text("Color label", color = palette.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(if (color == -1) palette.textPrimary else palette.surfaceElevated)
                        .clickable { color = -1 }.padding(horizontal = 12.dp, vertical = 8.dp)
                ) { Text("Any", color = if (color == -1) palette.background else palette.textPrimary, fontSize = 12.sp) }
                colorVals.forEachIndexed { idx, cv ->
                    Box(
                        Modifier.size(26.dp).clip(CircleShape).background(cv)
                            .border(if (color == idx) 2.5.dp else 0.dp, palette.textPrimary, CircleShape)
                            .clickable { color = idx }
                    )
                }
                if (color in 0..4) Text(colorNames[color], color = palette.textSecondary, fontSize = 13.sp)
            }
            Text("Type", color = palette.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            SegmentedGlass(listOf("All", "Photos", "Videos"), kind, { kind = it }, Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Favorites only", color = palette.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(
                    checked = favOnly, onCheckedChange = { favOnly = it },
                    colors = androidx.compose.material3.SwitchDefaults.colors(
                        checkedThumbColor = Color.White, checkedTrackColor = palette.green,
                        uncheckedThumbColor = Color.White, uncheckedTrackColor = palette.switchOffTrack
                    )
                )
            }
            Text("Screenshots", color = palette.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            SegmentedGlass(listOf("Any", "Only", "Exclude"), listOf("Any", "Only", "Exclude")[screenshotsIdx], { screenshotsIdx = listOf("Any", "Only", "Exclude").indexOf(it) }, Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiquidGlassPillButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                Text("Cancel", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            LiquidGlassPillButton(
                onClick = {
                    if (name.isNotBlank()) onCreate(
                        SmartAlbum(
                            name = name.trim(), label = label.trim(), minStars = minStars, color = color,
                            kind = kind, favOnly = favOnly,
                            screenshots = when (screenshotsIdx) { 1 -> 1; 2 -> -1; else -> 0 },
                            person = person.trim()
                        )
                    )
                },
                modifier = Modifier.weight(1f), tintColor = if (name.isBlank()) null else palette.blue
            ) { Text("Create", color = if (name.isBlank()) palette.textSecondary else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

// --------------------------------------------------------------- Library

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(ctrl: GalleryController) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var selectionMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showMenu by remember { mutableStateOf(false) }
    var previewItem by remember { mutableStateOf<MediaItem?>(null) }
    var shareItem by remember { mutableStateOf<MediaItem?>(null) }
    var previewAlbumItem by remember { mutableStateOf<MediaItem?>(null) }
    var showPreviewAlbumPicker by remember { mutableStateOf(false) }
    var showPreviewShared by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val showCompact by remember { derivedStateOf { listState.firstVisibleItemIndex > 1 } }
    var cols by remember { mutableIntStateOf(ctrl.gridCols) }
    LaunchedEffect(ctrl.gridCols) { cols = ctrl.gridCols }

    val visible = ctrl.visibleItems()
    val items = remember(visible, ctrl.libraryFilter, ctrl.favVersion) { filterByLibraryFilter(visible, ctrl.libraryFilter, ctrl) }
    val liveKeys = remember(items) { liveKeySet(items) }
    val scope = rememberCoroutineScope()
    // Live pinch-to-resize (iOS style): thumbs scale continuously under the fingers
    // while pinching; on release the column count snaps to nearest (2..6) with a
    // compensated settle so apparent thumb size doesn't jump.
    var pinchAcc by remember { mutableFloatStateOf(1f) }
    var pinchStartCols by remember { mutableIntStateOf(cols) }
    var liveScaleF by remember { mutableFloatStateOf(1f) }
    var pinchOrigin by remember { mutableStateOf(TransformOrigin(0.5f, 0.5f)) }
    var pinchSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    var endJob by remember { mutableStateOf<Job?>(null) }
    var pinchActive by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .onSizeChanged { pinchSize = it }
                .pointerInput(Unit) {
                    // Live pinch-to-resize, detected in the Initial pass so the grid's
                    // own scrolling cannot swallow two-finger gestures before we see them.
                    // Fingers apart (zoom in)     -> thumbnails LARGER  (fewer columns)
                    // Fingers together (zoom out) -> thumbnails SMALLER (more columns)
                    fun settlePinch() {
                        val startCols = pinchStartCols.toFloat()
                        val effCols = (startCols / pinchAcc).coerceIn(2f, 6f)
                        val newCols = kotlin.math.round(effCols).toInt().coerceIn(2, 6)
                        // settle scale keeps apparent thumb size continuous across the snap
                        val settle = (pinchAcc * newCols / startCols).coerceIn(0.55f, 1.8f)
                        cols = newCols
                        ctrl.setGridColumns(newCols)
                        liveScaleF = settle
                        pinchAcc = 1f
                        pinchActive = false
                        settleJob?.cancel()
                        settleJob = scope.launch {
                            val steps = 10
                            for (i in 1..steps) {
                                val t = i.toFloat() / steps
                                val eased = 1f - (1f - t) * (1f - t) * (1f - t)
                                liveScaleF = settle + (1f - settle) * eased
                                delay(16)
                            }
                            liveScaleF = 1f
                        }
                    }
                    awaitPointerEventScope {
                        var active = false
                        var prevDist = 0f
                        while (true) {
                            val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            val pressed = event.changes.filter { it.pressed }
                            if (!active && pressed.size >= 2) {
                                active = true
                                pinchActive = true
                                settleJob?.cancel()
                                endJob?.cancel()
                                pinchStartCols = cols
                                pinchAcc = 1f
                                liveScaleF = 1f
                                val a = pressed[0].position; val b = pressed[1].position
                                prevDist = kotlin.math.hypot(a.x - b.x, a.y - b.y)
                                event.changes.forEach { it.consume() }
                            } else if (active && pressed.size >= 2) {
                                val a = pressed[0].position; val b = pressed[1].position
                                val dist = kotlin.math.hypot(a.x - b.x, a.y - b.y)
                                if (dist > 0f && prevDist > 0f) {
                                    // zoom > 1 = fingers apart = zoom in = larger thumbnails
                                    val zoom = dist / prevDist
                                    val minAcc = pinchStartCols / 6f
                                    val maxAcc = pinchStartCols / 2f
                                    pinchAcc = (pinchAcc * zoom).coerceIn(minAcc, maxAcc)
                                    liveScaleF = pinchAcc
                                    var cx = 0f; var cy = 0f
                                    for (c in pressed) { cx += c.position.x; cy += c.position.y }
                                    cx /= pressed.size; cy /= pressed.size
                                    if (pinchSize.width > 0 && pinchSize.height > 0) {
                                        pinchOrigin = TransformOrigin(
                                            (cx / pinchSize.width).coerceIn(0f, 1f),
                                            (cy / pinchSize.height).coerceIn(0f, 1f)
                                        )
                                    }
                                }
                                prevDist = dist
                                event.changes.forEach { it.consume() }
                            } else if (active && pressed.size < 2) {
                                active = false
                                settlePinch()
                            }
                        }
                    }
                }
        ) {
            // soft gradient behind the overlaid title/buttons (image 2)
            Box(
                Modifier.fillMaxWidth().height(140.dp)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.40f), Color.Transparent)))
            )
            if (ctrl.loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        androidx.compose.material3.CircularProgressIndicator(color = palette.blue)
                        Spacer(Modifier.height(14.dp))
                        Text("Loading Library…", color = palette.textSecondary, fontSize = 15.sp)
                    }
                }
            } else {
                MediaGrid(
                    items = items, columns = cols, grouping = ctrl.grouping, showHeaders = ctrl.grouping != "All",
                    ratings = ctrl.ratings, collapseBursts = true,
                    onScrollingChanged = { ctrl.libraryScrolling = it },
                    selectionMode = selectionMode, selected = selected, liveKeys = liveKeys,
                    listState = listState, showScrubber = true,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = liveScaleF; scaleY = liveScaleF
                        transformOrigin = pinchOrigin
                    },
                    onHeroTap = { item, rect -> ctrl.heroKey = item.key; ctrl.heroRect = rect },
                    emptyContent = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                            Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(56.dp))
                            Spacer(Modifier.height(12.dp))
                            Text("No Photos or Videos", color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            Text("Photos and videos in your library will appear here.", color = palette.textSecondary, fontSize = 14.sp)
                            Spacer(Modifier.height(14.dp))
                            LiquidGlassPillButton(onClick = { ctrl.requestPermission?.invoke() }) {
                                Text("Allow Photo Access", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    },
                    onTap = { item ->
                        if (selectionMode) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selected = selected.toggle(item.key)
                        } else ctrl.openViewer(items, items.indexOfFirst { it.key == item.key }.coerceAtLeast(0))
                    },
                    onLongPress = { item -> previewItem = item }
                )
            }
            // ── overlaid header: big title over photos + filter / Select pills ──
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    if (selectionMode) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.42f))
                                    .clickable { selectionMode = false; selected = emptySet() }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            ) { Text("Cancel", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                            Spacer(Modifier.weight(1f))
                            Box(
                                Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.42f))
                                    .padding(horizontal = 18.dp, vertical = 10.dp)
                            ) {
                                Text(if (selected.isEmpty()) "Select Items" else "${selected.size} Selected", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.weight(1f))
                            Box(
                                Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.42f))
                                    .clickable { selected = items.map { it.key }.toSet() }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            ) { Text("All", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                        }
                    } else {
                        val titleAlpha by androidx.compose.animation.core.animateFloatAsState(if (showCompact) 0f else 1f, androidx.compose.animation.core.tween(180), label = "libTitleAlpha")
                        val titleHeight by androidx.compose.animation.core.animateDpAsState(if (showCompact) 0.dp else 54.dp, androidx.compose.animation.core.spring(), label = "libTitleHeight")
                        Box(Modifier.height(titleHeight).graphicsLayer { alpha = titleAlpha }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Library", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    items.firstOrNull()?.let { fmtDateShort(it.dateTakenMs) } ?: formattedLibraryTitle(items),
                                    color = Color.White.copy(alpha = 0.88f), fontSize = 13.sp
                                )
                            }
                            if (ctrl.libraryFilter != "All") {
                                Box(
                                    Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f))
                                        .clickable { ctrl.applyLibraryFilter("All") }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) { Text(ctrl.libraryFilter, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                                Spacer(Modifier.width(8.dp))
                            }
                            Box(
                                Modifier.size(42.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.42f))
                                    .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                    .clickable { showMenu = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.Tune, contentDescription = "Sort and filter", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.42f))
                                    .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                                    .clickable { selectionMode = true }
                                    .padding(horizontal = 20.dp, vertical = 11.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("Select", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                            }
                    androidx.compose.animation.AnimatedVisibility(visible = showCompact) {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.42f))
                                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Library", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(10.dp))
                            Text(items.firstOrNull()?.let { fmtDateShort(it.dateTakenMs) } ?: "", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                            Spacer(Modifier.weight(1f))
                            Box(
                                Modifier.size(32.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f))
                                    .clickable { showMenu = true },
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Filled.Tune, contentDescription = "Sort and filter", tint = Color.White, modifier = Modifier.size(16.dp)) }
                            Spacer(Modifier.width(8.dp))
                            Text("Select", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f))
                                    .clickable { selectionMode = true }.padding(horizontal = 14.dp, vertical = 7.dp))
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    if (!ctrl.hasAccess && !ctrl.loading) {
                        Spacer(Modifier.height(12.dp))
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp)).liquidGlass(RoundedCornerShape(20.dp), palette, elevated = true)
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, tint = palette.blue, modifier = Modifier.size(26.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if (ctrl.useDemo) "You're browsing sample photos" else "Photos access is off", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text("Allow access to see your real library, or pick specific photos.", color = palette.textSecondary, fontSize = 13.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Allow", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { ctrl.requestPermission?.invoke() }.padding(6.dp))
                                Text("Pick…", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { ctrl.requestPickPhotos?.invoke() }.padding(6.dp))
                            }
                        }
                    }
                }
            }
        }
        if (selectionMode) {
            SelectionActionBar(ctrl, items.filter { it.key in selected }) { selectionMode = false; selected = emptySet() }
            Spacer(Modifier.height(84.dp))
        }
    }

    previewItem?.let { item ->
        PhotoPreviewOverlay(
            item = item, isFav = ctrl.isFav(item),
            stars = ctrl.ratingOf(item).first, colorLabel = ctrl.ratingOf(item).second,
            onSetRating = { s, c -> ctrl.setRating(item, s, c) },
            onSetCover = if (ctrl.detailKind.startsWith("album:")) ({
                ctrl.setAlbumCover(ctrl.detailTitle, item.key)
                toast(ctx, "Cover updated for ${ctrl.detailTitle}")
                previewItem = null
            }) else null,
            companionItem = if (!item.isVideo) companionVideo(item, ctrl.allItems) else null,
            onDismiss = { previewItem = null },
            onShare = { previewItem = null; previewAlbumItem = item; shareItem = item },
            onFavoriteToggle = { ctrl.setFav(item, !ctrl.isFav(item)); previewItem = null },
            onDelete = { ctrl.moveToTrash(listOf(item)); previewItem = null },
            onSelect = { selectionMode = true; selected = setOf(item.key); previewItem = null },
            onInfo = { previewItem = null; ctrl.openViewer(items, items.indexOfFirst { it.key == item.key }.coerceAtLeast(0)) }
        )
    }
    shareItem?.let { item ->
        ShareSheet(ctrl, listOf(item),
            onDismiss = { shareItem = null },
            onAddToAlbum = { shareItem = null; showPreviewAlbumPicker = true },
            onAddSharedAlbum = { shareItem = null; showPreviewShared = true })
    }
    if (showPreviewAlbumPicker) {
        previewAlbumItem?.let { item -> AlbumPickerSheet(ctrl, listOf(item)) { showPreviewAlbumPicker = false } }
    }
    if (showPreviewShared) {
        previewAlbumItem?.let { item ->
            CreateAlbumDialog(onDismiss = { showPreviewShared = false },
                onCreate = { name ->
                    showPreviewShared = false
                    ctrl.createAlbum(name, listOf(item.key)); ctrl.setAlbumShared(name, true)
                    toast(ctx, "Added to shared album $name")
                })
        }
    }

    if (showMenu) {
        AnchoredPopover(onDismiss = { showMenu = false }, topPadding = 78.dp, endPadding = 14.dp, startPadding = 14.dp, width = 300.dp) {
            val palette2 = LocalIosPalette.current
            Text("Library Options", color = palette2.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("SORT BY", color = palette2.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                MenuRow(Icons.Filled.ArrowDownward, "Newest First", checked = ctrl.sortDesc) { ctrl.applySortDesc(true) }
                MenuRow(Icons.Filled.ArrowUpward, "Oldest First", checked = !ctrl.sortDesc) { ctrl.applySortDesc(false) }
                Spacer(Modifier.height(10.dp))
                Text("FILTER", color = palette2.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                listOf("All", "Favorites", "Videos", "Live Photos", "Screenshots", "Selfies", "Portraits", "Panoramas").forEach { f ->
                    MenuRow(null, if (f == "All") "All Photos" else f, checked = ctrl.libraryFilter == f) { ctrl.applyLibraryFilter(f) }
                }
                Spacer(Modifier.height(10.dp))
                Text("DISPLAY", color = palette2.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                MenuRow(Icons.Filled.ZoomIn, "Larger Thumbnails", subtitle = "$cols across") { if (cols > 2) { cols -= 1; ctrl.setGridColumns(cols) } }
                MenuRow(Icons.Filled.ZoomOut, "Smaller Thumbnails", subtitle = "$cols across") { if (cols < 6) { cols += 1; ctrl.setGridColumns(cols) } }
                MenuRow(Icons.Filled.PhotoLibrary, "Selected Photos Album", subtitle = "Items marked Hidden ${if (ctrl.showHiddenAlbum) "shown" else "hidden"}") { }
                MenuRow(Icons.Filled.VisibilityOff, "Show Hidden Album", subtitle = if (ctrl.showHiddenAlbum) "On — appear in Collections" else "Off", checked = ctrl.showHiddenAlbum) { ctrl.applyShowHiddenAlbum(!ctrl.showHiddenAlbum) }
                Spacer(Modifier.height(10.dp))
                Spacer(Modifier.height(10.dp))
                Text("GROUPING", color = palette2.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                MenuRow(null, "Years", checked = ctrl.grouping == "Years") { ctrl.applyGrouping("Years") }
                MenuRow(null, "Months", checked = ctrl.grouping == "Months") { ctrl.applyGrouping("Months") }
                MenuRow(null, "Days", checked = ctrl.grouping == "Days") { ctrl.applyGrouping("Days") }
                MenuRow(null, "All Photos", checked = ctrl.grouping == "All") { ctrl.applyGrouping("All") }
                MenuRow(Icons.Filled.Slideshow, "Play Slideshow", subtitle = "Shuffle all photos") { showMenu = false; ctrl.startSlideshow(items.shuffled(), ctrl.libraryFilter) }
                MenuRow(Icons.Filled.Checklist, "Select Photos") { showMenu = false; selectionMode = true }
                if (!ctrl.hasAccess) {
                    MenuRow(Icons.Filled.Lock, "Allow Photo Access") { showMenu = false; ctrl.requestPermission?.invoke() }
                    MenuRow(Icons.Filled.Photo, "Pick Photos…") { showMenu = false; ctrl.requestPickPhotos?.invoke() }
                }
                MenuRow(Icons.Filled.Settings, "Photos Settings") { showMenu = false; ctrl.showSettings = true }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

private fun formattedLibraryTitle(items: List<MediaItem>): String = if (items.isEmpty()) "Library" else "${items.size} Photos"

private fun Set<String>.toggle(k: String): Set<String> = if (k in this) this - k else this + k

// --------------------------------------------------------------- Collections

data class TripGroup(val title: String, val items: List<MediaItem>)
data class MemoryCard(val title: String, val subtitle: String, val items: List<MediaItem>)

fun computeTrips(items: List<MediaItem>): List<TripGroup> {
    if (items.isEmpty()) return emptyList()
    val groups = mutableListOf<MutableList<MediaItem>>()
    var cur = mutableListOf<MediaItem>()
    for ((i, it) in items.withIndex()) {
        if (i == 0) { cur += it; continue }
        val prev = items[i - 1]
        val gapDays = abs(it.dateTakenMs - prev.dateTakenMs) / 86400000L
        if (it.bucket != prev.bucket || gapDays > 4) { if (cur.isNotEmpty()) groups += cur; cur = mutableListOf() }
        cur += it
    }
    if (cur.isNotEmpty()) groups += cur
    return groups.filter { it.size >= 2 }.take(8).map { g ->
        val sorted = g.sortedBy { it.dateTakenMs }
        val range = if (fmtDateShort(sorted.first().dateTakenMs) == fmtDateShort(sorted.last().dateTakenMs))
            fmtDateShort(sorted.first().dateTakenMs)
        else "${fmtDateShort(sorted.first().dateTakenMs)} – ${fmtDateShort(sorted.last().dateTakenMs)}"
        TripGroup("${sorted.first().bucket} • $range", g)
    }
}

private fun escXml(s: String): String =
    s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

fun xmpForItem(ctx: android.content.Context, ctrl: GalleryController, item: MediaItem): String {
    val (stars, color) = ctrl.ratingOf(item)
    val colorName = listOf("Red", "Yellow", "Green", "Blue", "Purple").getOrNull(color) ?: ""
    val caption = escXml(GalleryStore.caption(ctx, item.key))
    val dateStr = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date(item.dateTakenMs))
    return """<?xpacket begin="\ufeff" id="W5M0MpCehiHzreSzNTczkc9d"?><x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:xmp="http://ns.adobe.com/xap/1.0/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:photoshop="http://ns.adobe.com/photoshop/1.0/"><rdf:Description xmp:Rating="$stars" photoshop:Headline="$caption" dc:description="$caption" xmp:Label="$colorName" xmp:CreateDate="$dateStr"/></rdf:RDF></x:xmpmeta><?xpacket end="w"?>"""
}

/** Builds <album>.zip in cache/exports: originals + per-photo .xmp sidecars + manifest.json. */
fun buildAlbumZipFile(ctx: android.content.Context, ctrl: GalleryController, albumName: String, items: List<MediaItem>): File? {
    return try {
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val safe = albumName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "album" }
        val file = File(dir, "$safe.zip")
        val manifest = org.json.JSONArray()
        val used = mutableSetOf<String>()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(file))).use { zip ->
            for (item in items) {
                var entryName = item.displayName.replace("/", "_")
                if (entryName in used) {
                    val dot = entryName.lastIndexOf('.')
                    entryName = if (dot > 0) entryName.substring(0, dot) + "_" + used.size + entryName.substring(dot) else entryName + "_" + used.size
                }
                used += entryName
                val bytes: ByteArray? = if (item.isVault) Vault.decryptBytes(ctx, item.uri.lastPathSegment ?: continue)
                    else null
                zip.putNextEntry(ZipEntry(entryName))
                if (bytes != null) {
                    zip.write(bytes)
                } else {
                    val input = ctx.contentResolver.openInputStream(item.uri) ?: continue
                    input.use { it.copyTo(zip) }
                }
                zip.closeEntry()
                val xmpName = entryName.substringBeforeLast('.') + ".xmp"
                zip.putNextEntry(ZipEntry(xmpName))
                zip.write(xmpForItem(ctx, ctrl, item).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                val (stars, color) = ctrl.ratingOf(item)
                val obj = org.json.JSONObject()
                obj.put("file", entryName); obj.put("xmp", xmpName)
                obj.put("caption", GalleryStore.caption(ctx, item.key))
                obj.put("rating", stars)
                obj.put("colorLabel", listOf("Red", "Yellow", "Green", "Blue", "Purple").getOrNull(color) ?: "")
                obj.put("dateTakenMs", item.dateTakenMs)
                obj.put("width", item.width); obj.put("height", item.height)
                obj.put("bucket", item.bucket)
                manifest.put(obj)
            }
            val root = org.json.JSONObject()
            root.put("album", albumName)
            root.put("exportedAt", System.currentTimeMillis())
            root.put("files", manifest)
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(root.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        file
    } catch (_: Exception) { null }
}

fun shareFileIntent(ctx: android.content.Context, file: File, mime: String, title: String) {
    try {
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = mime
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(android.content.Intent.createChooser(intent, title))
    } catch (_: Exception) {
        toast(ctx, "Couldn't share the file")
    }
}

fun sharePdfUri(ctx: android.content.Context, uri: Uri) {
    try {
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(android.content.Intent.createChooser(intent, "Share PDF"))
    } catch (_: Exception) {
        toast(ctx, "Couldn't share the PDF")
    }
}

fun savePdfToDownloads(ctx: android.content.Context, file: File, displayName: String): Uri? {
    val values = android.content.ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, displayName)
        put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
        put(MediaStore.Downloads.RELATIVE_PATH, "Documents/GaneshGallery")
        if (android.os.Build.VERSION.SDK_INT >= 29) put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
    var ok = false
    try {
        ctx.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) }; ok = true }
    } catch (_: Exception) { ok = false }
    if (!ok) {
        try { ctx.contentResolver.delete(uri, null, null) } catch (_: Exception) {}
        return null
    }
    if (android.os.Build.VERSION.SDK_INT >= 29) {
        values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
        ctx.contentResolver.update(uri, values, null, null)
    }
    return uri
}

private fun drawCoverInto(canvas: android.graphics.Canvas, src: Bitmap, dst: RectF) {
    val targetRatio = dst.width() / dst.height().coerceAtLeast(1f)
    val srcRatio = src.width.toFloat() / src.height.coerceAtLeast(1)
    val srcRect = if (srcRatio > targetRatio) {
        val sw = (src.height * targetRatio).toInt().coerceIn(1, src.width)
        val x = (src.width - sw) / 2
        android.graphics.Rect(x, 0, x + sw, src.height)
    } else {
        val sh = (src.width / targetRatio).toInt().coerceIn(1, src.height)
        val y = (src.height - sh) / 2
        android.graphics.Rect(0, y, src.width, y + sh)
    }
    canvas.drawBitmap(src, srcRect, dst, Paint().apply { isFilterBitmap = true })
}

fun generatePhotoBookPdf(ctx: android.content.Context, title: String, items: List<MediaItem>): Uri? {
    if (items.isEmpty()) return null
    val doc = PdfDocument()
    val pageW = 595; val pageH = 842
    try {
        val photos = items.take(40)
        // cover
        run {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
            val canvas = page.canvas
            canvas.drawColor(android.graphics.Color.WHITE)
            val coverBmp = PhotoRepository.loadBitmap(ctx, photos.first(), 1200)
            if (coverBmp != null) drawCoverInto(canvas, coverBmp, RectF(0f, 0f, pageW.toFloat(), pageH.toFloat()))
            val shade = Paint().apply { color = android.graphics.Color.argb(120, 0, 0, 0) }
            canvas.drawRect(0f, pageH - 150f, pageW.toFloat(), pageH.toFloat(), shade)
            val tp = Paint().apply { isAntiAlias = true; color = android.graphics.Color.WHITE; textSize = 34f; typeface = android.graphics.Typeface.DEFAULT_BOLD }
            val sp = Paint().apply { isAntiAlias = true; color = android.graphics.Color.WHITE; textSize = 14f }
            canvas.drawText(title.take(40), 36f, pageH - 92f, tp)
            canvas.drawText("${photos.size} photos", 36f, pageH - 64f, sp)
            doc.finishPage(page)
        }
        var pageNo = 2
        val rest = photos.drop(1)
        for (chunk in rest.chunked(2)) {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
            val canvas = page.canvas
            canvas.drawColor(android.graphics.Color.WHITE)
            val margin = 36f; val gap = 24f
            val slotH = (pageH - margin * 2 - gap - 20f) / 2f
            chunk.forEachIndexed { i, item ->
                val top = margin + i * (slotH + gap)
                val bmp = PhotoRepository.loadBitmap(ctx, item, 1000)
                if (bmp != null) drawCoverInto(canvas, bmp, RectF(margin, top, pageW - margin, top + slotH))
                val cp = Paint().apply { isAntiAlias = true; color = android.graphics.Color.rgb(80, 80, 80); textSize = 11f }
                canvas.drawText(fmtDateShort(item.dateTakenMs), margin, top + slotH + 16f, cp)
            }
            val np = Paint().apply { isAntiAlias = true; color = android.graphics.Color.rgb(150, 150, 150); textSize = 10f; textAlign = Paint.Align.CENTER }
            canvas.drawText("$pageNo", pageW / 2f, pageH - 12f, np)
            doc.finishPage(page)
            pageNo++
        }
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val tmp = File(dir, "photobook_" + System.currentTimeMillis() + ".pdf")
        tmp.outputStream().use { doc.writeTo(it) }
        val safe = title.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "photobook" }
        return savePdfToDownloads(ctx, tmp, "$safe photobook.pdf")
    } catch (_: Exception) {
        return null
    } finally {
        try { doc.close() } catch (_: Exception) {}
    }
}

fun generateCalendarPdf(ctx: android.content.Context, year: Int, items: List<MediaItem>): Uri? {
    val doc = PdfDocument()
    val pageW = 595; val pageH = 842
    try {
        fun monthItems(m: Int): List<MediaItem> = items.filter {
            val c = Calendar.getInstance().apply { timeInMillis = it.dateTakenMs }
            c.get(Calendar.MONTH) == m && c.get(Calendar.YEAR) == year
        }
        var pageNo = 1
        // cover
        run {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
            val canvas = page.canvas
            canvas.drawColor(android.graphics.Color.WHITE)
            val bmp = PhotoRepository.loadBitmap(ctx, items.first(), 1200)
            if (bmp != null) drawCoverInto(canvas, bmp, RectF(0f, 0f, pageW.toFloat(), pageH.toFloat()))
            val shade = Paint().apply { color = android.graphics.Color.argb(120, 0, 0, 0) }
            canvas.drawRect(0f, pageH - 150f, pageW.toFloat(), pageH.toFloat(), shade)
            val tp = Paint().apply { isAntiAlias = true; color = android.graphics.Color.WHITE; textSize = 36f; typeface = android.graphics.Typeface.DEFAULT_BOLD }
            canvas.drawText("$year Calendar", 36f, pageH - 84f, tp)
            doc.finishPage(page)
            pageNo++
        }
        val monthNames = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
        val weekday = listOf("S", "M", "T", "W", "T", "F", "S")
        for (m in 0..11) {
            val mItems = monthItems(m)
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
            val canvas = page.canvas
            canvas.drawColor(android.graphics.Color.WHITE)
            val margin = 36f
            val heroTop = margin; val heroH = 320f
            val hero = mItems.firstOrNull()?.let { PhotoRepository.loadBitmap(ctx, it, 1000) }
            if (hero != null) drawCoverInto(canvas, hero, RectF(margin, heroTop, pageW - margin, heroTop + heroH))
            val tp = Paint().apply { isAntiAlias = true; color = android.graphics.Color.rgb(30, 30, 30); textSize = 26f; typeface = android.graphics.Typeface.DEFAULT_BOLD }
            val gridTop = heroTop + heroH + 44f
            canvas.drawText("${monthNames[m]} $year", margin, gridTop - 14f, tp)
            val cal = Calendar.getInstance().apply { set(Calendar.YEAR, year); set(Calendar.MONTH, m); set(Calendar.DAY_OF_MONTH, 1) }
            val firstDow = cal.get(Calendar.DAY_OF_WEEK) - 1 // 0=Sunday
            val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
            val daysWithPhotos = mItems.map { val c = Calendar.getInstance().apply { timeInMillis = it.dateTakenMs }; c.get(Calendar.DAY_OF_MONTH) }.toSet()
            val cellW = (pageW - margin * 2) / 7f
            val cellH = 34f
            val hp = Paint().apply { isAntiAlias = true; color = android.graphics.Color.rgb(120, 120, 120); textSize = 12f; textAlign = Paint.Align.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD }
            weekday.forEachIndexed { i, label -> canvas.drawText(label, margin + cellW * i + cellW / 2f, gridTop + 16f, hp) }
            val dp = Paint().apply { isAntiAlias = true; color = android.graphics.Color.rgb(40, 40, 40); textSize = 13f; textAlign = Paint.Align.CENTER }
            var cell = 0
            (1..daysInMonth).forEach { day ->
                val pos = firstDow + day - 1
                cell = pos
                val cx = margin + (pos % 7) * cellW + cellW / 2f
                val cy = gridTop + 34f + (pos / 7) * cellH
                canvas.drawText("$day", cx, cy + 14f, dp)
                if (day in daysWithPhotos) {
                    canvas.drawCircle(cx, cy + 22f, 3.5f, Paint().apply { color = android.graphics.Color.rgb(10, 132, 255) })
                }
            }
            doc.finishPage(page)
            pageNo++
        }
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val tmp = File(dir, "calendar_" + System.currentTimeMillis() + ".pdf")
        tmp.outputStream().use { doc.writeTo(it) }
        return savePdfToDownloads(ctx, tmp, "$year calendar.pdf")
    } catch (_: Exception) {
        return null
    } finally {
        try { doc.close() } catch (_: Exception) {}
    }
}

/** Automatic event albums: contiguous runs (same place or folder, ≤7-day gaps, same month), 5+ items over 2+ days. */
fun computeAutoAlbums(items: List<MediaItem>, ctrl: GalleryController): List<TripGroup> {
    if (items.isEmpty()) return emptyList()
    val sorted = items.sortedByDescending { it.dateTakenMs }
    fun groupKey(it: MediaItem): String {
        val place = ctrl.placeLabelFor(it)
        return if (place.isNotBlank()) "place:$place" else "bucket:${it.bucket}"
    }
    val groups = mutableListOf<MutableList<MediaItem>>()
    var cur = mutableListOf<MediaItem>()
    var prev: MediaItem? = null
    for (it in sorted) {
        val p = prev
        val sameMonth = p != null &&
            SimpleDateFormat("yyyyMM", Locale.US).format(Date(it.dateTakenMs)) ==
                SimpleDateFormat("yyyyMM", Locale.US).format(Date(p.dateTakenMs))
        if (p == null || groupKey(it) != groupKey(p) || abs(it.dateTakenMs - p.dateTakenMs) > 7L * 86400000L || !sameMonth) {
            if (cur.isNotEmpty()) groups += cur
            cur = mutableListOf()
        }
        cur += it
        prev = it
    }
    if (cur.isNotEmpty()) groups += cur
    return groups.filter { g ->
        g.size >= 5 && g.map { fmtDateShort(it.dateTakenMs) }.distinct().size >= 2
    }.take(6).map { g ->
        val s = g.sortedBy { it.dateTakenMs }
        val label = ctrl.placeLabelFor(s.last()).ifBlank { s.first().bucket }
        val range = if (fmtDateShort(s.first().dateTakenMs) == fmtDateShort(s.last().dateTakenMs))
            fmtDateShort(s.first().dateTakenMs)
        else "${fmtDateShort(s.first().dateTakenMs)} – ${fmtDateShort(s.last().dateTakenMs)}"
        TripGroup("$label • $range", g)
    }
}

internal fun saveImageBytesToMediaStore(ctx: android.content.Context, bytes: ByteArray, name: String): Uri? {
    val values = android.content.ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/GaneshGallery")
        if (android.os.Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
    var ok = false
    try {
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes); ok = true }
    } catch (_: Exception) { ok = false }
    if (!ok) {
        try { ctx.contentResolver.delete(uri, null, null) } catch (_: Exception) {}
        return null
    }
    if (android.os.Build.VERSION.SDK_INT >= 29) {
        values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
        ctx.contentResolver.update(uri, values, null, null)
    }
    return uri
}

private fun saveScannedImageUri(ctx: android.content.Context, uri: Uri): Uri? {
    return try {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val name = "DOC_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
        saveImageBytesToMediaStore(ctx, bytes, name)
    } catch (_: Exception) { null }
}

fun computeMemories(ctrl: GalleryController, visible: List<MediaItem>): List<MemoryCard> {
    val out = mutableListOf<MemoryCard>()
    val now = Calendar.getInstance()
    val onThisDay = visible.filter {
        val c = Calendar.getInstance().apply { timeInMillis = it.dateTakenMs }
        c.get(Calendar.MONTH) == now.get(Calendar.MONTH) && c.get(Calendar.DAY_OF_MONTH) == now.get(Calendar.DAY_OF_MONTH) &&
            c.get(Calendar.YEAR) < now.get(Calendar.YEAR)
    }
    if (onThisDay.isNotEmpty()) {
        val yearsAgo = now.get(Calendar.YEAR) - Calendar.getInstance().apply { timeInMillis = onThisDay.first().dateTakenMs }.get(Calendar.YEAR)
        out += MemoryCard("On This Day", "$yearsAgo year(s) ago • ${onThisDay.size} photos", onThisDay)
    }
    val lastMonth = Calendar.getInstance().apply { add(Calendar.MONTH, -1) }
    val lm = visible.filter {
        val c = Calendar.getInstance().apply { timeInMillis = it.dateTakenMs }
        c.get(Calendar.YEAR) == lastMonth.get(Calendar.YEAR) && c.get(Calendar.MONTH) == lastMonth.get(Calendar.MONTH)
    }
    if (lm.isNotEmpty()) out += MemoryCard("Last Month", monthLabel(lm.first().dateTakenMs), lm)
    val favs = visible.filter { ctrl.isFav(it) }
    if (favs.isNotEmpty()) out += MemoryCard("Favorite Memories", "${favs.size} favorites", favs)
    val weekAgo = System.currentTimeMillis() - 7 * 86400000L
    val recent = visible.filter { it.dateTakenMs >= weekAgo }
    if (recent.isNotEmpty()) out += MemoryCard("Recent Days", "The past week", recent)
    computeTrips(visible).take(2).forEach { t -> out += MemoryCard(t.title.substringBefore(" •"), t.title.substringAfter(" •", "") + " • ${t.items.size}", t.items) }
    if (out.isEmpty() && visible.isNotEmpty()) out += MemoryCard("All Memories", "${visible.size} photos", visible.take(24))
    return out
}

data class MediaChip(
    val title: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val items: List<MediaItem>,
    val locked: Boolean = false
)

@Composable
fun MediaChipView(chip: MediaChip, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalIosPalette.current
    val empty = chip.items.isEmpty()
    val chipHaptic = LocalHapticFeedback.current
    val chipInteraction = remember { MutableInteractionSource() }
    val chipPressed by chipInteraction.collectIsPressedAsState()
    Row(
        modifier.clip(RoundedCornerShape(12.dp))
            .background(if (palette.isDark) palette.surfaceElevated else palette.surface)
            .graphicsLayer {
                val s = if (chipPressed) 0.97f else 1f
                scaleX = s; scaleY = s
            }
            .clickable(interactionSource = chipInteraction, indication = null) {
                chipHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 13.dp)
            .alphaIf(empty),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(chip.icon, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(9.dp))
        Text(chip.title, color = palette.textPrimary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (chip.locked && !empty) {
            Icon(Icons.Filled.Lock, contentDescription = "Locked", tint = palette.textSecondary.copy(alpha = 0.7f), modifier = Modifier.size(13.dp))
        }
    }
}

@Composable
fun RecentDayCard(date: java.time.LocalDate, dayItems: List<MediaItem>, onClick: () -> Unit) {
    val label = remember(date) {
        val today = java.time.LocalDate.now()
        when (date) {
            today -> "Saved Today"
            today.minusDays(1) -> "Yesterday"
            else -> java.time.format.DateTimeFormatter.ofPattern("EEEE").format(date)
        }
    }
    val dayInteraction = remember { MutableInteractionSource() }
    val dayPressed by dayInteraction.collectIsPressedAsState()
    Box(
        Modifier.width(262.dp).height(196.dp)
            .graphicsLayer {
                val s = if (dayPressed) 0.97f else 1f
                scaleX = s; scaleY = s
            }
            .clip(RoundedCornerShape(24.dp)).clickable(interactionSource = dayInteraction, indication = null) { onClick() }
    ) {
        MediaThumb(dayItems.first(), Modifier.fillMaxSize(), requestPx = 560)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f)), startY = 260f)))
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                dayItems.take(4).forEach { mini ->
                    Box(Modifier.size(56.dp).clip(RoundedCornerShape(9.dp))) {
                        MediaThumb(mini, Modifier.fillMaxSize(), requestPx = 160)
                        Box(
                            Modifier.align(Alignment.TopStart).padding(3.dp).clip(RoundedCornerShape(4.dp))
                                .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 4.dp, vertical = 1.dp)
                        ) { Text("${date.dayOfMonth}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
            Spacer(Modifier.height(7.dp))
            Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun AlbumCardView(tile: AlbumTileData, modifier: Modifier = Modifier) {
    val palette = LocalIosPalette.current
    val covers = tile.items.take(4)
    val albumInteraction = remember { MutableInteractionSource() }
    val albumPressed by albumInteraction.collectIsPressedAsState()
    Box(
        modifier.width(152.dp).height(152.dp)
            .graphicsLayer {
                val s = if (albumPressed) 0.97f else 1f
                scaleX = s; scaleY = s
            }
            .clip(RoundedCornerShape(20.dp)).background(palette.surfaceElevated)
            .then(
                if (tile.onLong != null) Modifier.combinedLongClick(tile.onLong, interaction = albumInteraction) { tile.onClick() }
                else Modifier.clickable(interactionSource = albumInteraction, indication = null) { tile.onClick() }
            )
    ) {
        if (covers.size >= 4) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f)) {
                    Box(Modifier.weight(1f).fillMaxHeight()) { MediaThumb(covers[0], Modifier.fillMaxSize(), 200) }
                    Box(Modifier.weight(1f).fillMaxHeight()) { MediaThumb(covers[1], Modifier.fillMaxSize(), 200) }
                }
                Row(Modifier.weight(1f)) {
                    Box(Modifier.weight(1f).fillMaxHeight()) { MediaThumb(covers[2], Modifier.fillMaxSize(), 200) }
                    Box(Modifier.weight(1f).fillMaxHeight()) { MediaThumb(covers[3], Modifier.fillMaxSize(), 200) }
                }
            }
        } else if (covers.isNotEmpty()) {
            MediaThumb(covers.first(), Modifier.fillMaxSize(), 320)
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(tile.icon ?: Icons.Filled.Photo, contentDescription = null, tint = palette.blue, modifier = Modifier.size(32.dp))
            }
        }
        if (covers.isNotEmpty()) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.42f)), startY = 220f)))
        }
        Text(
            tile.title,
            color = if (covers.isNotEmpty()) Color.White else palette.textPrimary,
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(11.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CollectionsScreen(ctrl: GalleryController) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val visible = ctrl.visibleItems()
    // Off the main thread: computeMemories does multiple Calendar-heavy passes over the library.
    val memories by produceState<List<MemoryCard>>(emptyList(), visible, ctrl.favVersion) {
        value = withContext(Dispatchers.IO) { computeMemories(ctrl, visible) }
    }
    val trips = remember(visible) { computeTrips(visible) }
    val places = ctrl.places
    val favItems = remember(visible, ctrl.favVersion) { visible.filter { ctrl.isFav(it) } }
    val videoItems = remember(visible) { visible.filter { it.isVideo } }
    val oldScreenshotItems = remember(visible) {
        val cutoff = System.currentTimeMillis() - 30L * 86400000L
        visible.filter { it.isScreenshot && it.dateTakenMs < cutoff }
    }
    val onThisDayItems by produceState<List<MediaItem>>(emptyList(), visible) {
        value = withContext(Dispatchers.IO) {
            val now = Calendar.getInstance()
            visible.filter {
                val c = Calendar.getInstance().apply { timeInMillis = it.dateTakenMs }
                c.get(Calendar.MONTH) == now.get(Calendar.MONTH) && c.get(Calendar.DAY_OF_MONTH) == now.get(Calendar.DAY_OF_MONTH) &&
                    c.get(Calendar.YEAR) < now.get(Calendar.YEAR)
            }
        }
    }
    val peopleKeys = remember(ctrl.people) { ctrl.people.flatMap { p -> p.items.map { it.key } }.toSet() }
    val featuredItems = remember(visible, ctrl.favVersion, peopleKeys) {
        val now = System.currentTimeMillis()
        visible.filter { !it.isVideo && !it.isScreenshot }
            .map { item ->
                var score = 0
                if (ctrl.isFav(item)) score += 30
                if (item.key in peopleKeys) score += 20
                if (item.isPortraitOrientation) score += 8
                val ageDays = ((now - item.dateTakenMs) / 86400000L).toInt().coerceAtLeast(0)
                score += maxOf(0, 10 - ageDays / 4)
                if (item.sizeBytes > 2_000_000) score += 5
                item to score
            }
            .filter { it.second >= 15 }
            .sortedByDescending { it.second }
            .take(24)
            .map { it.first }
            .sortedByDescending { it.dateTakenMs }
    }
    val buckets = remember(visible) { visible.groupBy { it.bucket }.entries.sortedByDescending { it.value.size } }
    val recentDays = remember(visible) {
        visible.groupBy { item ->
            java.time.Instant.ofEpochMilli(item.dateTakenMs).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        }.entries.sortedByDescending { it.key }.take(6).map { (d, its) -> d to its }
    }
    val sloMoItems by produceState<List<MediaItem>>(emptyList(), visible) {
        value = withContext(Dispatchers.IO) {
            val out = mutableListOf<MediaItem>()
            for (v in visible.filter { it.isVideo }.take(60)) {
                var r: android.media.MediaMetadataRetriever? = null
                try {
                    r = android.media.MediaMetadataRetriever()
                    r.setDataSource(ctx, v.uri)
                    val fps = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull() ?: 0f
                    if (fps >= 100f) out += v
                } catch (_: Exception) {} finally {
                    try { r?.release() } catch (_: Exception) {}
                }
                if (out.size >= 24) break
            }
            out
        }
    }
    val receiptItems = remember(visible, ctrl.ocrMap, ctrl.labelMap) {
        val keys = listOf("total", "₹", "rs.", "payment", "invoice", "bill", "receipt", "amount", "upi", "paid")
        visible.filter { item ->
            if (item.isVideo) false
            else {
                val ocr = ctrl.ocrMap[item.key]?.lowercase() ?: ""
                val lbl = ctrl.labelMap[item.key] ?: ""
                keys.any { ocr.contains(it) } || lbl.contains("receipt") || lbl.contains("invoice") || lbl.contains("document")
            }
        }
    }
    val handwritingItems = remember(visible, ctrl.ocrMap, ctrl.labelMap) {
        visible.filter { item ->
            if (item.isVideo) false
            else {
                val ocr = ctrl.ocrMap[item.key] ?: ""
                val lbl = ctrl.labelMap[item.key] ?: ""
                ocr.length >= 20 && listOf("handwriting", "letter", "note", "document", "paper", "writing").any { lbl.contains(it) }
            }
        }
    }
    val portraitDepthItems by produceState<List<MediaItem>>(emptyList(), visible) {
        value = withContext(Dispatchers.IO) {
            val out = mutableListOf<MediaItem>()
            for (cand in visible.filter { !it.isVideo && !it.isScreenshot && it.isPortraitOrientation }.take(80)) {
                try {
                    val head = ctx.contentResolver.openInputStream(cand.uri)?.use { ins ->
                        val buf = ByteArray(262144)
                        val n = ins.read(buf)
                        if (n > 0) String(buf.copyOf(n), Charsets.ISO_8859_1) else ""
                    } ?: continue
                    if (head.contains("GDepth") || head.contains("DepthMap") || head.contains("depthmap")) out += cand
                } catch (_: Exception) {}
                if (out.size >= 24) break
            }
            out
        }
    }
    // Best Shots: sharpness first pass over recent photos, then ML Kit face quality re-ranks the shortlist.
    val bestShotItems by produceState<List<MediaItem>>(emptyList(), visible, ctrl.favVersion) {
        value = withContext(Dispatchers.IO) {
            try {
                val cands = visible.filter { !it.isVideo && !it.isScreenshot && !it.isDemo && !it.isVault }.take(300)
                val shortlist = cands.map { it to DuplicateFinder.sharpness(ctx, it) }
                    .sortedByDescending { it.second }.take(60)
                shortlist.map { (item, sharp) ->
                    val faceQ = AiVision.facesFor(ctx, item).maxOfOrNull { it.quality } ?: 0f
                    item to (sharp + faceQ * 80.0 + if (ctrl.isFav(item)) 40.0 else 0.0)
                }.sortedByDescending { it.second }.take(50).map { it.first }
                    .sortedByDescending { it.dateTakenMs }
            } catch (_: Exception) { emptyList() }
        }
    }
    val mediaChips = remember(visible, ctrl.favVersion, sloMoItems, portraitDepthItems, bestShotItems) {
        val liveK = liveKeySet(visible)
        listOf(
            MediaChip("Videos", Icons.Outlined.Videocam, videoItems),
            MediaChip("Portrait", Icons.Filled.Person, portraitDepthItems.ifEmpty { visible.filter { it.isPortraitOrientation && !it.isScreenshot } }),
            MediaChip("Selfies", Icons.Outlined.PhotoCamera, visible.filter { it.isSelfie }),
            MediaChip("Panoramas", Icons.Outlined.Panorama, visible.filter { it.isPanorama }),
            MediaChip("Live Photos", Icons.Filled.Photo, visible.filter { it.key in liveK }),
            MediaChip("Slo-mo", Icons.Filled.AutoAwesome, sloMoItems),
            MediaChip("Screenshots", Icons.Filled.Screenshot, visible.filter { it.isScreenshot }),
            MediaChip("Bursts", Icons.Filled.BurstMode, DuplicateFinder.bursts(visible).flatten()),
            MediaChip("Screen Recordings", Icons.Filled.ScreenRotation, visible.filter { it.isScreenRecording }),
            MediaChip("Best Shots", Icons.Filled.Star, bestShotItems)
        )
    }
    val utilityChips = remember(favItems, ctrl.duplicateGroups, ctrl.hidden, ctrl.trash, receiptItems, handwritingItems, visible, ctrl.vaultVersion, ctrl.albums) {
        val latestYear = visible.maxOfOrNull { yearOf(it.dateTakenMs) }
        val yearItems = if (latestYear == null) emptyList() else visible.filter { yearOf(it.dateTakenMs) == latestYear }
        val docsAlbum = ctrl.albums.firstOrNull { it.name == "Documents" }
        listOf(
            MediaChip("Favorites", Icons.Filled.FavoriteBorder, favItems),
            MediaChip("Duplicates", Icons.Filled.ContentCopy, ctrl.duplicateGroups.flatten()),
            MediaChip("Hidden", Icons.Filled.VisibilityOff, ctrl.hiddenItems(), locked = true),
            MediaChip("Vault", Icons.Filled.Lock, ctrl.vaultItems(), locked = true),
            MediaChip("Cleanup", Icons.Filled.AutoFixHigh, visible.filter { it.isScreenshot }),
            MediaChip("Documents", Icons.Filled.Description, docsAlbum?.let { ctrl.albumItems(it) } ?: emptyList()),
            MediaChip("Year in Review", Icons.Filled.EmojiEvents, yearItems),
            MediaChip("Receipts", Icons.Filled.Receipt, receiptItems),
            MediaChip("Recently Deleted", Icons.Filled.DeleteOutline, ctrl.trashItems(), locked = true),
            MediaChip("Handwriting", Icons.Filled.Draw, handwritingItems),
            MediaChip("Similar", Icons.Filled.CopyAll, visible),
            MediaChip("Insights", Icons.Filled.Insights, visible)
        )
    }
    var showCreateAlbumState = remember { mutableStateOf(false) }
    var albumMenuForState = remember { mutableStateOf<CustomAlbum?>(null) }
    var showSmartDialog by remember { mutableStateOf(false) }
    var smartMenuForState = remember { mutableStateOf<SmartAlbum?>(null) }
    var renameAlbumFor by remember { mutableStateOf<CustomAlbum?>(null) }
    var createShared by remember { mutableStateOf(false) }
    var pinnedEditing by remember { mutableStateOf(false) }
    val pinnedKeys = ctrl.pinnedKeys
    val listState = rememberLazyListState()
    val showCompactCols by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    var showMenu by remember { mutableStateOf(false) }
    var reorderMode by remember { mutableStateOf(false) }
    var viewMode by remember { mutableIntStateOf(0) }
    val albumTiles = remember(ctrl.albums, visible, favItems, videoItems, ctrl.trash, ctrl.hidden, ctrl.showHiddenAlbum, ctrl.geoLabels, ctrl.smartAlbums, ctrl.albumCoverVersion, ctrl.ratings, ctrl.labelMap, ctrl.people, ctrl.favVersion) {
        val list = mutableListOf<AlbumTileData>()
        val trashItemsNow = ctrl.trashItems()
        val hiddenItemsNow = ctrl.hiddenItems()
        list += AlbumTileData("Recents", visible, null) { ctrl.openDetail("Recents", "${visible.size} photos & videos", visible, "recents") }
        list += AlbumTileData("Favorites", favItems, Icons.Filled.Favorite) { ctrl.openDetail("Favorites", "${favItems.size} photos", favItems, "favorites") }
        list += AlbumTileData("Videos", videoItems, Icons.Filled.PlayCircleOutline) { ctrl.openDetail("Videos", "${videoItems.size} videos", videoItems, "videos") }
        if (ctrl.showHiddenAlbum) {
            list += AlbumTileData("Hidden", hiddenItemsNow, Icons.Filled.Lock) {
                if (ctrl.hiddenUnlocked) ctrl.openDetail("Hidden", "${hiddenItemsNow.size} photos", hiddenItemsNow, "hidden")
                else ctrl.requestUnlock?.invoke()
            }
        }
        list += AlbumTileData("Recently Deleted", trashItemsNow, Icons.Filled.Delete) {
            ctrl.openDetail("Recently Deleted", "Items are permanently deleted after 30 days", trashItemsNow, "trash")
        }
        ctrl.albums.forEach { album ->
            val raw = ctrl.albumItems(album)
            val coverKey = GalleryStore.albumCover(ctx, album.name)
            val cov = raw.firstOrNull { it.key == coverKey }
            val its = if (cov != null) listOf(cov) + raw.filter { it.key != cov.key } else raw
            list += AlbumTileData(album.name + if (album.shared) " • Shared" else "", its, null, onLong = { albumMenuForState.value = album }) {
                ctrl.openDetail(album.name, "${its.size} photos" + if (album.shared) " • Shared Album" else "", its, "album:" + album.name)
            }
        }
        ctrl.smartAlbums.forEach { sa ->
            val its = ctrl.smartAlbumItems(sa)
            list += AlbumTileData(sa.name, its, Icons.Filled.Tune, onLong = { smartMenuForState.value = sa }) {
                ctrl.openDetail(sa.name, "Smart album • ${its.size} photos", its, "smartalbum")
            }
        }
        computeAutoAlbums(visible, ctrl).forEach { auto ->
            list += AlbumTileData(auto.title, auto.items, Icons.Filled.AutoAwesome) {
                ctrl.openDetail(auto.title.substringBefore(" •"), auto.title.substringAfter(" •", ""), auto.items, "media:Auto Album")
            }
        }
        list += AlbumTileData("New Album", emptyList(), Icons.Filled.Add) { showCreateAlbumState.value = true }
        list
    }


    // ---- document scanner (ML Kit GMS scanner, camera-capture fallback) ----
    val scanScope = rememberCoroutineScope()
    var scanCaptureUri by remember { mutableStateOf<Uri?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = scanCaptureUri
        if (success && uri != null) {
            scanScope.launch {
                val saved = withContext(Dispatchers.IO) { saveScannedImageUri(ctx, uri) }
                if (saved != null) {
                    val found = withContext(Dispatchers.IO) { PhotoRepository.itemForUri(ctx, saved) }
                    if (found != null) {
                        ctrl.createAlbum("Documents", listOf(found.key))
                        val text = withContext(Dispatchers.IO) { AiVision.recognizeText(ctx, found) }
                        if (!text.isNullOrBlank()) GalleryStore.setCaption(ctx, found.key, text.take(300))
                        withContext(Dispatchers.Main) {
                            ctrl.reload(force = true)
                            toast(ctx, "Saved to Documents")
                        }
                    } else toast(ctx, "Couldn't save the scan")
                } else toast(ctx, "Couldn't save the scan")
            }
        }
        scanCaptureUri = null
    }
    fun cameraFallback() {
        try {
            val dir = File(ctx.cacheDir, "scan").apply { mkdirs() }
            val f = File(dir, "scan_" + System.currentTimeMillis() + ".jpg")
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
            scanCaptureUri = uri
            cameraLauncher.launch(uri)
        } catch (_: Exception) { toast(ctx, "Couldn't open the camera") }
    }
    val scannerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        var handledPages = false
        if (res.resultCode == android.app.Activity.RESULT_OK && res.data != null) {
            try {
                val result = com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.fromActivityResultIntent(res.data)
                val pages = result?.pages ?: emptyList()
                if (pages.isNotEmpty()) {
                    handledPages = true
                    scanScope.launch {
                        val keys = withContext(Dispatchers.IO) {
                            pages.mapNotNull { page -> saveScannedImageUri(ctx, page.imageUri) }
                                .mapNotNull { uri -> PhotoRepository.itemForUri(ctx, uri)?.key }
                        }
                        if (keys.isNotEmpty()) {
                            withContext(Dispatchers.Main) {
                                ctrl.createAlbum("Documents", keys)
                                ctrl.reload(force = true)
                                toast(ctx, "Saved ${keys.size} page(s) to Documents")
                            }
                        } else toast(ctx, "Couldn't save the scan")
                    }
                }
            } catch (_: Exception) {}
        }
        if (!handledPages && res.resultCode == android.app.Activity.RESULT_OK) cameraFallback()
    }
    fun launchDocumentScan() {
        scanScope.launch {
            try {
                val options = com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.Builder()
                    .setScannerMode(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                    .setGalleryImportAllowed(true)
                    .setResultFormats(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                    .build()
                val activity = ctx as? android.app.Activity ?: throw IllegalStateException("no activity")
                val scanner = com.google.mlkit.vision.documentscanner.GmsDocumentScanning.getClient(options)
                val sender = com.google.android.gms.tasks.Tasks.await(scanner.getStartScanIntent(activity), 15, TimeUnit.SECONDS)
                withContext(Dispatchers.Main) {
                    scannerLauncher.launch(androidx.activity.result.IntentSenderRequest.Builder(sender).build())
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { cameraFallback() }
            }
        }
    }

    LaunchedEffect(Unit) { ctrl.ensurePeople(); ctrl.ensurePlaces(); ctrl.ensureDuplicates() }

    fun isCollapsed(id: String) = id in ctrl.collapsedSections
    fun dayTitle(localDate: java.time.LocalDate, count: Int): String {
        val today = java.time.LocalDate.now()
        val label = when (localDate) {
            today -> "Saved Today"
            today.minusDays(1) -> "Yesterday"
            else -> java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d").format(localDate)
        }
        return "$label • $count photos"
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = 18.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Collections", color = palette.textPrimary, fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (reorderMode) {
                        LiquidGlassPillButton(onClick = { reorderMode = false }) {
                            Text("Done", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        LiquidGlassCircleButton(onClick = { showMenu = true }, size = 42.dp) {
                            Icon(Icons.Filled.MoreHoriz, contentDescription = "View options", tint = palette.textPrimary, modifier = Modifier.size(21.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.size(42.dp).clip(CircleShape).background(palette.surfaceElevated)
                                .clickable { ctrl.showSettings = true },
                            contentAlignment = Alignment.Center
                        ) {
                            val avatarItem = remember(ctrl.people, favItems, visible) {
                                ctrl.people.firstOrNull()?.cover ?: favItems.firstOrNull() ?: visible.firstOrNull { !it.isVideo }
                            }
                            if (avatarItem != null) MediaThumb(avatarItem, Modifier.fillMaxSize(), requestPx = 160)
                            else Icon(Icons.Filled.Person, contentDescription = "Settings", tint = palette.textPrimary, modifier = Modifier.size(21.dp))
                        }
                    }
                }
            }

            items(ctrl.sectionOrder, key = { it }) { sectionId ->
                Column {
                    when (sectionId) {
                        "foryou" -> {
                            val cards = buildList {
                                if (onThisDayItems.isNotEmpty()) {
                                    val yrs = Calendar.getInstance().get(Calendar.YEAR) - yearOf(onThisDayItems.first().dateTakenMs)
                                    add(MemoryCard("On This Day", "$yrs year(s) ago • ${onThisDayItems.size} photos", onThisDayItems))
                                }
                                featuredItems.firstOrNull()?.let { first ->
                                    add(MemoryCard("Rediscover", fmtDateShort(first.dateTakenMs), featuredItems.take(24)))
                                }
                                if (oldScreenshotItems.isNotEmpty()) {
                                    add(MemoryCard("Clean up screenshots", "${oldScreenshotItems.size} • ${fmtBytes(oldScreenshotItems.sumOf { it.sizeBytes })}", oldScreenshotItems))
                                }
                                ctrl.people.firstOrNull()?.let { p ->
                                    add(MemoryCard(ctrl.personDisplayName(p), "${p.items.size} photos", p.items))
                                }
                                if (bestShotItems.isNotEmpty()) {
                                    add(MemoryCard("Best Shots", "Your sharpest recent shots", bestShotItems))
                                }
                            }
                            if (cards.isNotEmpty()) {
                                SectionHeader("For You",
                                    collapsed = isCollapsed(sectionId),
                                    onToggleCollapse = { ctrl.toggleSectionCollapsed(sectionId) },
                                    reorderMode = reorderMode,
                                    onMoveUp = { ctrl.moveSection(sectionId, -1) }, onMoveDown = { ctrl.moveSection(sectionId, 1) })
                                if (!isCollapsed(sectionId)) {
                                    LazyRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        itemsIndexed(cards, key = { i, it -> "$i|${it.title}" }) { _, mem ->
                                            MemoryCardView(mem,
                                                onOpen = {
                                                    val person = ctrl.people.firstOrNull { ctrl.personDisplayName(it) == mem.title }
                                                    when {
                                                        mem.title == "Clean up screenshots" -> ctrl.openDetail("Storage Cleanup", "Suggestions to free up space", visible, "cleanup")
                                                        mem.title == "Best Shots" -> ctrl.openDetail("Best Shots", "${mem.items.size} items", mem.items, "media:Best Shots")
                                                        person != null -> ctrl.openDetail(mem.title, mem.subtitle, mem.items, "person")
                                                        else -> ctrl.openDetail(mem.title, mem.subtitle, mem.items, "memory")
                                                    }
                                                },
                                                onPlay = { ctrl.startSlideshow(mem.items, mem.title) })
                                        }
                                    }
                                }
                            }
                        }
                        "recentdays" -> {
                            SectionHeader("Recent Days",
                                collapsed = isCollapsed(sectionId),
                                onToggleCollapse = { ctrl.toggleSectionCollapsed(sectionId) },
                                onTitleClick = { recentDays.firstOrNull()?.let { (d, its) -> ctrl.openDetail(dayTitle(d, its.size), "", its, "day") } },
                                reorderMode = reorderMode,
                                onMoveUp = { ctrl.moveSection(sectionId, -1) }, onMoveDown = { ctrl.moveSection(sectionId, 1) })
                            if (!isCollapsed(sectionId)) {
                                LazyRow(
                                    Modifier.padding(vertical = 6.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(recentDays, key = { it.first.toString() }) { (date, dayItems) ->
                                        RecentDayCard(date, dayItems) { ctrl.openDetail(dayTitle(date, dayItems.size), "", dayItems, "day") }
                                    }
                                    if (recentDays.isEmpty()) {
                                        item {
                                            Box(Modifier.padding(8.dp).clip(RoundedCornerShape(20.dp)).liquidGlass(RoundedCornerShape(20.dp), palette).padding(18.dp)) {
                                                Text("Recent days will appear here as you take photos.", color = palette.textSecondary, fontSize = 14.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        "peoplepets" -> {
                            SectionHeader("People & Pets",
                                navCircle = true,
                                onNav = {
                                    ctrl.openDetail("People & Pets", "${ctrl.people.size} people", ctrl.people.flatMap { it.items }, "peopleall")
                                },
                                reorderMode = reorderMode,
                                onMoveUp = { ctrl.moveSection(sectionId, -1) }, onMoveDown = { ctrl.moveSection(sectionId, 1) })
                            if (!isCollapsed(sectionId)) {
                                when (ctrl.peopleState) {
                                    "loading" -> Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                                        androidx.compose.material3.CircularProgressIndicator(color = palette.blue, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(10.dp)); Text("Finding faces in your photos…", color = palette.textSecondary, fontSize = 14.sp)
                                    }
                                    else -> {
                                        val petItems = visible.filter { val s = (it.bucket + " " + it.displayName).lowercase(); s.contains("pet") || s.contains("dog") || s.contains("cat") }
                                        if (ctrl.people.isEmpty() && petItems.isEmpty()) {
                                            Text("People and pets you identify will appear here. Faces are detected on-device from your photos.",
                                                color = palette.textSecondary, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
                                        } else {
                                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                                                items(ctrl.people.take(14), key = { it.id }) { person ->
                                                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(76.dp)
                                                        .clickable { ctrl.openDetail(ctrl.personDisplayName(person), "${person.items.size} photos & videos", person.items, "person") }) {
                                                        FaceCropThumb(person.cover, person.faceCx, person.faceCy, Modifier.size(68.dp))
                                                        Spacer(Modifier.height(6.dp))
                                                        Text(ctrl.personDisplayName(person), color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        Text("${person.items.size}", color = palette.textSecondary, fontSize = 12.sp)
                                                    }
                                                }
                                                if (petItems.isNotEmpty()) {
                                                    item {
                                                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(76.dp)
                                                            .clickable { ctrl.openDetail("Pets", "${petItems.size} photos", petItems, "pets") }) {
                                                            Box(Modifier.size(68.dp).clip(CircleShape)) { MediaThumb(petItems.first(), Modifier.fillMaxSize()) }
                                                            Spacer(Modifier.height(6.dp))
                                                            Text("Pets", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                                            Text("${petItems.size}", color = palette.textSecondary, fontSize = 12.sp)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        "memories" -> {
                            SectionHeader("Memories",
                                collapsed = isCollapsed(sectionId),
                                onToggleCollapse = { ctrl.toggleSectionCollapsed(sectionId) },
                                onTitleClick = { memories.firstOrNull()?.let { ctrl.openDetail(it.title, it.subtitle, it.items, "memory") } },
                                reorderMode = reorderMode,
                                onMoveUp = { ctrl.moveSection(sectionId, -1) }, onMoveDown = { ctrl.moveSection(sectionId, 1) })
                            if (!isCollapsed(sectionId)) {
                                LazyRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    item {
                                        Box(
                                            Modifier.width(172.dp).height(210.dp).clip(RoundedCornerShape(24.dp)).background(palette.surfaceElevated)
                                                .clickable { ctrl.memoryEditTitle = "New Memory"; ctrl.memoryEditItems = emptyList() }
                                        ) {
                                            memories.firstOrNull()?.items?.firstOrNull()?.let { cover ->
                                                MediaThumb(cover, Modifier.fillMaxSize(), requestPx = 480)
                                                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
                                            }
                                            Row(
                                                Modifier.align(Alignment.BottomStart).padding(12.dp).clip(RoundedCornerShape(50))
                                                    .background(Color.White.copy(alpha = 0.92f)).padding(horizontal = 11.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = Color.Black, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text("Type to Create", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                    // index-prefixed key: titles/subtitles alone can collide
                                    // (e.g. two trip-derived memories with the same bucket+range)
                                    itemsIndexed(memories, key = { i, it -> "$i|${it.title}|${it.subtitle}" }) { _, mem ->
                                        MemoryCardView(mem, onOpen = { ctrl.openDetail(mem.title, mem.subtitle, mem.items, "memory") },
                                            onPlay = { ctrl.startSlideshow(mem.items, mem.title) })
                                    }
                                    if (memories.isEmpty()) {
                                        item {
                                            Box(Modifier.padding(8.dp).clip(RoundedCornerShape(22.dp)).liquidGlass(RoundedCornerShape(22.dp), palette).padding(20.dp)) {
                                                Text("Memories will appear as your library grows.", color = palette.textSecondary, fontSize = 14.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        "trips" -> {
                            SectionHeader("Trips",
                                collapsed = isCollapsed(sectionId),
                                onToggleCollapse = { ctrl.toggleSectionCollapsed(sectionId) },
                                onTitleClick = { trips.firstOrNull()?.let { ctrl.openDetail(it.title.substringBefore(" •"), it.title.substringAfter(" •", ""), it.items, "trip") } },
                                reorderMode = reorderMode,
                                onMoveUp = { ctrl.moveSection(sectionId, -1) }, onMoveDown = { ctrl.moveSection(sectionId, 1) })
                            if (!isCollapsed(sectionId) && trips.isNotEmpty()) {
                                LazyRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    itemsIndexed(trips, key = { i, it -> "$i|${it.title}" }) { _, trip ->
                                        TripCard(trip) { ctrl.openDetail(trip.title.substringBefore(" •"), trip.title.substringAfter(" •", ""), trip.items, "trip") }
                                    }
                                }
                            }
                        }
                        "featured" -> {
                            if (featuredItems.isNotEmpty()) {
                                SectionHeader("Featured Photos",
                                    collapsed = isCollapsed(sectionId),
                                    onToggleCollapse = { ctrl.toggleSectionCollapsed(sectionId) },
                                    onTitleClick = { ctrl.openDetail("Featured Photos", "${featuredItems.size} photos", featuredItems, "featured") },
                                    reorderMode = reorderMode,
                                    onMoveUp = { ctrl.moveSection(sectionId, -1) }, onMoveDown = { ctrl.moveSection(sectionId, 1) })
                                if (!isCollapsed(sectionId)) {
                                    LazyRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        items(featuredItems, key = { it.key }) { item ->
                                            Box(
                                                Modifier.size(132.dp).clip(RoundedCornerShape(18.dp))
                                                    .clickable { ctrl.openViewer(featuredItems, featuredItems.indexOfFirst { it.key == item.key }.coerceAtLeast(0)) }
                                            ) { MediaThumb(item, Modifier.fillMaxSize(), requestPx = 360) }
                                        }
                                    }
                                }
                            }
                        }
                        "mediatypes" -> {
                            SectionHeader("Media Types",
                                collapsed = isCollapsed(sectionId),
                                onToggleCollapse = { ctrl.toggleSectionCollapsed(sectionId) },
                                onTitleClick = { mediaChips.firstOrNull { it.items.isNotEmpty() }?.let { ctrl.openDetail(it.title, "${it.items.size} items", it.items, "media:" + it.title) } },
                                reorderMode = reorderMode,
                                onMoveUp = { ctrl.moveSection(sectionId, -1) }, onMoveDown = { ctrl.moveSection(sectionId, 1) })
                            if (!isCollapsed(sectionId)) {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    mediaChips.chunked(2).forEach { rowChips ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            rowChips.forEach { chip ->
                                                MediaChipView(chip, Modifier.weight(1f)) {
                                                    if (chip.items.isEmpty()) toast(ctx, "No ${chip.title.lowercase()} yet")
                                                    else ctrl.openDetail(chip.title, "${chip.items.size} items", chip.items, "media:" + chip.title)
                                                }
                                            }
                                            if (rowChips.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                        "utilities" -> {
                            SectionHeader("Utilities",
                                collapsed = isCollapsed(sectionId),
                                onToggleCollapse = { ctrl.toggleSectionCollapsed(sectionId) },
                                reorderMode = reorderMode,
                                onMoveUp = { ctrl.moveSection(sectionId, -1) }, onMoveDown = { ctrl.moveSection(sectionId, 1) })
                            if (!isCollapsed(sectionId)) {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    utilityChips.chunked(2).forEach { rowChips ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            rowChips.forEach { chip ->
                                                MediaChipView(chip, Modifier.weight(1f)) {
                                                    when (chip.title) {
                                                        "Favorites" -> ctrl.openDetail("Favorites", "${favItems.size} photos", favItems, "favorites")
                                                        "Duplicates" -> {
                                                            if (ctrl.duplicatesState == "loading") toast(ctx, "Finding duplicates…")
                                                            else if (ctrl.duplicateGroups.isEmpty()) toast(ctx, "No duplicates found")
                                                            else ctrl.openDetail("Duplicates", "${ctrl.duplicateGroups.size} sets • Keep the best copy", ctrl.duplicateGroups.flatten(), "duplicates")
                                                        }
                                                        "Similar" -> ctrl.openDetail("Similar Photos", "Near-identical shots, grouped", visible, "similar")
                                                        "Insights" -> ctrl.openDetail("Library Insights", "Your library at a glance", visible, "insights")
                                                        "Vault" -> {
                                                            val vaultNow = ctrl.vaultItems()
                                                            if (vaultNow.isEmpty()) toast(ctx, "Vault is empty — open a photo's ••• menu and choose Move to Encrypted Vault")
                                                            else if (ctrl.vaultUnlocked) ctrl.openDetail("Vault", "Encrypted • ${vaultNow.size} photos", vaultNow, "vault")
                                                            else ctrl.requestUnlock?.invoke()
                                                        }
                                                        "Cleanup" -> ctrl.openDetail("Storage Cleanup", "Suggestions to free up space", visible, "cleanup")
                                                        "Documents" -> launchDocumentScan()
                                                        "Year in Review" -> {
                                                            val yr = visible.maxOfOrNull { yearOf(it.dateTakenMs) } ?: Calendar.getInstance().get(Calendar.YEAR)
                                                            val yItems = visible.filter { yearOf(it.dateTakenMs) == yr }
                                                            if (yItems.isEmpty()) toast(ctx, "No photos found for $yr yet")
                                                            else ctrl.openDetail("$yr in Review", "${yItems.size} photos & videos", yItems, "yearreview")
                                                        }
                                                        "Hidden" -> {
                                                            if (ctrl.hiddenUnlocked) ctrl.openDetail("Hidden", "${ctrl.hiddenItems().size} photos", ctrl.hiddenItems(), "hidden")
                                                            else ctrl.requestUnlock?.invoke()
                                                        }
                                                        "Recently Deleted" -> ctrl.openDetail("Recently Deleted", "Items are permanently deleted after 30 days", ctrl.trashItems(), "trash")
                                                        else -> {
                                                            if (chip.items.isEmpty()) toast(ctx, "No ${chip.title.lowercase()} found yet")
                                                            else ctrl.openDetail(chip.title, "${chip.items.size} items", chip.items, "media:" + chip.title)
                                                        }
                                                    }
                                                }
                                            }
                                            if (rowChips.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                        "albums" -> {
                            SectionHeader("Albums",
                                collapsed = isCollapsed(sectionId),
                                onToggleCollapse = { ctrl.toggleSectionCollapsed(sectionId) },
                                trailing = {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        LiquidGlassCircleButton(onClick = { showSmartDialog = true }, size = 34.dp) {
                                            Icon(Icons.Filled.Tune, contentDescription = "New Smart Album", tint = palette.blue, modifier = Modifier.size(18.dp))
                                        }
                                        LiquidGlassCircleButton(onClick = { showCreateAlbumState.value = true }, size = 34.dp) {
                                            Icon(Icons.Filled.Add, contentDescription = "New Album", tint = palette.blue, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                },
                                reorderMode = reorderMode,
                                onMoveUp = { ctrl.moveSection(sectionId, -1) }, onMoveDown = { ctrl.moveSection(sectionId, 1) })
                            if (!isCollapsed(sectionId)) {
                                LazyRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    // index-prefixed key: a custom album can be named like a
                                    // built-in tile ("Favorites", "Recents", ...) or renamed to
                                    // collide with another album — title alone is not unique.
                                    itemsIndexed(albumTiles, key = { i, it -> "$i|${it.title}" }) { _, tile -> AlbumCardView(tile) }
                                }
                            }
                        }
                        "places" -> {
                            SectionHeader("Places",
                                collapsed = isCollapsed(sectionId),
                                onToggleCollapse = { ctrl.toggleSectionCollapsed(sectionId) },
                                reorderMode = reorderMode,
                                onMoveUp = { ctrl.moveSection(sectionId, -1) }, onMoveDown = { ctrl.moveSection(sectionId, 1) })
                            if (!isCollapsed(sectionId)) {
                                Column {
                                    if (places.isEmpty()) {
                                        Text("Photos with location will show up on the map", color = palette.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp))
                                    }
                                    Box(
                                        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().height(230.dp)
                                            .clip(RoundedCornerShape(24.dp)).background(palette.surfaceElevated)
                                    ) {
                                        if (places.isEmpty()) {
                                            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                                                Icon(Icons.Filled.LocationOn, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(34.dp))
                                                Spacer(Modifier.height(6.dp))
                                                Text("No locations yet", color = palette.textSecondary, fontSize = 14.sp)
                                            }
                                        } else {
                                            RealMapView(places, Modifier.fillMaxSize(), onPlaceTap = { place ->
                                                ctrl.openDetail(ctrl.placeLabel(place), "${place.items.size} photos", place.items, "place")
                                            })
                                            Column(Modifier.align(Alignment.TopStart).padding(14.dp)) {
                                                Text(places.maxByOrNull { it.items.size }?.let { ctrl.placeLabel(it) } ?: "", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${places.sumOf { it.items.size }} photos with locations", color = palette.textSecondary, fontSize = 13.sp)
                                            }
                                        }
                                    }
                                    places.take(4).forEach { place ->
                                        PlaceRow(place, ctrl.placeLabel(place)) { ctrl.openDetail(ctrl.placeLabel(place), "${place.items.size} photos", place.items, "place") }
                                    }
                                }
                            }
                        }
                        "pinned" -> {
                            SectionHeader("Pinned",
                                collapsed = isCollapsed(sectionId),
                                onToggleCollapse = { ctrl.toggleSectionCollapsed(sectionId) },
                                trailing = {
                                    Text(if (pinnedEditing) "Done" else "Edit", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { pinnedEditing = !pinnedEditing }.padding(6.dp))
                                },
                                reorderMode = reorderMode,
                                onMoveUp = { ctrl.moveSection(sectionId, -1) }, onMoveDown = { ctrl.moveSection(sectionId, 1) })
                            if (!isCollapsed(sectionId)) {
                                if (pinnedKeys.isEmpty()) {
                                    Text("Pin albums, people and places from their ••• menus.", color = palette.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp))
                                } else {
                                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                                        items(pinnedKeys, key = { it }) { key ->
                                            val pTitle = when {
                                                key.startsWith("album:") -> key.removePrefix("album:")
                                                key.startsWith("person:") -> ctrl.people.firstOrNull { it.id == key.removePrefix("person:") }?.let { ctrl.personDisplayName(it) } ?: "Person"
                                                key.startsWith("place:") -> key.removePrefix("place:")
                                                key.startsWith("folder:") -> key.removePrefix("folder:")
                                                key == "fav" -> "Favorites"; key == "onthisday" -> "On This Day"; key == "map" -> "Map"
                                                key == "deleted" -> "Recently Deleted"; key == "featured" -> "Featured Photos"; else -> "Videos"
                                            }
                                            val pItems: List<MediaItem> = when {
                                                key.startsWith("album:") -> ctrl.albums.firstOrNull { it.name == key.removePrefix("album:") }?.let { ctrl.albumItems(it) } ?: emptyList()
                                                key.startsWith("person:") -> ctrl.people.firstOrNull { it.id == key.removePrefix("person:") }?.items ?: emptyList()
                                                key.startsWith("place:") -> places.firstOrNull { ctrl.placeLabel(it) == key.removePrefix("place:") }?.items ?: emptyList()
                                                key.startsWith("folder:") -> visible.filter { it.bucket == key.removePrefix("folder:") }
                                                key == "fav" -> favItems
                                                key == "onthisday" -> onThisDayItems
                                                key == "map" -> places.maxByOrNull { it.items.size }?.items ?: emptyList()
                                                key == "featured" -> featuredItems
                                                key == "deleted" -> ctrl.trashItems()
                                                else -> videoItems
                                            }
                                            val pIcon = when {
                                                key.startsWith("album:") -> Icons.Filled.PhotoLibrary
                                                key.startsWith("person:") -> Icons.Filled.Person
                                                key.startsWith("place:") || key == "map" -> Icons.Filled.LocationOn
                                                key.startsWith("folder:") -> Icons.Filled.Folder
                                                key == "fav" -> Icons.Filled.Favorite; key == "onthisday" -> Icons.Filled.Schedule
                                                key == "featured" -> Icons.Filled.AutoAwesome
                                                key == "deleted" -> Icons.Filled.Delete; else -> Icons.Filled.PlayCircleOutline
                                            }
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier.width(86.dp).clip(RoundedCornerShape(18.dp)).clickable(enabled = !pinnedEditing) {
                                                    when {
                                                        key.startsWith("album:") -> ctrl.openDetail(pTitle, "${pItems.size} photos", pItems, "album:$pTitle")
                                                        key.startsWith("person:") -> ctrl.openDetail(pTitle, "${pItems.size} photos & videos", pItems, "person")
                                                        key.startsWith("place:") -> ctrl.openDetail(pTitle, "${pItems.size} photos", pItems, "place")
                                                        key.startsWith("folder:") -> ctrl.openDetail(pTitle, "${pItems.size} photos & videos", pItems, "folder")
                                                        key == "fav" -> ctrl.openDetail("Favorites", "${favItems.size} photos", favItems, "favorites")
                                                        key == "onthisday" -> if (onThisDayItems.isNotEmpty()) ctrl.openDetail("On This Day", "${onThisDayItems.size} photos", onThisDayItems, "memory")
                                                        key == "featured" -> ctrl.openDetail("Featured Photos", "${featuredItems.size} photos", featuredItems, "featured")
                                                        key == "map" -> places.maxByOrNull { it.items.size }?.let { ctrl.openDetail(ctrl.placeLabel(it), "${it.items.size} photos", it.items, "place") }
                                                            ?: toast(ctx, "No photo locations yet")
                                                        key == "deleted" -> ctrl.openDetail("Recently Deleted", "Items are permanently deleted after 30 days", ctrl.trashItems(), "trash")
                                                        else -> ctrl.openDetail("Videos", "${videoItems.size} videos", videoItems, "videos")
                                                    }
                                                }.padding(vertical = 4.dp)
                                            ) {
                                                Box(Modifier.size(84.dp).clip(RoundedCornerShape(18.dp)).background(palette.surfaceElevated)) {
                                                    if (pItems.isNotEmpty()) MediaThumb(pItems.first(), Modifier.fillMaxSize(), requestPx = 240)
                                                    else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                        Icon(pIcon, contentDescription = null, tint = palette.blue, modifier = Modifier.size(32.dp))
                                                    }
                                                    if (pinnedEditing) {
                                                        Box(
                                                            Modifier.align(Alignment.TopStart).padding(6.dp).size(24.dp).clip(CircleShape)
                                                                .background(palette.red)
                                                                .clickable { ctrl.applyPinnedKeys(ctrl.pinnedKeys - key) },
                                                            contentAlignment = Alignment.Center
                                                        ) { Icon(Icons.Filled.Remove, contentDescription = "Remove pin", tint = Color.White, modifier = Modifier.size(15.dp)) }
                                                    }
                                                }
                                                Spacer(Modifier.height(5.dp))
                                                Text(pTitle, color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${pItems.size}", color = palette.textSecondary, fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        "folders" -> {
                            if (buckets.isNotEmpty()) {
                                SectionHeader("Folders",
                                    collapsed = isCollapsed(sectionId),
                                    onToggleCollapse = { ctrl.toggleSectionCollapsed(sectionId) },
                                    reorderMode = reorderMode,
                                    onMoveUp = { ctrl.moveSection(sectionId, -1) }, onMoveDown = { ctrl.moveSection(sectionId, 1) })
                                if (!isCollapsed(sectionId)) {
                                    Column {
                                        buckets.forEach { (bucket, its) ->
                                            AlbumListRow(its.take(4), bucket, its.size, Icons.Filled.Folder) { ctrl.openDetail(bucket, "${its.size} photos & videos", its, "folder") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(30.dp)) }
        }

        androidx.compose.animation.AnimatedVisibility(visible = showCompactCols && !showMenu) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(24.dp)).background(palette.surfaceElevated.copy(alpha = 0.92f))
                    .border(1.dp, palette.glassBorderHighlight, RoundedCornerShape(24.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Collections", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(palette.surface)
                        .clickable { showMenu = true },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Filled.MoreHoriz, contentDescription = "View options", tint = palette.textPrimary, modifier = Modifier.size(17.dp)) }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(palette.surfaceElevated)
                        .clickable { ctrl.showSettings = true },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Filled.Person, contentDescription = "Settings", tint = palette.textPrimary, modifier = Modifier.size(17.dp)) }
            }
        }
        if (showMenu) {
            Box(
                Modifier.fillMaxSize().clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { showMenu = false }
            )
            Column(
                Modifier.align(Alignment.TopEnd).padding(top = 84.dp, end = 14.dp).width(252.dp)
                    .shadow(18.dp, RoundedCornerShape(28.dp))
                    .clip(RoundedCornerShape(28.dp))
                    .background(palette.surfaceElevated.copy(alpha = 0.97f))
                    .border(1.dp, palette.glassBorderHighlight, RoundedCornerShape(28.dp))
                    .padding(12.dp)
            ) {
                // view-mode icons (image 3)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(palette.surface.copy(alpha = 0.8f)).padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val modes = listOf(
                        Triple(0, Icons.Filled.ViewList, "Expanded"),
                        Triple(1, Icons.Filled.GridView, "Compact"),
                        Triple(2, Icons.Filled.CropSquare, "Focused")
                    )
                    modes.forEach { (mode, icon, desc) ->
                        val sel = viewMode == mode
                        Box(
                            Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (sel) palette.surfaceElevated else Color.Transparent)
                                .border(if (sel) 1.dp else 0.dp, palette.separator.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                                .clickable {
                                    viewMode = mode
                                    when (mode) {
                                        0 -> ctrl.applyCollapsedSections(emptySet())
                                        1 -> ctrl.applyCollapsedSections(ctrl.sectionOrder.toSet())
                                        else -> ctrl.applyCollapsedSections(ctrl.sectionOrder.drop(1).toSet())
                                    }
                                    showMenu = false
                                },
                            contentAlignment = Alignment.Center
                        ) { Icon(icon, contentDescription = desc, tint = if (sel) palette.textPrimary else palette.textSecondary, modifier = Modifier.size(19.dp)) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                CollectionsMenuRow("Show All") { ctrl.applyCollapsedSections(emptySet()); viewMode = 0; showMenu = false }
                CollectionsMenuRow("Collapse All") { ctrl.applyCollapsedSections(ctrl.sectionOrder.toSet()); viewMode = 1; showMenu = false }
                Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(palette.separator.copy(alpha = 0.7f)))
                CollectionsMenuRow("Reorder") { reorderMode = true; showMenu = false }
            }
        }
    }

    if (showCreateAlbumState.value) {
        CreateAlbumDialog(onDismiss = { showCreateAlbumState.value = false }, title = if (createShared) "New Shared Album" else "New Album",
            onCreate = { name -> showCreateAlbumState.value = false; ctrl.createAlbum(name, emptyList()); ctrl.setAlbumShared(name, createShared); createShared = false; toast(ctx, "Created album $name") })
    }
    albumMenuForState.value?.let { album ->
        GlassSheet(onDismiss = { albumMenuForState.value = null }) {
            Text(album.name, color = palette.textPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            MenuRow(Icons.Filled.Edit, "Rename Album") { renameAlbumFor = album; albumMenuForState.value = null }
            MenuRow(if (album.shared) Icons.Filled.GroupOff else Icons.Filled.Group, if (album.shared) "Stop Sharing Album" else "Share Album") {
                ctrl.setAlbumShared(album.name, !album.shared); albumMenuForState.value = null
                toast(ctx, if (album.shared) "Sharing stopped" else "Album is now shared")
            }
            if (album.shared) MenuRow(Icons.Filled.Link, "Copy Sharing Link") {
                PhotoActions.copyText(ctx, "https://ganesh.photos/shared/${album.name.lowercase().replace(' ', '-')}", "Sharing Link")
                albumMenuForState.value = null; toast(ctx, "Link copied")
            }
            MenuRow(Icons.Filled.Add, "Add Photos") {
                albumMenuForState.value = null
                ctrl.openDetail("Add to ${album.name}", "Select photos to add", visible, "addtoalbum:" + album.name)
            }
            MenuRow(Icons.Filled.Image, "Change Cover…") {
                albumMenuForState.value = null
                ctrl.openDetail(album.name, "${ctrl.albumItems(album).size} photos", ctrl.albumItems(album), "album:" + album.name)
                toast(ctx, "Long-press a photo and tap “Set as album cover”")
            }
            MenuRow(Icons.Filled.Archive, "Export Album (ZIP)") {
                albumMenuForState.value = null
                scanScope.launch {
                    val f = withContext(Dispatchers.IO) { buildAlbumZipFile(ctx, ctrl, album.name, ctrl.albumItems(album)) }
                    if (f != null) shareFileIntent(ctx, f, "application/zip", "Export Album") else toast(ctx, "Couldn't export this album")
                }
            }
            MenuRow(Icons.Filled.Book, "Photo Book (PDF)") {
                albumMenuForState.value = null
                scanScope.launch {
                    val uri = withContext(Dispatchers.IO) { generatePhotoBookPdf(ctx, album.name, ctrl.albumItems(album)) }
                    if (uri != null) { toast(ctx, "Photo book saved to Documents"); sharePdfUri(ctx, uri) } else toast(ctx, "Couldn't create the photo book")
                }
            }
            MenuRow(Icons.Filled.Delete, "Delete Album", destructive = true) {
                ctrl.deleteAlbum(album.name); albumMenuForState.value = null; toast(ctx, "Album deleted")
            }
            Spacer(Modifier.height(10.dp))
            LiquidGlassPillButton(onClick = { albumMenuForState.value = null }, modifier = Modifier.fillMaxWidth()) {
                Text("Cancel", color = palette.blue, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    renameAlbumFor?.let { album ->
        CreateAlbumDialog(onDismiss = { renameAlbumFor = null }, initial = album.name, title = "Rename Album",
            onCreate = { name -> ctrl.renameAlbum(album.name, name); renameAlbumFor = null })
    }
    if (showSmartDialog) {
        SmartAlbumDialog(onDismiss = { showSmartDialog = false }, onCreate = { sa ->
            showSmartDialog = false
            ctrl.createSmartAlbum(sa)
            toast(ctx, "Created smart album ${sa.name}")
        })
    }
    smartMenuForState.value?.let { sa ->
        GlassSheet(onDismiss = { smartMenuForState.value = null }) {
            Text(sa.name, color = palette.textPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("Smart album • ${ctrl.smartAlbumItems(sa).size} photos", color = palette.textSecondary, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            MenuRow(Icons.Filled.Delete, "Delete Smart Album", destructive = true) {
                ctrl.deleteSmartAlbum(sa.name); smartMenuForState.value = null; toast(ctx, "Smart album deleted")
            }
            Spacer(Modifier.height(10.dp))
            LiquidGlassPillButton(onClick = { smartMenuForState.value = null }, modifier = Modifier.fillMaxWidth()) {
                Text("Cancel", color = palette.blue, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun CollectionsMenuRow(label: String, onClick: () -> Unit) {
    val palette = LocalIosPalette.current
    Text(
        label, color = palette.textPrimary, fontSize = 16.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 12.dp)
    )
}

@Composable
fun SectionHeader(
    title: String,
    collapsed: Boolean = false,
    onToggleCollapse: (() -> Unit)? = null,
    onTitleClick: (() -> Unit)? = null,
    navCircle: Boolean = false,
    onNav: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    reorderMode: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null
) {
    val palette = LocalIosPalette.current
    val headerHaptic = LocalHapticFeedback.current
    val blueCircle = Color(0xFF007AFF).copy(alpha = 0.18f)
    Row(
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 16.dp, top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (reorderMode) {
            Icon(Icons.Filled.DragHandle, contentDescription = "Drag to reorder", tint = palette.textSecondary, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(27.dp).clip(CircleShape).background(palette.surfaceElevated)
                    .clickable { onMoveUp?.invoke() },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up", tint = palette.textPrimary, modifier = Modifier.size(16.dp)) }
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier.size(27.dp).clip(CircleShape).background(palette.surfaceElevated)
                    .clickable { onMoveDown?.invoke() },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move down", tint = palette.textPrimary, modifier = Modifier.size(16.dp)) }
            Spacer(Modifier.width(10.dp))
        }
        Row(
            Modifier.clip(RoundedCornerShape(10.dp)).then(if (onTitleClick != null) Modifier.clickable { onTitleClick() } else Modifier),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, color = palette.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            if (onTitleClick != null) Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
        if (trailing != null) Spacer(Modifier.width(8.dp))
        if (navCircle) {
            Box(
                Modifier.size(27.dp).clip(CircleShape).background(blueCircle)
                    .clickable { headerHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onNav?.invoke() },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.ChevronRight, contentDescription = "Open", tint = Color(0xFF007AFF), modifier = Modifier.size(16.dp)) }
        } else if (onToggleCollapse != null) {
            Box(
                Modifier.size(27.dp).clip(CircleShape).background(blueCircle)
                    .clickable { headerHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onToggleCollapse() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.KeyboardArrowDown, contentDescription = if (collapsed) "Expand" else "Collapse",
                    tint = Color(0xFF007AFF), modifier = Modifier.size(16.dp)
                        .graphicsLayer { rotationZ = if (collapsed) 180f else 0f }
                )
            }
        }
    }
}

@Composable
fun MemoryCardView(mem: MemoryCard, onOpen: () -> Unit, onPlay: () -> Unit) {
    val palette = LocalIosPalette.current
    val cardInteraction = remember { MutableInteractionSource() }
    val cardPressed by cardInteraction.collectIsPressedAsState()
    Box(
        Modifier.width(172.dp).height(210.dp)
            .graphicsLayer {
                val s = if (cardPressed) 0.97f else 1f
                scaleX = s; scaleY = s
            }
            .clip(RoundedCornerShape(24.dp)).clickable(interactionSource = cardInteraction, indication = null) { onOpen() }
    ) {
        if (mem.items.isNotEmpty()) MediaThumb(mem.items.first(), Modifier.fillMaxSize(), requestPx = 384)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)), startY = 220f)))
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
            Text(mem.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        // iOS shows no play button on the card itself; playback lives in the memory detail.
    }
}

@Composable
fun TripCard(trip: TripGroup, onClick: () -> Unit) {
    val tripInteraction = remember { MutableInteractionSource() }
    val tripPressed by tripInteraction.collectIsPressedAsState()
    Box(
        Modifier.width(172.dp).height(210.dp)
            .graphicsLayer {
                val s = if (tripPressed) 0.97f else 1f
                scaleX = s; scaleY = s
            }
            .clip(RoundedCornerShape(24.dp)).clickable(interactionSource = tripInteraction, indication = null) { onClick() }
    ) {
        if (trip.items.isNotEmpty()) MediaThumb(trip.items.first(), Modifier.fillMaxSize(), requestPx = 520)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)), startY = 220f)))
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
            Text(trip.title.substringBefore(" •"), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun PlacesMapCanvas(places: List<PlaceGroup>, modifier: Modifier = Modifier) {
    val palette = LocalIosPalette.current
    Canvas(modifier) {
        val minLat = places.minOf { it.lat }; val maxLat = places.maxOf { it.lat }
        val minLon = places.minOf { it.lon }; val maxLon = places.maxOf { it.lon }
        val latRange = (maxLat - minLat).takeIf { it > 0.001 } ?: 0.01
        val lonRange = (maxLon - minLon).takeIf { it > 0.001 } ?: 0.01
        // faint road-like lines
        val road = PaintRoad(palette)
        val rnd = kotlin.random.Random(42)
        repeat(14) {
            val y = size.height * rnd.nextFloat()
            drawLine(color = road, start = Offset(0f, y), end = Offset(size.width, y + (rnd.nextFloat() - 0.5f) * 90f), strokeWidth = 1.5f)
        }
        repeat(10) {
            val x = size.width * rnd.nextFloat()
            drawLine(color = road, start = Offset(x, 0f), end = Offset(x + (rnd.nextFloat() - 0.5f) * 90f, size.height), strokeWidth = 1.5f)
        }
        places.forEach { p ->
            val fx = ((p.lon - minLon) / lonRange).toFloat().coerceIn(0.06f, 0.94f)
            val fy = 1f - ((p.lat - minLat) / latRange).toFloat().coerceIn(0.06f, 0.94f)
            val cx2 = size.width * fx; val cy2 = size.height * fy
            val r = 10f + kotlin.math.min(16f, p.items.size.toFloat())
            drawCircle(color = palette.blue.copy(alpha = 0.28f), radius = r + 9f, center = Offset(cx2, cy2))
            drawCircle(color = palette.blue, radius = r, center = Offset(cx2, cy2))
            drawCircle(color = Color.White, radius = r * 0.42f, center = Offset(cx2, cy2))
        }
    }
}

private fun PaintRoad(palette: IosPalette): Color = palette.textSecondary.copy(alpha = 0.22f)

@Composable
fun PlaceRow(place: PlaceGroup, label: String, onClick: () -> Unit) {
    val palette = LocalIosPalette.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(16.dp)).clickable { onClick() }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(palette.surfaceElevated), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.LocationOn, contentDescription = null, tint = palette.blue, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${place.items.size} photos • ${"%.2f, %.2f".format(place.lat, place.lon)}", color = palette.textSecondary, fontSize = 13.sp)
        }
        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = palette.textSecondary)
    }
}

data class MediaTypeRowData(val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val items: List<MediaItem>)

fun mediaTypeRows(ctrl: GalleryController, visible: List<MediaItem>): List<MediaTypeRowData> {
    val rows = mutableListOf<MediaTypeRowData>()
    fun add(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, list: List<MediaItem>) { if (list.isNotEmpty()) rows += MediaTypeRowData(title, icon, list) }
    rows += MediaTypeRowData("Favorites", Icons.Filled.Favorite, visible.filter { ctrl.isFav(it) })
    add("Videos", Icons.Filled.VideoLibrary, visible.filter { it.isVideo })
    val lk = liveKeySet(visible); add("Live Photos", Icons.Filled.Photo, visible.filter { it.key in lk })
    add("Screenshots", Icons.Filled.Screenshot, visible.filter { it.isScreenshot })
    add("Screen Recordings", Icons.Filled.ScreenRotation, visible.filter { it.isScreenRecording })
    add("Selfies", Icons.Filled.Person, visible.filter { it.isSelfie })
    add("Portraits", Icons.Filled.Image, visible.filter { it.isPortraitOrientation })
    add("Panoramas", Icons.Outlined.Panorama, visible.filter { it.isPanorama })
    add("Bursts", Icons.Filled.BurstMode, DuplicateFinder.bursts(visible).flatten())
    val noShot = visible.filter { !it.isScreenshot }
    rows += MediaTypeRowData("Recently Added", Icons.Filled.Schedule, visible.take(50))
    return rows.filter { it.items.isNotEmpty() || it.title == "Favorites" }
}

@Composable
fun MediaTypeRow(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, items: List<MediaItem>, onClick: () -> Unit) {
    val palette = LocalIosPalette.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp)).clickable { onClick() }.padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp))) {
            if (items.isNotEmpty()) MediaThumb(items.first(), Modifier.fillMaxSize(), requestPx = 200)
            else Box(Modifier.fillMaxSize().background(palette.surfaceElevated), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = palette.blue)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text("${items.size}", color = palette.textSecondary, fontSize = 13.sp)
        }
        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = palette.textSecondary)
    }
}

@Composable
fun AlbumListRow(covers: List<MediaItem>, title: String, count: Int, overlayIcon: androidx.compose.ui.graphics.vector.ImageVector?, onLongPress: (() -> Unit)? = null, onClick: () -> Unit) {
    val palette = LocalIosPalette.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(18.dp))
            .then(if (onLongPress != null) Modifier.combinedLongClick(onLongPress) { onClick() } else Modifier.clickable { onClick() })
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(58.dp).clip(RoundedCornerShape(12.dp)).background(palette.surfaceElevated)) {
            if (covers.size >= 4) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.weight(1f)) { Box(Modifier.weight(1f).fillMaxHeight()) { MediaThumb(covers[0], Modifier.fillMaxSize(), 160) }; Box(Modifier.weight(1f).fillMaxHeight()) { MediaThumb(covers[1], Modifier.fillMaxSize(), 160) } }
                    Row(Modifier.weight(1f)) { Box(Modifier.weight(1f).fillMaxHeight()) { MediaThumb(covers[2], Modifier.fillMaxSize(), 160) }; Box(Modifier.weight(1f).fillMaxHeight()) { MediaThumb(covers[3], Modifier.fillMaxSize(), 160) } }
                }
            } else if (covers.isNotEmpty()) {
                MediaThumb(covers.first(), Modifier.fillMaxSize(), 200)
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(overlayIcon ?: Icons.Filled.Photo, contentDescription = null, tint = palette.textSecondary)
                }
            }
            if (overlayIcon != null && covers.isNotEmpty()) {
                Box(Modifier.align(Alignment.BottomEnd).padding(4.dp).size(20.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                    Icon(overlayIcon, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$count", color = palette.textSecondary, fontSize = 13.sp)
        }
        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = palette.textSecondary)
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedLongClick(onLong: () -> Unit, interaction: MutableInteractionSource = MutableInteractionSource(), onClick: () -> Unit): Modifier =
    this.combinedClickable(interactionSource = interaction, indication = null, onClick = onClick, onLongClick = onLong)

data class AlbumTileData(
    val title: String,
    val items: List<MediaItem>,
    val icon: androidx.compose.ui.graphics.vector.ImageVector?,
    val onLong: (() -> Unit)? = null,
    val onClick: () -> Unit
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumGridTile(tile: AlbumTileData, modifier: Modifier = Modifier) {
    val palette = LocalIosPalette.current
    val covers = tile.items.take(4)
    val albumInteraction = remember { MutableInteractionSource() }
    val albumPressed by albumInteraction.collectIsPressedAsState()
    Column(
        modifier.padding(horizontal = 5.dp, vertical = 5.dp)
            .graphicsLayer {
                val s = if (albumPressed) 0.97f else 1f
                scaleX = s; scaleY = s
            }
            .then(
                if (tile.onLong != null) Modifier.combinedLongClick(tile.onLong, interaction = albumInteraction) { tile.onClick() }
                else Modifier.clickable(interactionSource = albumInteraction, indication = null) { tile.onClick() }
            )
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(palette.surfaceElevated)) {
            if (covers.size >= 4) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.weight(1f)) {
                        Box(Modifier.weight(1f).fillMaxHeight()) { MediaThumb(covers[0], Modifier.fillMaxSize(), 160) }
                        Box(Modifier.weight(1f).fillMaxHeight()) { MediaThumb(covers[1], Modifier.fillMaxSize(), 160) }
                    }
                    Row(Modifier.weight(1f)) {
                        Box(Modifier.weight(1f).fillMaxHeight()) { MediaThumb(covers[2], Modifier.fillMaxSize(), 160) }
                        Box(Modifier.weight(1f).fillMaxHeight()) { MediaThumb(covers[3], Modifier.fillMaxSize(), 160) }
                    }
                }
            } else if (covers.isNotEmpty()) {
                MediaThumb(covers.first(), Modifier.fillMaxSize(), 240)
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(tile.icon ?: Icons.Filled.Photo, contentDescription = null, tint = palette.blue, modifier = Modifier.size(30.dp))
                }
            }
            if (tile.icon != null && covers.isNotEmpty()) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(5.dp).size(21.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(tile.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(tile.title, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 2.dp))
        if (tile.title != "New Album") {
            Text("${tile.items.size}", color = palette.textSecondary, fontSize = 11.sp, modifier = Modifier.padding(start = 2.dp))
        }
    }
}

// --------------------------------------------------------------- Detail (album / type / person / place / memory)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(ctrl: GalleryController) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val title = ctrl.detailTitle; val subtitle = ctrl.detailSubtitle; val kind = ctrl.detailKind
    val scope = rememberCoroutineScope()
    val items = ctrl.detailItems
    var selectionMode by remember(kind, title) { mutableStateOf(false) }
    var selected by remember(kind, title) { mutableStateOf<Set<String>>(emptySet()) }
    var showMenu by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
    var previewItem by remember { mutableStateOf<MediaItem?>(null) }
    var previewShareItem by remember { mutableStateOf<MediaItem?>(null) }
    var previewAlbumItem by remember { mutableStateOf<MediaItem?>(null) }
    var showPreviewAlbumPicker by remember { mutableStateOf(false) }
    var showPreviewShared by remember { mutableStateOf(false) }
    var showShareAlbumPicker by remember { mutableStateOf(false) }
    var showCreateShared by remember { mutableStateOf(false) }
    var confirmEmptyTrash by remember { mutableStateOf(false) }
    var showMergePicker by remember { mutableStateOf(false) }
    var confirmRemovePerson by remember { mutableStateOf(false) }
    var renamePerson by remember { mutableStateOf(false) }
    var renameAlbum by remember { mutableStateOf(false) }
    val isAlbum = kind.startsWith("album:")
    val albumName = if (isAlbum) kind.removePrefix("album:") else null
    val isTrash = kind == "trash"
    val isHidden = kind == "hidden"
    val isPerson = kind == "person"
    val isAddToAlbum = kind.startsWith("addtoalbum:")
    val addAlbumName = if (isAddToAlbum) kind.removePrefix("addtoalbum:") else null
    val liveKeys = remember(items) { liveKeySet(items) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            LiquidGlassCircleButton(onClick = { ctrl.closeDetail() }) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = palette.textPrimary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.weight(1f))
            if (selectionMode) {
                Text(if (selected.isEmpty()) "Select Items" else "${selected.size} Selected", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            } else {
                LiquidGlassPillButton(onClick = { showMenu = true }) {
                    Icon(Icons.Filled.MoreHoriz, contentDescription = "More", tint = palette.blue, modifier = Modifier.size(20.dp))
                }
            }
        }
        Column(Modifier.padding(horizontal = 18.dp)) {
            Text(title, color = palette.textPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = palette.textSecondary, fontSize = 14.sp)
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isAddToAlbum) {
                LiquidGlassPillButton(onClick = {
                    ctrl.addKeysToAlbum(addAlbumName!!, selected.toList())
                    toast(ctx, "Added ${selected.size} to $addAlbumName"); ctrl.closeDetail()
                }, tintColor = palette.blue) {
                    Text("Add ${if (selected.isEmpty()) "" else selected.size} to Album", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            } else if (!selectionMode) {
                LiquidGlassPillButton(onClick = { selectionMode = true }) {
                    Text("Select", color = palette.blue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                if (items.isNotEmpty()) {
                    LiquidGlassPillButton(onClick = { ctrl.startSlideshow(items, title) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = palette.blue, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Play", color = palette.blue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    LiquidGlassPillButton(onClick = { ctrl.startSlideshow(items.shuffled(), "$title Shuffle") }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Shuffle, contentDescription = null, tint = palette.blue, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Shuffle", color = palette.blue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            } else {
                Text("Cancel", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { selectionMode = false; selected = emptySet() }.padding(6.dp))
                Text("All", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { selected = items.map { it.key }.toSet() }.padding(6.dp))
            }
            Spacer(Modifier.weight(1f))
            if (!isTrash && items.isNotEmpty() && !isAddToAlbum) {
                Text("${items.size} items", color = palette.textSecondary, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterVertically))
            }
        }
        Box(Modifier.weight(1f)) {
            if (kind == "peopleall") PeopleAllContent(ctrl)
            else if (kind == "vault") VaultContent(ctrl)
            else if (kind == "cleanup") CleanupContent(ctrl)
            else if (kind == "yearreview") YearReviewContent(ctrl, items)
            else if (kind == "insights") InsightsContent(ctrl)
            else if (kind == "similar") SimilarGroupsContent(ctrl)
            else if (kind == "duplicates") DuplicatesContent(ctrl)
            else if (kind == "media:Bursts") BurstGroupsContent(ctrl, items)
            else MediaGrid(
                items = items, columns = ctrl.gridCols, showHeaders = false,
                selectionMode = selectionMode, selected = selected, liveKeys = liveKeys,
                emptyContent = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        Icon(when (kind) { "trash" -> Icons.Filled.Delete; "hidden" -> Icons.Filled.VisibilityOff; else -> Icons.Filled.PhotoLibrary },
                            contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(52.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(when (kind) { "trash" -> "Recently Deleted is Empty"; "hidden" -> "No Hidden Photos"; else -> "No Photos" },
                            color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(when (kind) {
                            "trash" -> "Deleted photos appear here for 30 days before they're permanently removed."
                            "hidden" -> "Hide photos from the viewer ••• menu to see them here."
                            "addtoalbum:..." -> ""
                            else -> if (isAddToAlbum) "Select photos, then tap Add to Album." else "This collection is empty."
                        }, color = palette.textSecondary, fontSize = 14.sp)
                    }
                },
                onTap = { item ->
                    if (selectionMode) selected = selected.toggle(item.key)
                    else ctrl.openViewer(items, items.indexOfFirst { it.key == item.key }.coerceAtLeast(0), fromTrash = isTrash)
                },
                onHeroTap = { item, rect -> ctrl.heroKey = item.key; ctrl.heroRect = rect },
                onLongPress = { item -> previewItem = item }
            )
        }
        if (selectionMode && !isAddToAlbum) {
            SelectionActionBar(ctrl, items.filter { it.key in selected }, trashMode = isTrash) { selectionMode = false; selected = emptySet() }
            Spacer(Modifier.height(84.dp))
        }
    }

    if (showMenu) {
        AnchoredPopover(onDismiss = { showMenu = false }, topPadding = 78.dp, endPadding = 14.dp, startPadding = 14.dp, width = 292.dp) {
            Text(title, color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            if (isAlbum && albumName != null) {
                val album = ctrl.albums.firstOrNull { it.name == albumName }
                MenuRow(Icons.Filled.Edit, "Rename Album") { showMenu = false; renameAlbum = true }
                MenuRow(if (album?.shared == true) Icons.Filled.GroupOff else Icons.Filled.Group, if (album?.shared == true) "Stop Sharing" else "Share Album") {
                    ctrl.setAlbumShared(albumName, album?.shared != true); showMenu = false
                }
                if (album?.shared == true) MenuRow(Icons.Filled.Link, "Copy Sharing Link") {
                    PhotoActions.copyText(ctx, "https://ganesh.photos/shared/${albumName.lowercase().replace(' ', '-')}", "Sharing Link"); showMenu = false
                }
                MenuRow(Icons.Filled.Add, "Add Photos") { showMenu = false; ctrl.openDetail("Add to $albumName", "Select photos to add", ctrl.visibleItems(), "addtoalbum:$albumName") }
                MenuRow(Icons.Filled.Archive, "Export Album (ZIP)") {
                    showMenu = false
                    val alb = album
                    if (alb != null) scope.launch {
                        val f = withContext(Dispatchers.IO) { buildAlbumZipFile(ctx, ctrl, alb.name, ctrl.albumItems(alb)) }
                        if (f != null) shareFileIntent(ctx, f, "application/zip", "Export Album") else toast(ctx, "Couldn't export this album")
                    }
                }
                MenuRow(Icons.Filled.Book, "Photo Book (PDF)") {
                    showMenu = false
                    val alb = album
                    if (alb != null) scope.launch {
                        val uri = withContext(Dispatchers.IO) { generatePhotoBookPdf(ctx, alb.name, ctrl.albumItems(alb)) }
                        if (uri != null) { toast(ctx, "Photo book saved to Documents"); sharePdfUri(ctx, uri) } else toast(ctx, "Couldn't create the photo book")
                    }
                }
                MenuRow(Icons.Filled.Delete, "Delete Album", destructive = true) { ctrl.deleteAlbum(albumName); showMenu = false; ctrl.closeDetail() }
            }
            val pinKey: String? = when {
                isAlbum && albumName != null -> "album:$albumName"
                isPerson && ctrl.detailPersonId != null -> "person:${ctrl.detailPersonId}"
                kind == "place" -> "place:$title"
                kind == "folder" -> "folder:$title"
                kind == "featured" -> "featured"
                kind == "favorites" -> "fav"
                else -> null
            }
            if (pinKey != null) {
                val pinned = pinKey in ctrl.pinnedKeys
                MenuRow(Icons.Filled.PushPin, if (pinned) "Unpin from Pinned" else "Pin to Pinned") {
                    ctrl.togglePin(pinKey); showMenu = false
                }
            }
            if (isPerson) {
                MenuRow(Icons.Filled.Edit, "Name This Person") { showMenu = false; renamePerson = true }
                val personObj = ctrl.people.firstOrNull { it.id == ctrl.detailPersonId }
                if (personObj != null) {
                    val fav = personObj.id in ctrl.personFavIds
                    MenuRow(if (fav) Icons.Filled.Star else Icons.Filled.StarBorder, if (fav) "Unfavorite Person" else "Favorite Person") {
                        ctrl.setPersonFavorite(personObj, !fav); showMenu = false
                    }
                }
                MenuRow(Icons.Filled.Group, "Merge With Another Person") { showMenu = false; showMergePicker = true }
                MenuRow(Icons.Filled.PersonOff, "Remove This Person", destructive = true) { showMenu = false; confirmRemovePerson = true }
            }
            if (kind == "memory" || kind == "trip" || kind == "featured") {
                MenuRow(Icons.Filled.Edit, "Edit Memory") {
                    showMenu = false
                    ctrl.memoryEditTitle = title; ctrl.memoryEditItems = items; ctrl.closeDetail()
                }
            }
            if (items.isNotEmpty()) {
                MenuRow(Icons.Filled.GridOn, "Create Collage") {
                    showMenu = false; ctrl.collageItems = items; ctrl.closeDetail()
                }
            }
            if (isTrash && items.isNotEmpty()) {
                MenuRow(Icons.Filled.DeleteForever, "Delete All Permanently", destructive = true) { showMenu = false; confirmEmptyTrash = true }
                MenuRow(Icons.Filled.Restore, "Recover All") {
                    ctrl.restoreFromTrash(items.map { it.key }); showMenu = false; ctrl.closeDetail()
                }
            }
            if (isHidden && items.isNotEmpty()) MenuRow(Icons.Filled.Visibility, "Unhide All") {
                ctrl.setHidden(items, false); showMenu = false; ctrl.closeDetail()
            }
            MenuRow(Icons.Filled.Slideshow, "Play Slideshow") { showMenu = false; ctrl.startSlideshow(items, title) }
            MenuRow(Icons.Filled.Shuffle, "Shuffle Play") { showMenu = false; ctrl.startSlideshow(items.shuffled(), "$title Shuffle") }
            MenuRow(Icons.Filled.Share, "Share…") { showMenu = false; showShare = true }
            Spacer(Modifier.height(10.dp))
            LiquidGlassPillButton(onClick = { showMenu = false }, modifier = Modifier.fillMaxWidth()) {
                Text("Cancel", color = palette.blue, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    previewItem?.let { item ->
        PhotoPreviewOverlay(
            item = item, isFav = ctrl.isFav(item),
            stars = ctrl.ratingOf(item).first, colorLabel = ctrl.ratingOf(item).second,
            onSetRating = { s, c -> ctrl.setRating(item, s, c) },
            onSetCover = if (ctrl.detailKind.startsWith("album:")) ({
                ctrl.setAlbumCover(ctrl.detailTitle, item.key)
                toast(ctx, "Cover updated for ${ctrl.detailTitle}")
                previewItem = null
            }) else null,
            companionItem = if (!item.isVideo) companionVideo(item, ctrl.allItems) else null,
            onDismiss = { previewItem = null },
            onShare = { previewItem = null; previewAlbumItem = item; previewShareItem = item },
            onFavoriteToggle = { ctrl.setFav(item, !ctrl.isFav(item)); previewItem = null },
            onDelete = { ctrl.moveToTrash(listOf(item)); previewItem = null },
            onSelect = { selectionMode = true; selected = setOf(item.key); previewItem = null },
            onInfo = { previewItem = null; ctrl.openViewer(items, items.indexOfFirst { it.key == item.key }.coerceAtLeast(0)) }
        )
    }
    previewShareItem?.let { item ->
        ShareSheet(ctrl, listOf(item),
            onDismiss = { previewShareItem = null },
            onAddToAlbum = { previewShareItem = null; showPreviewAlbumPicker = true },
            onAddSharedAlbum = { previewShareItem = null; showPreviewShared = true })
    }
    if (showPreviewAlbumPicker) {
        previewAlbumItem?.let { item -> AlbumPickerSheet(ctrl, listOf(item)) { showPreviewAlbumPicker = false } }
    }
    if (showPreviewShared) {
        previewAlbumItem?.let { item ->
            CreateAlbumDialog(onDismiss = { showPreviewShared = false },
                onCreate = { name ->
                    showPreviewShared = false
                    ctrl.createAlbum(name, listOf(item.key)); ctrl.setAlbumShared(name, true)
                    toast(ctx, "Added to shared album $name")
                })
        }
    }
    if (showShare) {
        ShareSheet(ctrl, items,
            onDismiss = { showShare = false },
            onAddToAlbum = { showShare = false; showShareAlbumPicker = true },
            onAddSharedAlbum = { showShare = false; showCreateShared = true })
    }
    if (showShareAlbumPicker) {
        AlbumPickerSheet(ctrl, items.filter { it.key in selected }.ifEmpty { items }) { showShareAlbumPicker = false }
    }
    if (showCreateShared) {
        CreateAlbumDialog(onDismiss = { showCreateShared = false },
            onCreate = { name ->
                showCreateShared = false
                ctrl.createAlbum(name, items.map { it.key }); ctrl.setAlbumShared(name, true)
                toast(ctx, "Added to shared album $name")
            })
    }
    if (showMergePicker) {
        GlassSheet(onDismiss = { showMergePicker = false }) {
            Text("Merge into…", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Photos of both people will be grouped together.", color = palette.textSecondary, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ctrl.people.filter { it.id != ctrl.detailPersonId }.forEach { person ->
                    MenuRow(Icons.Filled.Person, ctrl.personDisplayName(person), "${person.items.size} photos") {
                        ctrl.mergeCurrentPersonInto(person); showMergePicker = false
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
    if (confirmRemovePerson) {
        GlassConfirmDialog("Remove This Person?", "This person will disappear from People & Pets. Their photos stay in your library.",
            "Remove", destructive = true, onDismiss = { confirmRemovePerson = false },
            onConfirm = {
                confirmRemovePerson = false
                ctrl.removeCurrentPerson(); ctrl.closeDetail()
            })
    }
    if (confirmEmptyTrash) {
        GlassConfirmDialog("Delete All Permanently?", "${items.size} item(s) will be permanently deleted. This can't be undone.",
            "Delete All", destructive = true, onDismiss = { confirmEmptyTrash = false },
            onConfirm = { confirmEmptyTrash = false; ctrl.requestPermanentDelete?.invoke(items); ctrl.closeDetail() })
    }
    if (renamePerson) {
        var name by remember { mutableStateOf("") }
        GlassDialog(onDismiss = { renamePerson = false }) {
            Text("Name This Person", color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            GlassTextField(name, { name = it }, "Person's name", Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiquidGlassPillButton(onClick = { renamePerson = false }, modifier = Modifier.weight(1f)) { Text("Cancel", color = palette.blue, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                LiquidGlassPillButton(onClick = {
                    ctrl.nameCurrentDetailPerson(name.trim()); renamePerson = false; ctrl.closeDetail()
                }, modifier = Modifier.weight(1f), tintColor = if (name.isBlank()) null else palette.blue) {
                    Text("Save Name", color = if (name.isBlank()) palette.textSecondary else Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    if (renameAlbum && albumName != null) {
        CreateAlbumDialog(onDismiss = { renameAlbum = false }, initial = albumName, title = "Rename Album",
            onCreate = { name -> ctrl.renameAlbum(albumName, name); renameAlbum = false; ctrl.detailTitle = name; ctrl.detailKind = "album:$name" })
    }
}

@Composable
fun PeopleAllContent(ctrl: GalleryController) {
    val palette = LocalIosPalette.current
    if (ctrl.people.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Icon(Icons.Filled.Person, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(52.dp))
                Spacer(Modifier.height(12.dp))
                Text("No people found yet", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("Faces are detected on-device from your photos.", color = palette.textSecondary, fontSize = 14.sp)
            }
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        items(ctrl.people.chunked(4)) { rowPeople ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                rowPeople.forEach { person ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(78.dp).clip(RoundedCornerShape(14.dp))
                            .clickable { ctrl.openDetail(ctrl.personDisplayName(person), "${person.items.size} photos & videos", person.items, "person") }
                            .padding(vertical = 4.dp)
                    ) {
                        FaceCropThumb(person.cover, person.faceCx, person.faceCy, Modifier.size(70.dp))
                        Spacer(Modifier.height(6.dp))
                        Text(ctrl.personDisplayName(person), color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${person.items.size}", color = palette.textSecondary, fontSize = 12.sp)
                    }
                }
                repeat(4 - rowPeople.size) { Spacer(Modifier.width(78.dp)) }
            }
        }
    }
}

@Composable
fun VaultContent(ctrl: GalleryController) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val version = ctrl.vaultVersion
    val items = remember(version) { ctrl.vaultItems() }
    if (!ctrl.vaultUnlocked) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(52.dp))
                Spacer(Modifier.height(12.dp))
                Text("Vault Locked", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("Your encrypted photos are sealed with a device key. Unlock with your screen lock to view them.", color = palette.textSecondary, fontSize = 14.sp)
                Spacer(Modifier.height(16.dp))
                LiquidGlassPillButton(onClick = { ctrl.requestUnlock?.invoke() }, tintColor = palette.blue) {
                    Text("Unlock Vault", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        return
    }
    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Vault is empty", color = palette.textSecondary, fontSize = 15.sp)
        }
        return
    }
    MediaGrid(
        items = items, columns = ctrl.gridCols, showHeaders = false,
        onTap = { item -> ctrl.openViewer(items, items.indexOfFirst { it.key == item.key }.coerceAtLeast(0)) },
        onLongPress = { toast(ctx, "Open the photo to restore or delete it") }
    )
}

data class CleanupGroup(val title: String, val subtitle: String, val items: List<MediaItem>)

@Composable
fun CleanupContent(ctrl: GalleryController) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val visible = ctrl.visibleItems()
    val noLocItems = remember(visible) { visible.filter { it.lat == null && !it.isVideo && !it.isDemo && !it.isVault } }
    val groups by produceState<List<CleanupGroup>>(emptyList(), visible) {
        value = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val out = mutableListOf<CleanupGroup>()
            fun addGroup(title: String, items: List<MediaItem>) {
                if (items.isNotEmpty()) {
                    val size = items.sumOf { it.sizeBytes }
                    out += CleanupGroup(title, "${items.size} items • ${fmtBytes(size)}", items)
                }
            }
            addGroup("Old screenshots (30+ days)", visible.filter { it.isScreenshot && now - it.dateTakenMs > 30L * 86400000L })
            addGroup("All screenshots", visible.filter { it.isScreenshot })
            addGroup("Large videos (200 MB+)", visible.filter { it.isVideo && it.sizeBytes > 200L * 1024 * 1024 })
            addGroup("Burst extras (keep the largest)", DuplicateFinder.bursts(visible).flatMap { g ->
                val best = g.maxByOrNull { it.sizeBytes }!!
                g.filter { it.key != best.key }
            })
            val sampled = visible.filter { !it.isVideo && !it.isScreenshot && !it.isDemo }.take(80)
            if (sampled.size >= 20) {
                val lowest = sampled.map { it to DuplicateFinder.sharpness(ctx, it) }
                    .sortedBy { it.second }.take(15).map { it.first }
                addGroup("Lowest sharpness (review first)", lowest)
            }
            out
        }
    }
    if (groups.isEmpty() && noLocItems.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Icon(Icons.Filled.AutoFixHigh, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(52.dp))
                Spacer(Modifier.height(12.dp))
                Text("All clean", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("Analyzing your library… suggestions will appear here.", color = palette.textSecondary, fontSize = 14.sp)
            }
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (noLocItems.isNotEmpty()) {
            item {
                var busy by remember { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(palette.surfaceElevated).padding(16.dp)) {
                    Text("Missing location", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("${noLocItems.size} photo(s) have no GPS. Suggested locations come from the nearest dated geotagged photos (within 2 days).", color = palette.textSecondary, fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                    LiquidGlassPillButton(onClick = {
                        if (busy) return@LiquidGlassPillButton
                        busy = true
                        scope.launch {
                            val applied = withContext(Dispatchers.IO) {
                                val geos = ctrl.allItems.filter { it.lat != null && it.lon != null }.sortedBy { it.dateTakenMs }
                                var n = 0
                                for (target in noLocItems) {
                                    if (geos.isEmpty()) break
                                    val raw = geos.binarySearchBy(target.dateTakenMs) { it.dateTakenMs }
                                    val ins = if (raw >= 0) raw else -raw - 1
                                    val cand = listOfNotNull(geos.getOrNull(ins - 1), geos.getOrNull(ins), geos.getOrNull(ins - 2), geos.getOrNull(ins + 1))
                                        .filter { abs(it.dateTakenMs - target.dateTakenMs) <= 48L * 3600L * 1000L }
                                        .minByOrNull { abs(it.dateTakenMs - target.dateTakenMs) } ?: continue
                                    if (PhotoActions.applyGps(ctx, target, cand.lat!!, cand.lon!!)) n++
                                }
                                n
                            }
                            busy = false
                            withContext(Dispatchers.Main) {
                                toast(ctx, "Geotagged $applied photo(s)")
                                ctrl.reload(force = true)
                            }
                        }
                    }, tintColor = palette.blue) {
                        if (busy) androidx.compose.material3.CircularProgressIndicator(color = Color.White, modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                        else Text("Geotag by nearest neighbor", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        items(groups, key = { it.title }) { group ->
            var busy by remember(group.title) { mutableStateOf(false) }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(palette.surfaceElevated).padding(16.dp)
            ) {
                // cover strip
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.items.take(4).forEach { item ->
                        Box(Modifier.size(56.dp).clip(RoundedCornerShape(10.dp))) {
                            MediaThumb(item, Modifier.fillMaxSize(), requestPx = 160)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(group.title, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(group.subtitle, color = palette.textSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                LiquidGlassPillButton(
                    onClick = {
                        if (busy) return@LiquidGlassPillButton
                        busy = true
                        scope.launch {
                            ctrl.moveToTrash(group.items)
                            toast(ctx, "${group.items.size} item(s) moved to Recently Deleted")
                            busy = false
                        }
                    }, tintColor = palette.red
                ) {
                    if (busy) androidx.compose.material3.CircularProgressIndicator(color = Color.White, modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                    else Text("Move to Recently Deleted", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        item {
            Text("Moved items stay in Recently Deleted for 30 days — nothing is permanently deleted here.", color = palette.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
fun YearReviewContent(ctrl: GalleryController, items: List<MediaItem>) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No photos this year yet", color = palette.textSecondary, fontSize = 15.sp)
        }
        return
    }
    val year = yearOf(items.first().dateTakenMs)
    val stats = remember(items, ctrl.people, ctrl.geoLabels, ctrl.favVersion) {
        val cal = Calendar.getInstance()
        val months = IntArray(12)
        val days = mutableSetOf<String>()
        var videos = 0
        val buckets = mutableMapOf<String, Int>()
        val places = mutableMapOf<String, Int>()
        var favs = 0
        for (it in items) {
            cal.timeInMillis = it.dateTakenMs
            months[cal.get(Calendar.MONTH)]++
            days += fmtDateShort(it.dateTakenMs)
            if (it.isVideo) videos++
            buckets[it.bucket] = (buckets[it.bucket] ?: 0) + 1
            val pl = ctrl.placeLabelFor(it)
            if (pl.isNotBlank()) places[pl] = (places[pl] ?: 0) + 1
            if (ctrl.isFav(it)) favs++
        }
        val topPerson = ctrl.people.maxByOrNull { p -> p.items.count { yearOf(it.dateTakenMs) == year } }
        val topPersonCount = topPerson?.items?.count { yearOf(it.dateTakenMs) == year } ?: 0
        data class Stats(val months: IntArray, val days: Int, val videos: Int, val favs: Int, val topBucket: String, val topPlace: String, val topPerson: String, val topPersonCount: Int)
        Stats(
            months, days.size, videos, favs,
            buckets.maxByOrNull { it.value }?.key ?: "—",
            places.maxByOrNull { it.value }?.key ?: "—",
            if (topPersonCount > 0) ctrl.personDisplayName(topPerson!!) else "—",
            topPersonCount
        )
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(palette.surfaceElevated).padding(20.dp)) {
                Text("$year in Review", color = palette.textPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("${items.size} photos & videos • ${stats.days} days • ${stats.videos} videos • ${stats.favs} favorites", color = palette.textSecondary, fontSize = 14.sp)
                Spacer(Modifier.height(14.dp))
                LiquidGlassPillButton(onClick = { ctrl.startSlideshow(items, "$year in Review") }, tintColor = palette.blue) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Play the year", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(10.dp))
                LiquidGlassPillButton(onClick = {
                    scope.launch {
                        val uri = withContext(Dispatchers.IO) { generateCalendarPdf(ctx, year, items) }
                        if (uri != null) { toast(ctx, "Calendar saved to Documents/GaneshGallery"); sharePdfUri(ctx, uri) }
                        else toast(ctx, "Couldn't create the calendar")
                    }
                }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CalendarMonth, contentDescription = null, tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Make Calendar PDF", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(palette.surfaceElevated).padding(16.dp)) {
                Text("Photos by month", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Canvas(Modifier.fillMaxWidth().height(110.dp)) {
                    val maxV = (stats.months.maxOrNull() ?: 1).coerceAtLeast(1)
                    val bw = size.width / 12f
                    val labels = listOf("J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D")
                    for (i in 0..11) {
                        val v = stats.months[i]
                        val bh = (v.toFloat() / maxV) * (size.height - 18f)
                        drawRect(
                            color = if (v > 0) palette.blue else palette.separator,
                            topLeft = Offset(i * bw + bw * 0.2f, size.height - 14f - bh),
                            size = androidx.compose.ui.geometry.Size(bw * 0.6f, maxOf(bh, 2f))
                        )
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec").forEach { m ->
                        Text(m, color = palette.textSecondary, fontSize = 9.sp, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(palette.surfaceElevated).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DetailRow("Top place", stats.topPlace)
                DetailRow("Top person", if (stats.topPersonCount > 0) "${stats.topPerson} (${stats.topPersonCount})" else stats.topPerson)
                DetailRow("Top album", stats.topBucket)
                DetailRow("Active days", "${stats.days}")
                DetailRow("Videos", "${stats.videos}")
            }
        }
        item {
            Text("Highlights", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        items(items.take(24).chunked(4)) { rowItems ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rowItems.forEach { item ->
                    Box(
                        Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                            .clickable { ctrl.openViewer(items, items.indexOfFirst { it.key == item.key }.coerceAtLeast(0)) }
                    ) { MediaThumb(item, Modifier.fillMaxSize(), requestPx = 200) }
                }
                repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun InsightsContent(ctrl: GalleryController) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    data class InsightsData(
        val totalPhotos: Int, val totalVideos: Int, val totalBytes: Long,
        val reclaimDup: Long, val shotBytes: Long, val trashBytes: Long,
        val years: List<Pair<Int, Int>>, val buckets: List<Triple<String, Int, Long>>,
        val cameras: List<Pair<String, Int>>
    )
    LaunchedEffect(Unit) { ctrl.ensureDuplicates() }
    val data by produceState<InsightsData?>(null, ctrl.allItems, ctrl.duplicateGroups) {
        value = withContext(Dispatchers.IO) {
            try {
                val all = ctrl.allItems.filter { !it.isDemo }
                val photos = all.filter { !it.isVideo }
                val dupGroups = if (ctrl.duplicateGroups.isNotEmpty()) ctrl.duplicateGroups
                    else DuplicateFinder.find(ctx, photos.take(400))
                val dupBytes = dupGroups.sumOf { g ->
                    val best = DuplicateFinder.pickBest(ctx, g) { ctrl.isFav(it) }
                    g.filter { it.key != best.key }.sumOf { it.sizeBytes }
                }
                val years = all.groupBy { yearOf(it.dateTakenMs) }.entries
                    .sortedBy { it.key }.takeLast(8).map { it.key to it.value.size }
                val buckets = all.groupBy { it.bucket }.entries
                    .map { (name, lst) -> Triple(name, lst.size, lst.sumOf { it.sizeBytes }) }
                    .sortedByDescending { it.second }.take(8)
                val cameras = photos.take(180).mapNotNull { item ->
                    val ex = PhotoRepository.exifInfo(ctx, item)
                    val model = listOf(ex.make, ex.model).filter { it.isNotBlank() }.joinToString(" ").trim()
                    if (model.isBlank()) null else model
                }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(6).map { it.key to it.value }
                InsightsData(
                    totalPhotos = photos.size, totalVideos = all.size - photos.size,
                    totalBytes = all.sumOf { it.sizeBytes },
                    reclaimDup = dupBytes,
                    shotBytes = all.filter { it.isScreenshot }.sumOf { it.sizeBytes },
                    trashBytes = ctrl.trashItems().sumOf { it.sizeBytes },
                    years = years, buckets = buckets, cameras = cameras
                )
            } catch (_: Exception) { null }
        }
    }
    val d = data
    if (d == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.CircularProgressIndicator(color = palette.blue)
                Spacer(Modifier.height(12.dp))
                Text("Analyzing your library…", color = palette.textSecondary, fontSize = 15.sp)
            }
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(palette.surfaceElevated).padding(20.dp)) {
                Text("Library Insights", color = palette.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("${d.totalPhotos} photos • ${d.totalVideos} videos • ${fmtBytes(d.totalBytes)}", color = palette.textSecondary, fontSize = 14.sp)
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(palette.surfaceElevated).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Reclaimable space", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                DetailRow("Duplicates", fmtBytes(d.reclaimDup))
                DetailRow("Screenshots", fmtBytes(d.shotBytes))
                DetailRow("Recently Deleted", fmtBytes(d.trashBytes))
                DetailRow("Total", fmtBytes(d.reclaimDup + d.shotBytes + d.trashBytes))
            }
        }
        if (d.years.isNotEmpty()) {
            item {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(palette.surfaceElevated).padding(16.dp)) {
                    Text("Photos by year", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    Canvas(Modifier.fillMaxWidth().height(110.dp)) {
                        val maxV = (d.years.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
                        val bw = size.width / d.years.size.coerceAtLeast(1)
                        d.years.forEachIndexed { i, (_, count) ->
                            val bh = (count.toFloat() / maxV) * (size.height - 16f)
                            drawRect(
                                color = palette.blue,
                                topLeft = Offset(i * bw + bw * 0.15f, size.height - 14f - bh),
                                size = androidx.compose.ui.geometry.Size(bw * 0.7f, maxOf(bh, 2f))
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        d.years.forEach { (y, _) ->
                            Text("$y", color = palette.textSecondary, fontSize = 9.sp, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(palette.surfaceElevated).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Top albums & folders", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                d.buckets.forEach { (name, count, bytes) ->
                    DetailRow(name, "$count • ${fmtBytes(bytes)}")
                }
                if (d.cameras.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("Top cameras", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    d.cameras.forEach { (name, count) -> DetailRow(name, "$count") }
                }
            }
        }
    }
}

@Composable
fun SimilarGroupsContent(ctrl: GalleryController) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var groups by remember { mutableStateOf<List<List<MediaItem>>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(ctrl.allItems) {
        loading = true
        groups = withContext(Dispatchers.IO) {
            try {
                val cands = ctrl.visibleItems().filter { !it.isVideo && !it.isDemo && !it.isVault }.take(400)
                val feats = cands.mapNotNull { item ->
                    val h = DuplicateFinder.aHash(ctx, item) ?: return@mapNotNull null
                    val ch = VisualSimilarity.colorHist(ctx, item) ?: return@mapNotNull null
                    Triple(item, h, ch)
                }
                val assigned = mutableSetOf<String>()
                val out = mutableListOf<List<MediaItem>>()
                for ((item, hash, hist) in feats) {
                    if (item.key in assigned) continue
                    val group = feats.filter { (other, oh, ohist) ->
                        other.key == item.key ||
                            (other.key !in assigned &&
                                java.lang.Long.bitCount(hash xor oh) <= 12 &&
                                VisualSimilarity.intersection(hist, ohist) >= 0.82f)
                    }
                    if (group.size >= 2) {
                        group.forEach { assigned += it.first.key }
                        out += group.map { it.first }.take(12)
                    }
                }
                out.sortedByDescending { it.size }.take(12)
            } catch (_: Exception) { emptyList() }
        }
        loading = false
    }
    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.CircularProgressIndicator(color = palette.blue)
                Spacer(Modifier.height(12.dp))
                Text("Grouping similar photos…", color = palette.textSecondary, fontSize = 15.sp)
            }
        }
        return
    }
    if (groups.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Icon(Icons.Filled.CopyAll, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(52.dp))
                Spacer(Modifier.height(12.dp))
                Text("No similar groups found", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("Near-identical shots (same scene, slightly different) will appear here.", color = palette.textSecondary, fontSize = 14.sp)
            }
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(groups, key = { group -> group.firstOrNull()?.key ?: "sim_${group.hashCode()}" }) { group ->
            var merging by remember(group) { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(palette.surfaceElevated).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${group.size} similar", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(fmtDateTimeShort(group.first().dateTakenMs), color = palette.textSecondary, fontSize = 12.sp)
                    }
                    LiquidGlassPillButton(onClick = {
                        if (merging) return@LiquidGlassPillButton
                        merging = true
                        scope.launch {
                            val best = withContext(Dispatchers.IO) { DuplicateFinder.pickBest(ctx, group) { ctrl.isFav(it) } }
                            val others = group.filter { it.key != best.key }
                            withContext(Dispatchers.Main) {
                                ctrl.moveToTrash(others)
                                groups = groups.filter { it != group }
                                toast(ctx, "Kept the best copy — others moved to Recently Deleted")
                            }
                        }
                    }, tintColor = palette.blue, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                        if (merging) androidx.compose.material3.CircularProgressIndicator(color = Color.White, modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                        else Text("Keep Best", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(10.dp))
                group.chunked(3).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth()) {
                        rowItems.forEach { item ->
                            Box(
                                Modifier.weight(1f).aspectRatio(1f).padding(2.dp).clip(RoundedCornerShape(10.dp))
                                    .clickable { ctrl.openViewer(group, group.indexOfFirst { it.key == item.key }.coerceAtLeast(0)) }
                            ) { MediaThumb(item, Modifier.fillMaxSize(), requestPx = 280) }
                        }
                        repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
fun DuplicatesContent(ctrl: GalleryController) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    if (ctrl.duplicatesState == "loading") {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.CircularProgressIndicator(color = palette.blue)
                Spacer(Modifier.height(12.dp))
                Text("Finding duplicates…", color = palette.textSecondary, fontSize = 15.sp)
            }
        }
        return
    }
    if (ctrl.duplicateGroups.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(52.dp))
                Spacer(Modifier.height(12.dp))
                Text("No Duplicates Found", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("Your library has no visually identical photos.", color = palette.textSecondary, fontSize = 14.sp)
            }
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(ctrl.duplicateGroups, key = { group -> group.firstOrNull()?.key ?: "dup_${group.hashCode()}" }) { group ->
            var merging by remember(group) { mutableStateOf(false) }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(palette.surfaceElevated).padding(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${group.size} copies", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(fmtDateTimeShort(group.first().dateTakenMs), color = palette.textSecondary, fontSize = 12.sp)
                    }
                    LiquidGlassPillButton(onClick = {
                        if (merging) return@LiquidGlassPillButton
                        merging = true
                        scope.launch {
                            val best = withContext(Dispatchers.IO) { DuplicateFinder.pickBest(ctx, group) { ctrl.isFav(it) } }
                            val others = group.filter { it.key != best.key }
                            withContext(Dispatchers.Main) {
                                ctrl.moveToTrash(others)
                                ctrl.duplicateGroups = ctrl.duplicateGroups.filter { it != group }
                                toast(ctx, "Kept the best copy — others moved to Recently Deleted")
                            }
                        }
                    }, tintColor = palette.blue, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                        if (merging) androidx.compose.material3.CircularProgressIndicator(color = Color.White, modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                        else Text("Merge", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(10.dp))
                group.chunked(3).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth()) {
                        rowItems.forEach { item ->
                            Box(
                                Modifier.weight(1f).aspectRatio(1f).padding(2.dp).clip(RoundedCornerShape(10.dp))
                                    .clickable { ctrl.openViewer(group, group.indexOfFirst { it.key == item.key }.coerceAtLeast(0)) }
                            ) { MediaThumb(item, Modifier.fillMaxSize(), requestPx = 280) }
                        }
                        repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
fun BurstGroupsContent(ctrl: GalleryController, items: List<MediaItem>) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val groups = remember(items) { DuplicateFinder.bursts(items) }
    if (groups.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No bursts found", color = palette.textSecondary, fontSize = 15.sp)
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(groups, key = { it.first().key }) { group ->
            var picking by remember(group) { mutableStateOf(false) }
            var stacking by remember(group) { mutableStateOf(false) }
            var gifBusy by remember(group) { mutableStateOf(false) }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(palette.surfaceElevated).padding(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Burst • ${group.size} shots", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(fmtDateTimeShort(group.first().dateTakenMs), color = palette.textSecondary, fontSize = 12.sp)
                    }
                    LiquidGlassPillButton(onClick = {
                        if (picking) return@LiquidGlassPillButton
                        picking = true
                        scope.launch {
                            val best = withContext(Dispatchers.IO) { DuplicateFinder.sharpest(ctx, group) }
                            withContext(Dispatchers.Main) {
                                ctrl.setFav(best, true)
                                toast(ctx, "Sharpest shot saved to Favorites")
                                picking = false
                                ctrl.openViewer(group, group.indexOfFirst { it.key == best.key }.coerceAtLeast(0))
                            }
                        }
                    }, tintColor = palette.blue, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Star, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (picking) "Picking…" else "Best Shot", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    LiquidGlassPillButton(onClick = {
                        if (stacking) return@LiquidGlassPillButton
                        stacking = true
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) {
                                val frames = group.take(12).mapNotNull { PhotoRepository.loadBitmap(ctx, it, 1200) }
                                val avg = averageBitmaps(frames)
                                if (avg != null) PhotoRepository.saveBitmapCopy(ctx, avg, group.first().baseName + "_stacked") else null
                            }
                            stacking = false
                            saveEditedCopyAndOpen(ctx, ctrl, saved) { }
                        }
                    }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                        Text(if (stacking) "Stacking…" else "Stack", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.width(8.dp))
                    LiquidGlassPillButton(onClick = {
                        if (gifBusy) return@LiquidGlassPillButton
                        gifBusy = true
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) {
                                val frames = group.take(12).mapNotNull { PhotoRepository.loadBitmap(ctx, it, 640) }
                                if (frames.size >= 2) GifEncoder.saveGif(ctx.applicationContext, frames, 6, group.first().baseName + "_burst") else null
                            }
                            gifBusy = false
                            saveEditedCopyAndOpen(ctx, ctrl, saved) { }
                        }
                    }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                        Text(if (gifBusy) "GIF…" else "GIF", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(10.dp))
                group.chunked(3).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth()) {
                        rowItems.forEach { item ->
                            Box(
                                Modifier.weight(1f).aspectRatio(1f).padding(2.dp).clip(RoundedCornerShape(10.dp))
                                    .clickable { ctrl.openViewer(group, group.indexOfFirst { it.key == item.key }.coerceAtLeast(0)) }
                            ) { MediaThumb(item, Modifier.fillMaxSize(), requestPx = 280) }
                        }
                        repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

// --------------------------------------------------------------- Search

/**
 * Precomputed per-photo lowercase search text + live-key set, built once per
 * (items, people, maps) change on a background thread. The old path rebuilt a
 * haystack string per photo per token per keystroke (fresh SimpleDateFormat +
 * SharedPreferences read + lowercase copies every time) — typing lagged badly
 * on multi-thousand-photo libraries. Filtering against this index is just
 * contains() over ready strings.
 */
fun buildSearchIndex(items: List<MediaItem>, ctrl: GalleryController): Pair<Map<String, String>, Set<String>> {
    val peopleByKey: Map<String, String> = ctrl.people.flatMap { person ->
        person.items.map { it.key to ctrl.personDisplayName(person).lowercase() }
    }.groupBy({ it.first }, { it.second }).mapValues { (_, v) -> v.joinToString(" ") }
    val yearFmt = SimpleDateFormat("yyyy", Locale.US)
    val index = HashMap<String, String>(items.size)
    for (item in items) {
        index[item.key] = buildString {
            append(item.displayName.lowercase()); append(' ')
            append(item.bucket.lowercase()); append(' ')
            append(monthLabel(item.dateTakenMs).lowercase()); append(' ')
            append(dayLabel(item.dateTakenMs).lowercase()); append(' ')
            append(yearFmt.format(Date(item.dateTakenMs))); append(' ')
            append(GalleryStore.caption(ctrl.appCtx, item.key).lowercase()); append(' ')
            append(ctrl.placeLabelFor(item).lowercase()); append(' ')
            append(ctrl.ocrMap[item.key]?.lowercase() ?: ""); append(' ')
            append(ctrl.labelMap[item.key]?.replace("|", " ") ?: ""); append(' ')
            append(peopleByKey[item.key] ?: "")
        }
    }
    return index to liveKeySet(items)
}

fun searchItems(items: List<MediaItem>, query: String, ctrl: GalleryController, index: Map<String, String>, liveKeys: Set<String>): List<MediaItem> {
    val q = query.trim().lowercase()
    if (q.isBlank()) return items
    // Ask Photos style: drop filler words so "find photos of my dog at the beach" -> dog, beach
    val stopwords = setOf("find", "show", "me", "photos", "photo", "pictures", "picture", "images", "image", "of", "my", "the", "a", "an", "in", "at", "on", "from", "with", "taken", "during", "containing", "around", "some")
    val rawTokens = q.split(Regex("\\s+")).filter { it.isNotBlank() }
    val tokens = rawTokens.filter { it !in stopwords }.ifEmpty { rawTokens }
    return items.filter { item ->
        tokens.all { token ->
            when (token) {
                "favorite", "favorites", "favourite", "favourites", "starred" -> ctrl.isFav(item)
                "video", "videos", "movie", "movies" -> item.isVideo
                "photo", "photos", "picture", "pictures", "image", "images" -> !item.isVideo
                "live" -> item.key in liveKeys
                "screenshot", "screenshots" -> item.isScreenshot
                "selfie", "selfies" -> item.isSelfie
                "portrait", "portraits" -> item.isPortraitOrientation
                "panorama", "panoramas", "pano" -> item.isPanorama
                "burst", "bursts" -> item.isBurstCandidate
                "recording", "recordings", "screen" -> item.isScreenRecording || item.isScreenshot
                else -> {
                    val hay = index[item.key]
                    if (hay != null) hay.contains(token)
                    else item.displayName.lowercase().contains(token) || item.bucket.lowercase().contains(token)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(ctrl: GalleryController) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var previewItem by remember { mutableStateOf<MediaItem?>(null) }
    var previewShareItem by remember { mutableStateOf<MediaItem?>(null) }
    var previewAlbumItem by remember { mutableStateOf<MediaItem?>(null) }
    var showPreviewAlbumPicker by remember { mutableStateOf(false) }
    var showPreviewShared by remember { mutableStateOf(false) }
    val visible = ctrl.visibleItems()
    LaunchedEffect(Unit) { ctrl.ensurePeople(); ctrl.ensurePlaces(); ctrl.ensureAiIndex() }
    LaunchedEffect(query) {
        if (query.trim().length >= 3) {
            kotlinx.coroutines.delay(1400)
            GalleryStore.addRecentSearch(ctrl.appCtx, query.trim())
            ctrl.recentSearchVersion++
        }
    }
    // Search index built once per data change on IO (not per keystroke on main)
    var searchIndex by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var searchLiveKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(visible, ctrl.people, ctrl.ocrMap, ctrl.labelMap, ctrl.geoLabels) {
        val built = withContext(Dispatchers.IO) { buildSearchIndex(visible, ctrl) }
        searchIndex = built.first; searchLiveKeys = built.second
    }
    val results = remember(query, visible, ctrl.favVersion, searchIndex, searchLiveKeys) {
        if (query.isBlank()) visible else searchItems(visible, query, ctrl, searchIndex, searchLiveKeys)
    }
    val liveK = remember(results) { liveKeySet(results) }
    val searchTypeRows = remember(visible, ctrl.favVersion) { mediaTypeRows(ctrl, visible) }

    Column(Modifier.fillMaxSize()) {
        GlassSearchField(query, { query = it }, "Photos, People, Places…",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth())
        if (ctrl.aiIndexState == "loading") {
            Row(Modifier.padding(start = 20.dp, top = 2.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.CircularProgressIndicator(color = palette.blue, modifier = Modifier.size(13.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Indexing photos for smarter search…", color = palette.textSecondary, fontSize = 12.sp)
            }
        }
        if (query.isBlank()) {
            val recents = remember(ctrl.recentSearchVersion) { GalleryStore.recentSearches(ctrl.appCtx) }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
                item {
                    Text("Suggestions", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 18.dp, top = 8.dp, bottom = 8.dp))
                    val chips = remember(visible, ctrl.labelMap) { buildList {
                        add("Favorites"); add("Videos"); add("Live Photos"); add("Screenshots"); add("Selfies"); add("Portraits")
                        visible.map { yearOf(it.dateTakenMs).toString() }.distinct().take(4).forEach { add(it) }
                        visible.groupBy { it.bucket }.entries.sortedByDescending { it.value.size }.take(3).forEach { add(it.key) }
                        ctrl.labelMap.values.flatMap { it.split("|") }.filter { it.isNotBlank() }
                            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(3)
                            .forEach { add(it.key.replaceFirstChar { c -> c.uppercase() }) }
                        add(SimpleDateFormat("MMMM", Locale.getDefault()).format(Date()))
                        add("Camera")
                    }.distinct() }
                    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        chips.forEach { chip ->
                            Box(Modifier.clip(RoundedCornerShape(50)).liquidGlass(RoundedCornerShape(50), palette, elevated = true)
                                .clickable { query = chip }.padding(horizontal = 14.dp, vertical = 9.dp)) {
                                Text(chip, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
                if (recents.isNotEmpty()) {
                    item {
                        Text("Recent Searches", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 18.dp, top = 18.dp, bottom = 6.dp))
                    }
                    items(recents) { r ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp).clip(RoundedCornerShape(12.dp)).clickable { query = r }, verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Schedule, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(r, color = palette.textPrimary, fontSize = 16.sp, modifier = Modifier.weight(1f))
                            Icon(Icons.Filled.Close, contentDescription = "Remove", tint = palette.textSecondary, modifier = Modifier.size(18.dp)
                                .clip(CircleShape).clickable { GalleryStore.removeRecentSearch(ctrl.appCtx, r); ctrl.recentSearchVersion++ })
                        }
                    }
                }
                if (ctrl.people.isNotEmpty()) {
                    item {
                        Text("People & Pets", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 18.dp, top = 18.dp, bottom = 8.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(ctrl.people.take(10), key = { it.id }) { p ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(76.dp)
                                    .clickable { ctrl.openDetail(ctrl.personDisplayName(p), "${p.items.size} photos", p.items, "person") }) {
                                    FaceCropThumb(p.cover, p.faceCx, p.faceCy, Modifier.size(68.dp))
                                    Spacer(Modifier.height(6.dp))
                                    Text(ctrl.personDisplayName(p), color = palette.textPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                item {
                    Text("Media Types", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 18.dp, top = 18.dp, bottom = 6.dp))
                }
                items(searchTypeRows) { row ->
                    MediaTypeRow(row.title, row.icon, row.items) { query = row.title.lowercase().removeSuffix("s") }
                }
                item { Spacer(Modifier.height(30.dp)) }
            }
        } else {
            Row(Modifier.padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${results.size} Results for “${query.trim()}”", color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (results.isNotEmpty()) Text("Shuffle", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { ctrl.startSlideshow(results.shuffled(), "Search: ${query.trim()}") }.padding(6.dp))
            }
            MediaGrid(
                items = results, columns = ctrl.gridCols, showHeaders = false, liveKeys = liveK,
                modifier = Modifier.weight(1f),
                emptyContent = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        Icon(Icons.Filled.Search, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(12.dp))
                        Text("No Results", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text("Try a different search — names, albums, months, years, or words like “Videos” and “Favorites”.",
                            color = palette.textSecondary, fontSize = 14.sp)
                    }
                },
                onTap = { item -> ctrl.openViewer(results, results.indexOfFirst { it.key == item.key }.coerceAtLeast(0)) },
                onHeroTap = { item, rect -> ctrl.heroKey = item.key; ctrl.heroRect = rect },
                onLongPress = { item -> previewItem = item }
            )
        }
    }

    previewItem?.let { item ->
        PhotoPreviewOverlay(
            item = item, isFav = ctrl.isFav(item),
            stars = ctrl.ratingOf(item).first, colorLabel = ctrl.ratingOf(item).second,
            onSetRating = { s, c -> ctrl.setRating(item, s, c) },
            onSetCover = if (ctrl.detailKind.startsWith("album:")) ({
                ctrl.setAlbumCover(ctrl.detailTitle, item.key)
                toast(ctx, "Cover updated for ${ctrl.detailTitle}")
                previewItem = null
            }) else null,
            companionItem = if (!item.isVideo) companionVideo(item, ctrl.allItems) else null,
            onDismiss = { previewItem = null },
            onShare = { previewItem = null; previewAlbumItem = item; previewShareItem = item },
            onFavoriteToggle = { ctrl.setFav(item, !ctrl.isFav(item)); previewItem = null },
            onDelete = { ctrl.moveToTrash(listOf(item)); previewItem = null },
            onSelect = null,
            onInfo = { previewItem = null; ctrl.openViewer(results, results.indexOfFirst { it.key == item.key }.coerceAtLeast(0)) }
        )
    }
    previewShareItem?.let { item ->
        ShareSheet(ctrl, listOf(item),
            onDismiss = { previewShareItem = null },
            onAddToAlbum = { previewShareItem = null; showPreviewAlbumPicker = true },
            onAddSharedAlbum = { previewShareItem = null; showPreviewShared = true })
    }
    if (showPreviewAlbumPicker) {
        previewAlbumItem?.let { item -> AlbumPickerSheet(ctrl, listOf(item)) { showPreviewAlbumPicker = false } }
    }
    if (showPreviewShared) {
        previewAlbumItem?.let { item ->
            CreateAlbumDialog(onDismiss = { showPreviewShared = false },
                onCreate = { name ->
                    showPreviewShared = false
                    ctrl.createAlbum(name, listOf(item.key)); ctrl.setAlbumShared(name, true)
                    toast(ctx, "Added to shared album $name")
                })
        }
    }
}
