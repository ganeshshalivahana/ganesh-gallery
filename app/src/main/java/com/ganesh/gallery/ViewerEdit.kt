package com.ganesh.gallery

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.app.Presentation
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.Display
import android.widget.ImageView
import android.widget.VideoView
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix as ComposeColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.roundToInt

// ---------------------------------------------------------------- video player

@Composable
fun VideoPlayer(item: MediaItem, active: Boolean, modifier: Modifier = Modifier, onCompletion: (() -> Unit)? = null, showControls: Boolean = true, controlsBottomPadding: androidx.compose.ui.unit.Dp = 8.dp, loop: Boolean = false, bounce: Boolean = false, startMuted: Boolean = false) {
    val palette = LocalIosPalette.current
    var videoView by remember(item.key) { mutableStateOf<VideoView?>(null) }
    var player by remember(item.key) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(item.key) { mutableStateOf(false) }
    var positionMs by remember(item.key) { mutableIntStateOf(0) }
    var durationMs by remember(item.key) { mutableIntStateOf(0) }
    var muted by remember(item.key) { mutableStateOf(startMuted) }
    var prepared by remember(item.key) { mutableStateOf(false) }

    LaunchedEffect(active, prepared) {
        val vv = videoView
        if (vv != null && prepared) {
            if (active) { try { vv.start(); playing = true } catch (_: Exception) {} }
            else { try { if (vv.isPlaying) vv.pause() } catch (_: Exception) {}; playing = false }
        }
    }
    var bounceDir by remember(item.key) { mutableFloatStateOf(1f) }
    LaunchedEffect(playing, active, bounce) {
        if (bounce) {
            while (playing && active) {
                delay(120)
                val vv = videoView ?: continue
                val pos = try { vv.currentPosition } catch (_: Exception) { break }
                if (durationMs > 0) {
                    if (bounceDir > 0f && pos >= durationMs - 250) {
                        bounceDir = -1f
                        try { player?.playbackParams = android.media.PlaybackParams().setSpeed(-1f) }
                        catch (_: Exception) { vv.seekTo((durationMs - 300).coerceAtLeast(0)) }
                    } else if (bounceDir < 0f && pos <= 250) {
                        bounceDir = 1f
                        try { player?.playbackParams = android.media.PlaybackParams().setSpeed(1f) }
                        catch (_: Exception) { vv.seekTo(0) }
                    }
                }
            }
        } else {
            try { player?.playbackParams = android.media.PlaybackParams().setSpeed(1f) } catch (_: Exception) {}
        }
    }
    LaunchedEffect(playing, active) {
        while (playing && active) {
            delay(300)
            try {
                videoView?.let { positionMs = it.currentPosition; if (durationMs == 0) durationMs = it.duration.coerceAtLeast(0) }
            } catch (_: Exception) { break }
        }
    }

    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        // key(): AndroidView's factory only runs once per node, so without this a
        // reused call site (slideshow advancing to a video, pager page reuse after
        // the list shrinks) kept the first item's VideoView while the keyed state
        // above reset — videoView/prepared stayed unset and it spun forever.
        key(item.key, item.uri.toString()) {
        AndroidView(
            factory = { ctx ->
                VideoView(ctx).apply {
                    setOnPreparedListener { mp ->
                        player = mp; prepared = true
                        mp.isLooping = loop
                        mp.setVolume(if (startMuted) 0f else 1f, if (startMuted) 0f else 1f)
                        durationMs = mp.duration.coerceAtLeast(0)
                        setOnCompletionListener {
                            if (!bounce) { playing = false; positionMs = 0; onCompletion?.invoke() }
                        }
                    }
                    setVideoURI(item.uri)
                }.also { videoView = it }
            },
            modifier = Modifier.fillMaxSize()
        )
        }
        if (!prepared) {
            androidx.compose.material3.CircularProgressIndicator(color = Color.White, modifier = Modifier.size(36.dp))
        }
        if (showControls && prepared) {
            Box(
                Modifier.align(Alignment.Center).size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = if (playing) 0.22f else 0.45f))
                    .clickable {
                        val vv = videoView ?: return@clickable
                        if (vv.isPlaying) { vv.pause(); playing = false } else { vv.start(); playing = true }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = if (playing) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(34.dp))
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = controlsBottomPadding)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fmtDuration(positionMs.toLong()), color = Color.White, fontSize = 12.sp)
                    Slider(
                        value = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                        onValueChange = { frac ->
                            val target = (frac * durationMs).toInt()
                            videoView?.seekTo(target); positionMs = target
                        },
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.35f)),
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    )
                    Text(fmtDuration(durationMs.toLong()), color = Color.White, fontSize = 12.sp)
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        if (muted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp, contentDescription = "Mute", tint = Color.White,
                        modifier = Modifier.size(20.dp).clip(CircleShape).clickable {
                            muted = !muted; player?.setVolume(if (muted) 0f else 1f, if (muted) 0f else 1f)
                        }
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- viewer

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ViewerScreen(ctrl: GalleryController, sourceItems: List<MediaItem>) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var currentList by remember(sourceItems) { mutableStateOf(sourceItems) }
    var chrome by remember { mutableStateOf(true) }
    var showInfo by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showAlbumPicker by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
    var showCreateShared by remember { mutableStateOf(false) }
    val filmState = androidx.compose.foundation.lazy.rememberLazyListState()

    if (currentList.isEmpty()) {
        LaunchedEffect(Unit) { ctrl.closeViewer() }
        Box(Modifier.fillMaxSize().background(palette.background))
        return
    }
    val initialPage = remember { ctrl.viewerIndex.coerceIn(0, currentList.lastIndex) }
    val heroAnim = remember { Animatable(if (ctrl.heroKey != null && ctrl.heroRect != null) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (heroAnim.value < 1f) heroAnim.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow))
    }
    fun closeWithHero() {
        if (ctrl.heroKey != null && heroAnim.value > 0f) {
            scope.launch {
                heroAnim.animateTo(0f, tween(240))
                ctrl.closeViewer()
            }
        } else ctrl.closeViewer()
    }
    val startCloseReq = remember { ctrl.requestCloseViewer }
    LaunchedEffect(ctrl.requestCloseViewer) {
        if (ctrl.requestCloseViewer != startCloseReq) closeWithHero()
    }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { currentList.size })
    val currentIdx = pagerState.currentPage.coerceIn(0, currentList.lastIndex)
    val item = currentList[currentIdx]
    val isFav = ctrl.isFav(item)
    var dismissOffsetY by remember { mutableFloatStateOf(0f) }

    val filmDensity = androidx.compose.ui.platform.LocalDensity.current.density
    LaunchedEffect(pagerState.currentPage) {
        ctrl.viewerIndex = pagerState.currentPage
        if (currentList.size > 1) {
            val viewport = filmState.layoutInfo.viewportSize.width
            val itemPx = (50f * filmDensity).toInt()
            val centerOffset = (viewport / 2 - itemPx / 2)
            filmState.animateScrollToItem(pagerState.currentPage.coerceIn(0, currentList.lastIndex), scrollOffset = centerOffset)
        }
    }
    val badgeText = when {
        item.isVideo -> "VIDEO"
        item.isLiveCandidate -> "LIVE PHOTO"
        item.isScreenshot -> "SCREENSHOT"
        item.isPanorama -> "PANORAMA"
        item.isPortraitOrientation -> "PORTRAIT"
        else -> null
    }

    fun removeCurrent(restore: () -> Unit) {
        val idx = currentIdx
        val removed = currentList[idx]
        currentList = currentList.filterIndexed { i, _ -> i != idx }
        ctrl.showToast(if (ctrl.viewerFromTrash) "Deleted" else "Moved to Recently Deleted", "Undo") { restore() }
        scope.launch {
            if (currentList.isEmpty()) ctrl.closeViewer()
            else pagerState.scrollToPage(minOf(idx, currentList.lastIndex))
        }
        @Suppress("UNUSED_EXPRESSION") removed
    }

    val viewerHaze = remember { HazeState() }
    val viewerBlurR = if (isLowRamDevice(ctx)) 10.dp else 14.dp
    // frosted glass circle for the viewer chrome (image 1) — real backdrop blur
    @Composable fun ViewerGlassCircle(onClick: () -> Unit, size: Dp = 54.dp, content: @Composable BoxScope.() -> Unit) {
        Box(
            Modifier.size(size).shadow(8.dp, CircleShape).clip(CircleShape)
                .then(if (!pagerState.isScrollInProgress) Modifier.hazeEffect(viewerHaze) { this.blurRadius = viewerBlurR; this.backgroundColor = palette.surfaceElevated.copy(alpha = 0.88f); this.tints = listOf(dev.chrisbanes.haze.HazeTint(this.backgroundColor)) } else Modifier.background(palette.surfaceElevated.copy(alpha = 0.92f)))
                .border(1.dp, palette.glassBorderHighlight, CircleShape)
                .clickable { onClick() },
            contentAlignment = Alignment.Center, content = content
        )
    }

    Box(Modifier.fillMaxSize().background(palette.background).graphicsLayer { translationY = dismissOffsetY }) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize().hazeSource(viewerHaze),
            userScrollEnabled = true
        ) { page ->
            // list can shrink mid-layout (delete/undo) before the pager re-measures
            val pageItem = currentList.getOrNull(page)
            if (pageItem != null) Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val pageOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                    val af = kotlin.math.abs(pageOffset).coerceAtMost(1f)
                    scaleX = 1f - af * 0.07f
                    scaleY = 1f - af * 0.07f
                    alpha = 1f - af * 0.3f
                }
            ) {
            ZoomablePage(
                item = pageItem, ctrl = ctrl,
                isCurrent = page == pagerState.currentPage,
                heroProgress = heroAnim.value,
                heroRect = if (page == initialPage) ctrl.heroRect else null,
                onToggleChrome = { chrome = !chrome },
                onSwipeDismiss = { dy -> dismissOffsetY = dy },
                onDismiss = { ctrl.closeViewer() },
                onHorizontalSwipe = { dir ->
                    scope.launch {
                        val target = (currentIdx + dir).coerceIn(0, currentList.lastIndex)
                        if (target != currentIdx) pagerState.animateScrollToPage(target)
                    }
                }
            )
            }
        }

        if (chrome) {
            // ── top bar: back ‹ · date pill · •••  (image 1) ──
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ViewerGlassCircle(onClick = { closeWithHero() }, size = 44.dp) {
                    Icon(Icons.Filled.ChevronLeft, contentDescription = "Back", tint = palette.textPrimary, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.shadow(8.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50))
                        .then(if (!pagerState.isScrollInProgress) Modifier.hazeEffect(viewerHaze) { this.blurRadius = viewerBlurR; this.backgroundColor = palette.surfaceElevated.copy(alpha = 0.85f); this.tints = listOf(dev.chrisbanes.haze.HazeTint(this.backgroundColor)) } else Modifier.background(palette.surfaceElevated.copy(alpha = 0.92f)))
                        .border(1.dp, palette.glassBorderHighlight, RoundedCornerShape(50))
                        .padding(horizontal = 20.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(fmtDateShort(item.dateTakenMs), color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(fmtTime(item.dateTakenMs), color = palette.textSecondary, fontSize = 11.sp, maxLines = 1)
                    }
                }
                Spacer(Modifier.weight(1f))
                ViewerGlassCircle(onClick = { showMore = true }, size = 44.dp) {
                    Icon(Icons.Filled.MoreHoriz, contentDescription = "More", tint = palette.textPrimary, modifier = Modifier.size(21.dp))
                }
            }
            // ── media-type badge (left) · favorite star + dismiss chevron (right) ──
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 104.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (badgeText != null) {
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .border(1.2.dp, palette.textSecondary.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (item.isVideo) Icons.Filled.PlayArrow else Icons.Filled.Person,
                                contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(12.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(badgeText, color = palette.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                ViewerGlassCircle(onClick = {
                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    ctrl.setFav(item, !isFav)
                }, size = 38.dp) {
                    Icon(
                        if (isFav) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = "Favorite", tint = if (isFav) Color(0xFFFF9F0A) else palette.textPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                ViewerGlassCircle(onClick = { closeWithHero() }, size = 38.dp) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Back to library", tint = palette.textPrimary, modifier = Modifier.size(20.dp))
                }
            }
            // ── bottom: filmstrip + circle toolbar (image 1) ──
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)
            ) {
                if (currentList.size > 1) {
                    androidx.compose.foundation.lazy.LazyRow(
                        state = filmState,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        itemsIndexed(currentList, key = { _, it -> it.key }) { idx, thumb ->
                            val sel = idx == currentIdx
                            Box(
                                Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))
                                    .border(if (sel) 2.5.dp else 0.dp, Color(0xFF0A84FF), RoundedCornerShape(10.dp))
                                    .clickable { scope.launch { pagerState.animateScrollToPage(idx) } }
                            ) {
                                MediaThumb(thumb, Modifier.fillMaxSize(), requestPx = 160)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ViewerGlassCircle(onClick = { showShare = true }, size = 54.dp) {
                        Icon(Icons.Outlined.Share, contentDescription = "Share", tint = palette.textPrimary, modifier = Modifier.size(23.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    Row(
                        Modifier.shadow(8.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50))
                            .then(if (!pagerState.isScrollInProgress) Modifier.hazeEffect(viewerHaze) { this.blurRadius = viewerBlurR; this.backgroundColor = palette.surfaceElevated.copy(alpha = 0.88f); this.tints = listOf(dev.chrisbanes.haze.HazeTint(this.backgroundColor)) } else Modifier.background(palette.surfaceElevated.copy(alpha = 0.92f)))
                            .border(1.dp, palette.glassBorderHighlight, RoundedCornerShape(50))
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        @Composable fun ToolIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, onClick: () -> Unit) {
                            Box(
                                Modifier.clip(CircleShape).clickable { onClick() }.padding(horizontal = 14.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
                            }
                        }
                        if (ctrl.viewerFromTrash) {
                            ToolIcon(Icons.Filled.Restore, "Recover", palette.textPrimary) {
                                ctrl.restoreFromTrash(listOf(item.key))
                                currentList = currentList.filter { it.key != item.key }
                                ctrl.showToast("Recovered")
                                scope.launch { if (currentList.isEmpty()) ctrl.closeViewer() else pagerState.scrollToPage(minOf(currentIdx, currentList.lastIndex)) }
                            }
                            ToolIcon(Icons.Outlined.Info, "Info", palette.textPrimary) { showInfo = true }
                        } else {
                            var heartScale by remember(item.key) { mutableFloatStateOf(1f) }
                            Box(
                                Modifier.clip(CircleShape).clickable {
                                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                    ctrl.setFav(item, !isFav); heartScale = 1.3f
                                    scope.launch { delay(160); heartScale = 1f }
                                }.padding(horizontal = 14.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                    contentDescription = "Favorite",
                                    tint = if (isFav) Color(0xFFFF2D55) else palette.textPrimary,
                                    modifier = Modifier.size(24.dp).graphicsLayer { scaleX = heartScale; scaleY = heartScale }
                                )
                            }
                            ToolIcon(Icons.Outlined.Info, "Info", palette.textPrimary) { showInfo = true }
                            ToolIcon(Icons.Filled.Tune, "Edit", palette.textPrimary) {
                                if (item.isVault) toast(ctx, "Restore this photo from the Vault to edit it")
                                else if (item.isVideo) ctrl.videoEditItem = item
                                else ctrl.editingItem = item
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (ctrl.viewerFromTrash) {
                        ViewerGlassCircle(onClick = { confirmDelete = true }, size = 54.dp) {
                            Icon(Icons.Filled.DeleteForever, contentDescription = "Delete Permanently", tint = palette.red, modifier = Modifier.size(23.dp))
                        }
                    } else {
                        ViewerGlassCircle(onClick = { confirmDelete = true }, size = 54.dp) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete", tint = palette.textPrimary, modifier = Modifier.size(23.dp))
                        }
                    }
                }
            }
        }

        if (showInfo) {
            PhotoInfoSheet(ctrl, item, onDismiss = { showInfo = false },
                onAlbumPicker = { showAlbumPicker = true },
                onSlideshow = { showInfo = false; ctrl.startSlideshow(currentList, fmtDateShort(item.dateTakenMs)) })
        }
        if (showAlbumPicker) {
            AlbumPickerSheet(ctrl, listOf(item)) { showAlbumPicker = false }
        }
        if (showShare) {
            ShareSheet(ctrl, listOf(item),
                onDismiss = { showShare = false },
                onAddToAlbum = { showShare = false; showAlbumPicker = true },
                onAddSharedAlbum = { showShare = false; showCreateShared = true })
        }
        if (showCreateShared) {
            CreateAlbumDialog(onDismiss = { showCreateShared = false },
                onCreate = { name ->
                    showCreateShared = false
                    ctrl.createAlbum(name, listOf(item.key)); ctrl.setAlbumShared(name, true)
                    toast(ctx, "Added to shared album $name")
                })
        }
        if (showMore) {
            ViewerMoreSheet(ctrl, item, fromTrash = ctrl.viewerFromTrash,
                onDismiss = { showMore = false },
                onAlbumPicker = { showAlbumPicker = true },
                onShare = { showMore = false; showShare = true },
                onSlideshow = { showMore = false; ctrl.startSlideshow(currentList, fmtDateShort(item.dateTakenMs)) },
                onDelete = { showMore = false; confirmDelete = true },
                onHideToggle = {
                    showMore = false
                    if (ctrl.viewerFromTrash) return@ViewerMoreSheet
                    val wasHidden = item.key in ctrl.hidden
                    ctrl.setHidden(listOf(item), !wasHidden)
                    if (!wasHidden) {
                        val idx = currentIdx
                        currentList = currentList.filter { it.key != item.key }
                        ctrl.showToast("Photo hidden", "Undo") { ctrl.setHidden(listOf(item), false); ctrl.reload() }
                        scope.launch { if (currentList.isEmpty()) ctrl.closeViewer() else pagerState.scrollToPage(minOf(idx, currentList.lastIndex)) }
                    }
                })
        }
        if (confirmDelete) {
            GlassConfirmDialog(
                title = when {
                    item.isVault -> "Delete from Vault?"
                    ctrl.viewerFromTrash -> "Delete Permanently?"
                    else -> "Delete Photo?"
                },
                message = when {
                    item.isVault -> "This photo will be permanently deleted from your encrypted vault. This can't be undone."
                    ctrl.viewerFromTrash -> "This photo will be permanently deleted from your device. This can't be undone."
                    else -> "This photo will move to Recently Deleted for 30 days. You can recover it from the Recently Deleted album."
                },
                confirmLabel = "Delete", destructive = true,
                onDismiss = { confirmDelete = false },
                onConfirm = {
                    confirmDelete = false
                    if (item.isVault) {
                        val entry = Vault.entryForUri(ctx, item.uri)
                        val idx = currentIdx
                        currentList = currentList.filter { it.key != item.key }
                        scope.launch {
                            withContext(Dispatchers.IO) { entry?.let { Vault.deleteEntry(ctx, it) } }
                            ctrl.onVaultChanged()
                            if (currentList.isEmpty()) ctrl.closeViewer()
                            else pagerState.scrollToPage(minOf(idx, currentList.lastIndex))
                        }
                    } else if (ctrl.viewerFromTrash) {
                        ctrl.requestPermanentDelete?.invoke(listOf(item))
                        currentList = currentList.filter { it.key != item.key }
                        scope.launch { if (currentList.isEmpty()) ctrl.closeViewer() else pagerState.scrollToPage(minOf(currentIdx, currentList.lastIndex)) }
                    } else {
                        val toRestore = item
                        removeCurrent { ctrl.restoreFromTrash(listOf(toRestore.key)); ctrl.reload() }
                        ctrl.moveToTrash(listOf(item))
                    }
                }
            )
        }
    }
}

@Composable
fun ZoomablePage(
    item: MediaItem, ctrl: GalleryController, isCurrent: Boolean,
    onToggleChrome: () -> Unit, onSwipeDismiss: (Float) -> Unit, onDismiss: () -> Unit,
    onHorizontalSwipe: (Int) -> Unit = {},
    heroProgress: Float = 1f, heroRect: androidx.compose.ui.geometry.Rect? = null
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalIosPalette.current
    var bitmap by remember(item.key) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.key) {
        if (!item.isVideo) bitmap = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, item, 1600) }
    }
    // Ambient glow source: a tiny downscaled copy (bilinear upscale reads as blur)
    // instead of a live Modifier.blur pass on the full-size bitmap every frame.
    val ambientBmp by produceState<Bitmap?>(null, bitmap, isCurrent) {
        val b = bitmap
        if (b != null && isCurrent) {
            value = withContext(Dispatchers.IO) {
                try {
                    val aw = 48
                    val ah = (48f * b.height / b.width).toInt().coerceIn(8, 256)
                    Bitmap.createScaledBitmap(b, aw, ah, true)
                } catch (_: Exception) { null }
            }
        }
    }
    var scale by remember(item.key) { mutableFloatStateOf(1f) }
    var offsetX by remember(item.key) { mutableFloatStateOf(0f) }
    var offsetY by remember(item.key) { mutableFloatStateOf(0f) }
    var livePlaying by remember(item.key) { mutableStateOf(false) }
    var liveEffect by remember(item.key) { mutableStateOf("Normal") }
    var showLiveEffects by remember(item.key) { mutableStateOf(false) }
    var pageSize by remember(item.key) { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val companion = remember(item.key, ctrl.allItems) { if (item.isVideo) null else companionVideo(item, ctrl.allItems) }
    val isLive = companion != null || item.isLiveCandidate
    val longExpBmp by produceState<Bitmap?>(null, item.key, companion?.key, liveEffect) {
        if (liveEffect == "Long Exposure" && companion != null) {
            value = withContext(Dispatchers.IO) { compositeLongExposure(ctx, companion) }
        }
    }

    Box(
        Modifier.fillMaxSize().background(palette.background)
            .onSizeChanged { pageSize = it },
        contentAlignment = Alignment.Center
    ) {
        if (item.isVideo) {
            VideoPlayer(item, active = isCurrent, modifier = Modifier.fillMaxSize(), controlsBottomPadding = 140.dp)
        } else if (livePlaying && companion != null) {
            when (liveEffect) {
                "Long Exposure" -> {
                    val lb = longExpBmp
                    if (lb != null) Image(lb.asImageBitmap(), contentDescription = "Long exposure", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    else VideoPlayer(companion, active = true, modifier = Modifier.fillMaxSize(), showControls = false)
                }
                "Loop" -> VideoPlayer(companion, active = true, modifier = Modifier.fillMaxSize(), showControls = false, loop = true)
                "Bounce" -> VideoPlayer(companion, active = true, modifier = Modifier.fillMaxSize(), showControls = false, bounce = true)
                else -> VideoPlayer(companion, active = true, modifier = Modifier.fillMaxSize(), showControls = false)
            }
        } else {
            val bmp = bitmap
            // Ambient glow: a tiny downscaled copy of the photo fills the frame
            // behind the letterboxed image (upscale blur, no per-frame GPU blur).
            val ambient = ambientBmp
            if (ambient != null && isCurrent) {
                Image(
                    bitmap = ambient.asImageBitmap(), contentDescription = null,
                    modifier = Modifier.fillMaxSize()
                        .graphicsLayer { alpha = 0.55f; scaleX = 1.15f; scaleY = 1.15f },
                    contentScale = ContentScale.Crop
                )
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.38f)))
            }
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(item.key) {
                        // Unified gesture handling. Two-finger pinch zooms; a one-finger
                        // horizontal drag is deliberately NOT consumed at scale 1 so the
                        // HorizontalPager receives it and pages to the next/previous
                        // photo. (detectTransformGestures must not be used here: it
                        // consumes every drag past touch-slop, which blocked paging.)
                        val touchSlop = viewConfiguration.touchSlop
                        var isDown = false
                        var downPos = Offset.Zero
                        var downTimeMs = 0L
                        var lastPos = Offset.Zero
                        var dragMode = 0 // 0 undecided, 1 pan (zoomed), 2 vertical dismiss, 3 horizontal (pager)
                        var wasPinching = false
                        var pinchDist = 0f
                        var pinchCentroid = Offset.Zero
                        var pinchScale = 1f
                        var pinchStartX = 0f
                        var pinchStartY = 0f
                        var lastTapMs = 0L
                        var lastTapPos = Offset.Zero
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val changes = event.changes

                                if (changes.size >= 2) {
                                    val p1 = changes[0].position
                                    val p2 = changes[1].position
                                    val centroid = (p1 + p2) / 2f
                                    val dist = (p1 - p2).getDistance()
                                    if (!wasPinching) {
                                        wasPinching = true
                                        pinchDist = dist
                                        pinchCentroid = centroid
                                        pinchScale = scale
                                        pinchStartX = offsetX
                                        pinchStartY = offsetY
                                    } else if (pinchDist > 0f && dist > 0f) {
                                        val newScale = (pinchScale * dist / pinchDist).coerceIn(1f, 5f)
                                        scale = newScale
                                        offsetX = pinchStartX + (centroid.x - pinchCentroid.x)
                                        offsetY = pinchStartY + (centroid.y - pinchCentroid.y)
                                    }
                                    changes.forEach { it.consume() }
                                    continue
                                }
                                val change = changes.firstOrNull() ?: continue

                                if (wasPinching) {
                                    // one finger lifted after a pinch: re-anchor, no jump
                                    wasPinching = false
                                    pinchDist = 0f
                                    if (change.pressed) {
                                        downPos = change.position
                                        lastPos = change.position
                                        dragMode = if (scale > 1.05f) 1 else 0
                                    }
                                    continue
                                }

                                if (change.pressed && !isDown) {
                                    isDown = true
                                    downPos = change.position
                                    lastPos = change.position
                                    downTimeMs = change.uptimeMillis
                                    dragMode = 0
                                    val pressStart = downTimeMs
                                    scope.launch {
                                        delay(480)
                                        if (isDown && downTimeMs == pressStart && dragMode == 0 && isLive && companion != null) {
                                            livePlaying = true
                                        }
                                    }
                                    // do not consume the down: the pager needs it
                                } else if (change.pressed && isDown) {
                                    val delta = change.position - lastPos
                                    val total = change.position - downPos
                                    if (dragMode == 0 && total.getDistance() > touchSlop) {
                                        dragMode = when {
                                            scale > 1.05f -> 1
                                            abs(total.y) > abs(total.x) * 1.2f -> 2
                                            else -> 3
                                        }
                                    }
                                    when (dragMode) {
                                        1 -> {
                                            offsetX += delta.x
                                            offsetY += delta.y
                                            change.consume()
                                        }
                                        2 -> {
                                            offsetY += delta.y
                                            onSwipeDismiss(offsetY)
                                            change.consume()
                                        }
                                        else -> {
                                            // horizontal: leave unconsumed for the pager
                                        }
                                    }
                                    lastPos = change.position
                                } else if (!change.pressed && isDown) {
                                    isDown = false
                                    val wasLive = livePlaying
                                    livePlaying = false
                                    if (dragMode == 2) {
                                        if (abs(offsetY) > 160f) onDismiss()
                                        else scope.launch {
                                            val anim = Animatable(offsetY)
                                            anim.animateTo(0f, tween(200)) { offsetY = value }
                                            onSwipeDismiss(0f)
                                        }
                                    } else if (dragMode == 0 && !wasLive) {
                                        val now = change.uptimeMillis
                                        if (now - lastTapMs < 350 && (change.position - lastTapPos).getDistance() < 140f) {
                                            lastTapMs = 0L
                                            scope.launch {
                                                val anim = Animatable(scale)
                                                if (scale > 1.05f) {
                                                    anim.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow)) { scale = value }
                                                    offsetX = 0f; offsetY = 0f; onSwipeDismiss(0f)
                                                } else {
                                                    anim.animateTo(2.6f, spring(stiffness = Spring.StiffnessMediumLow)) { scale = value }
                                                }
                                            }
                                        } else {
                                            lastTapMs = now
                                            lastTapPos = change.position
                                            onToggleChrome()
                                        }
                                    }
                                    if (dragMode == 3) {
                                        // horizontal page swipe: pager handles the live drag,
                                        // this guarantees a deliberate swipe changes photo
                                        val totalX = change.position.x - downPos.x
                                        if (totalX < -80f) onHorizontalSwipe(1)
                                        else if (totalX > 80f) onHorizontalSwipe(-1)
                                    }
                                    if (dragMode == 1 && scale <= 1.01f) {
                                        offsetX = 0f; offsetY = 0f
                                    }
                                    dragMode = 0
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (bmp != null) {
                    // hero matched-zoom: interpolate from the tapped tile rect to the fitted image rect
                    var heroS = 1f; var heroTx = 0f; var heroTy = 0f
                    val hr = heroRect
                    if (hr != null && heroProgress < 1f && pageSize.width > 0 && pageSize.height > 0) {
                        val aspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                        val fw = minOf(pageSize.width.toFloat(), pageSize.height * aspect)
                        val hs = (hr.width / fw.coerceAtLeast(1f)).coerceIn(0.05f, 1f)
                        heroS = hs + (1f - hs) * heroProgress
                        heroTx = (hr.center.x - pageSize.width / 2f) * (1f - heroProgress)
                        heroTy = (hr.center.y - pageSize.height / 2f) * (1f - heroProgress)
                    }
                    Image(
                        bitmap = bmp.asImageBitmap(), contentDescription = item.displayName,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            scaleX = scale * heroS; scaleY = scale * heroS
                            translationX = offsetX + heroTx; translationY = offsetY + heroTy
                        },
                        contentScale = ContentScale.Fit
                    )
                } else {
                    androidx.compose.material3.CircularProgressIndicator(color = palette.blue, modifier = Modifier.size(34.dp))
                }
            }
            if (isLive) {
                Row(
                    Modifier.align(Alignment.TopCenter).padding(top = 132.dp).clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable { showLiveEffects = !showLiveEffects }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                    Text(if (livePlaying) "LIVE — playing" else "LIVE — press and hold", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                if (showLiveEffects) {
                    Row(
                        Modifier.align(Alignment.TopCenter).padding(top = 166.dp).clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.55f)).padding(5.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("Normal", "Loop", "Bounce", "Long Exposure").forEach { eff ->
                            val sel = liveEffect == eff
                            Box(
                                Modifier.clip(RoundedCornerShape(50))
                                    .background(if (sel) Color(0xFF007AFF) else Color.Transparent)
                                    .clickable { liveEffect = eff }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(eff, color = Color.White, fontSize = 11.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                            }
                        }
                    }
                }
            }
        }
        if (livePlaying) {
            Box(Modifier.fillMaxSize().clickable { livePlaying = false })
        }
    }
}

// ---------------------------------------------------------------- info sheet

@Composable
fun PhotoInfoSheet(ctrl: GalleryController, item: MediaItem, onDismiss: () -> Unit, onAlbumPicker: () -> Unit, onSlideshow: () -> Unit) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var savedCaption by remember(item.key) { mutableStateOf(GalleryStore.caption(ctx, item.key)) }
    var caption by remember(item.key) { mutableStateOf(savedCaption) }
    val exif by produceState<PhotoRepository.ExifInfo?>(null, item.key) {
        value = withContext(Dispatchers.IO) { PhotoRepository.exifInfo(ctx, item) }
    }
    var latLon by remember(item.key) { mutableStateOf(item.lat?.let { it to (item.lon ?: 0.0) }) }
    LaunchedEffect(item.key) {
        if (latLon == null) latLon = withContext(Dispatchers.IO) { PhotoRepository.exifLatLon(ctx, item) }
    }
    val isFav = ctrl.isFav(item)
    val isHidden = item.key in ctrl.hidden
    val lookUpLabels by produceState<List<String>>(emptyList(), item.key) {
        value = if (item.isVideo || item.isDemo) emptyList()
        else withContext(Dispatchers.IO) { AiVision.lookUp(ctx, item) }
    }
    val detectedObjects by produceState<List<AiVision.Detected>>(emptyList(), item.key) {
        value = if (item.isVideo || item.isDemo) emptyList()
        else withContext(Dispatchers.IO) { AiVision.detectObjects(ctx, item) }
    }
    val trashDaysLeft = ctrl.trash[item.key]?.let { deletedAt ->
        (30L - (System.currentTimeMillis() - deletedAt) / 86400000L).coerceAtLeast(0L)
    }

    GlassSheet(onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.size(66.dp).clip(RoundedCornerShape(14.dp))) { MediaThumb(item, Modifier.fillMaxSize(), 240) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(fmtDate(item.dateTakenMs), color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(fmtTime(item.dateTakenMs), color = palette.textSecondary, fontSize = 14.sp)
                    val locLine = latLon?.let { ctrl.placeLabelFor(item, it.first, it.second) }
                    if (!locLine.isNullOrBlank()) Text(locLine, color = palette.textSecondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.displayName, color = palette.textSecondary.copy(alpha = 0.8f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Caption", color = palette.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            GlassTextField(caption, { caption = it }, "Add a caption…", Modifier.fillMaxWidth(), singleLine = false)
            if (caption != savedCaption) {
                Spacer(Modifier.height(8.dp))
                LiquidGlassPillButton(onClick = {
                    GalleryStore.setCaption(ctx, item.key, caption); savedCaption = caption; toast(ctx, "Caption saved")
                }, tintColor = palette.blue) { Text("Save Caption", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            }
            Spacer(Modifier.height(16.dp))
            if (latLon != null) {
                val (la, lo) = latLon!!
                Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(20.dp)).background(palette.surfaceElevated).clickable { PhotoActions.openInMaps(ctx, la, lo) }) {
                    RealMapView(listOf(PlaceGroup("", la, lo, listOf(item))), Modifier.fillMaxSize(), interactive = false)
                    Row(Modifier.align(Alignment.BottomStart).padding(12.dp).clip(RoundedCornerShape(50)).background(palette.surfaceElevated.copy(alpha = 0.92f)).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.LocationOn, contentDescription = null, tint = palette.red, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(ctrl.placeLabelFor(item, la, lo).ifBlank { "%.4f, %.4f".format(la, lo) }, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            Text("Details", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            DetailRow("Date", fmtDateTime(item.dateTakenMs))
            if (item.width > 0) DetailRow("Dimensions", "${item.width} × ${item.height}")
            if (item.sizeBytes > 0) DetailRow("File Size", fmtBytes(item.sizeBytes))
            DetailRow("Album", item.bucket)
            DetailRow("File Name", item.displayName)
            if (item.isVideo) {
                DetailRow("Duration", fmtDuration(item.durationMs))
                exif?.videoRes?.takeIf { it.isNotBlank() }?.let { DetailRow("Resolution", it) }
                exif?.videoFps?.takeIf { it.isNotBlank() }?.let { DetailRow("Frame Rate", "$it fps") }
            }
            exif?.let { e ->
                val camera = listOf(e.make, e.model).filter { it.isNotBlank() }.joinToString(" ")
                if (camera.isNotBlank()) DetailRow("Camera", camera)
                if (e.lens.isNotBlank()) DetailRow("Lens", e.lens)
                val settings = listOf(e.exposure.takeIf { it.isNotBlank() }?.let { "${it}s" }, e.fNumber, e.focal, e.iso).filterNotNull().joinToString("  •  ")
                if (settings.isNotBlank()) DetailRow("Settings", settings)
                if (e.software.isNotBlank()) DetailRow("Software", e.software)
            }
            if (latLon != null) DetailRow("Location", "%.5f, %.5f".format(latLon!!.first, latLon!!.second))
            if (latLon == null && !item.isVideo && !item.isVault && !item.isDemo) {
                val suggestion by produceState<Pair<Double, Double>?>(null, item.key, ctrl.allItems) {
                    value = withContext(Dispatchers.IO) {
                        val geos = ctrl.allItems.filter { it.lat != null && it.lon != null }.sortedBy { it.dateTakenMs }
                        if (geos.isEmpty()) null else {
                            val raw = geos.binarySearchBy(item.dateTakenMs) { it.dateTakenMs }
                            val ins = if (raw >= 0) raw else -raw - 1
                            listOfNotNull(geos.getOrNull(ins - 1), geos.getOrNull(ins), geos.getOrNull(ins - 2), geos.getOrNull(ins + 1))
                                .filter { abs(it.dateTakenMs - item.dateTakenMs) <= 48L * 3600L * 1000L }
                                .minByOrNull { abs(it.dateTakenMs - item.dateTakenMs) }
                                ?.let { it.lat!! to it.lon!! }
                        }
                    }
                }
                val sg = suggestion
                if (sg != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Suggested location", color = palette.textSecondary, fontSize = 14.sp, modifier = Modifier.width(110.dp))
                        Text(
                            ctrl.placeLabelFor(item, sg.first, sg.second).ifBlank { "%.4f, %.4f".format(sg.first, sg.second) },
                            color = palette.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f)
                        )
                        Text(
                            "Apply", color = palette.blue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(CircleShape).clickable {
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) { PhotoActions.applyGps(ctx, item, sg.first, sg.second) }
                                    if (ok) { latLon = sg; toast(ctx, "Location applied") }
                                    else toast(ctx, "Couldn't write location (owned by another app)")
                                }
                            }.padding(6.dp)
                        )
                    }
                }
            }
            if (lookUpLabels.isNotEmpty()) {
                DetailRow("Visual Look Up", lookUpLabels.joinToString(", ").replaceFirstChar { it.uppercase() })
            }
            if (detectedObjects.isNotEmpty()) {
                val desc = detectedObjects.joinToString(", ") { d ->
                    val cx = (d.left + d.right) / 2; val cy = (d.top + d.bottom) / 2
                    val region = listOfNotNull(
                        when { cy < 0.33f -> "top"; cy > 0.66f -> "bottom"; else -> null },
                        when { cx < 0.33f -> "left"; cx > 0.66f -> "right"; else -> null }
                    ).joinToString("-").ifEmpty { "center" }
                    val name = d.label.replaceFirstChar { it.uppercase() }
                    if (region == "center") name else "$name ($region)"
                }
                DetailRow("Objects", desc)
            }
            if (trashDaysLeft != null) DetailRow("Days Left", "$trashDaysLeft days in Recently Deleted")
            if (!item.isVault) {
                Spacer(Modifier.height(14.dp))
                Text("Rating", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                val (stars, colorLabel) = ctrl.ratingOf(item)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    for (i in 1..5) {
                        Icon(
                            if (i <= stars) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = "$i stars",
                            tint = if (i <= stars) Color(0xFFFF9F0A) else palette.textSecondary.copy(alpha = 0.5f),
                            modifier = Modifier.size(34.dp).padding(3.dp).clip(CircleShape).clickable {
                                ctrl.setRating(item, if (i == stars) 0 else i, colorLabel)
                            }
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    val colorNames = listOf("Red", "Yellow", "Green", "Blue", "Purple")
                    val colorVals = listOf(Color(0xFFFF3B30), Color(0xFFFFCC00), Color(0xFF34C759), Color(0xFF0A84FF), Color(0xFFBF5AF2))
                    colorVals.forEachIndexed { idx, cv ->
                        Box(
                            Modifier.size(26.dp).clip(CircleShape).background(cv)
                                .border(if (colorLabel == idx) 2.5.dp else 0.dp, palette.textPrimary, CircleShape)
                                .clickable { ctrl.setRating(item, stars, if (colorLabel == idx) -1 else idx) }
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(if (colorLabel in 0..4) colorNames[colorLabel] else "No label", color = palette.textSecondary, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("Actions", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            MenuRow(Icons.Outlined.Folder, "Add to Album") { onAlbumPicker() }
            if (!item.isVideo) {
                MenuRow(Icons.Filled.ContentCut, "Copy Subject") {
                    scope.launch {
                        val cutout = withContext(Dispatchers.IO) { AiVision.segmentSubject(ctx, item) ?: liftSubject(ctx, item) }
                        val saved = if (cutout != null) withContext(Dispatchers.IO) { savePngCopy(ctx, cutout) } else null
                        if (saved != null) { toast(ctx, "Subject cutout saved to Pictures"); ctrl.reload(force = true) }
                        else toast(ctx, "Couldn't lift the subject from this photo")
                        onDismiss()
                    }
                }
            }
            MenuRow(if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (isFav) "Remove from Favorites" else "Add to Favorites") {
                ctrl.setFav(item, !isFav)
            }
            if (!ctrl.viewerFromTrash) {
                if (!item.isVault) MenuRow(if (isHidden) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, if (isHidden) "Unhide Photo" else "Hide Photo") {
                    ctrl.setHidden(listOf(item), !isHidden); onDismiss()
                }
                if (!item.isVault) MenuRow(Icons.Filled.ContentCopy, "Duplicate Photo") {
                    scope.launch {
                        val uri = withContext(Dispatchers.IO) { PhotoRepository.duplicateItem(ctx, item) }
                        if (uri != null) { toast(ctx, "Duplicate saved to Pictures"); ctrl.reload() } else toast(ctx, "Couldn't duplicate this photo")
                        onDismiss()
                    }
                }
            } else {
                MenuRow(Icons.Filled.Restore, "Recover Photo") { ctrl.restoreFromTrash(listOf(item.key)); ctrl.reload(); onDismiss() }
            }
            MenuRow(Icons.Filled.Slideshow, "Play Slideshow") { onSlideshow() }
            if (!item.isVideo && !item.isDemo) {
                MenuRow(Icons.Outlined.AutoAwesome, "More Like This") {
                    onDismiss()
                    scope.launch {
                        val results = withContext(Dispatchers.IO) {
                            VisualSimilarity.findSimilar(ctx, item, ctrl.visibleItems(), ctrl)
                        }
                        if (results.isEmpty()) toast(ctx, "No similar photos found")
                        else {
                            ctrl.closeViewer()
                            ctrl.openDetail("More Like This", "${results.size} photos", results, "similar")
                        }
                    }
                }
            }
            if (item.isVault) {
                MenuRow(Icons.Filled.Restore, "Restore to Photos") {
                    val entry = Vault.entryForUri(ctx, item.uri)
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { entry?.let { Vault.restore(ctx, it) } ?: false }
                        ctrl.onVaultChanged(); ctrl.reload(force = true)
                        toast(ctx, if (ok) "Restored to your photo library" else "Couldn't restore this photo")
                        onDismiss(); ctrl.closeViewer()
                    }
                }
            } else if (!item.isVideo && !item.isDemo && !ctrl.viewerFromTrash) {
                MenuRow(Icons.Filled.Lock, "Move to Encrypted Vault") {
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { Vault.moveToVault(ctx, item) }
                        if (ok) {
                            ctrl.onVaultChanged(); ctrl.reload(force = true)
                            toast(ctx, "Moved to encrypted vault")
                            onDismiss(); ctrl.closeViewer()
                        } else {
                            toast(ctx, "Couldn't move to vault (original may be owned by another app)")
                            onDismiss()
                        }
                    }
                }
            }
            MenuRow(Icons.Outlined.DateRange, "Adjust Date & Time") { adjustDateTime(ctx, item, ctrl) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun DetailRow(label: String, value: String) {
    val palette = LocalIosPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Text(label, color = palette.textSecondary, fontSize = 14.sp, modifier = Modifier.width(110.dp))
        Text(value, color = palette.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
    }
}

fun adjustDateTime(ctx: android.content.Context, item: MediaItem, ctrl: GalleryController) {
    val cal = Calendar.getInstance().apply { timeInMillis = item.dateTakenMs }
    val dateDlg = DatePickerDialog(ctx, { _, y, mo, d ->
        val timeDlg = TimePickerDialog(ctx, { _, h, mi ->
            val nc = Calendar.getInstance().apply { set(y, mo, d, h, mi, cal.get(Calendar.SECOND)); set(Calendar.MILLISECOND, 0) }
            val ok = PhotoRepository.adjustDate(ctx, item, nc.timeInMillis)
            if (ok) { toast(ctx, "Date adjusted"); ctrl.reload() }
            else toast(ctx, "Couldn't adjust — this photo may be owned by another app")
        }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), false)
        timeDlg.show()
    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH))
    dateDlg.show()
}

@Composable
fun ViewerMoreSheet(
    ctrl: GalleryController, item: MediaItem, fromTrash: Boolean, onDismiss: () -> Unit,
    onAlbumPicker: () -> Unit, onShare: () -> Unit, onSlideshow: () -> Unit, onDelete: () -> Unit, onHideToggle: () -> Unit
) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isFav = ctrl.isFav(item)
    AnchoredPopover(onDismiss, topPadding = 78.dp, endPadding = 14.dp, startPadding = 14.dp, width = 292.dp) {
        Text(item.displayName, color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text("${fmtDateShort(item.dateTakenMs)} • ${item.bucket}", color = palette.textSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        Column(Modifier.verticalScroll(rememberScrollState())) {
          if (item.isVault) {
            MenuRow(Icons.Filled.Restore, "Restore to Photos") {
                val entry = Vault.entryForUri(ctx, item.uri)
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { entry?.let { Vault.restore(ctx, it) } ?: false }
                    ctrl.onVaultChanged(); ctrl.reload(force = true)
                    toast(ctx, if (ok) "Restored to your photo library" else "Couldn't restore this photo")
                    onDismiss(); ctrl.closeViewer()
                }
            }
            MenuRow(Icons.Filled.Slideshow, "Play Slideshow") { onSlideshow() }
            MenuRow(Icons.Filled.DeleteForever, "Delete from Vault", destructive = true) { onDelete() }
          } else {
            MenuRow(Icons.Outlined.Share, "Share…") { onShare() }
            MenuRow(Icons.Filled.OpenInNew, "Open With…") { PhotoActions.openWith(ctx, item) }
            if (!item.isVideo) {
                MenuRow(Icons.Filled.Draw, "Markup") { onDismiss(); ctrl.markupItem = item }
                MenuRow(Icons.Filled.AutoFixHigh, "Clean Up") { onDismiss(); ctrl.cleanupItem = item }
                MenuRow(Icons.Filled.InvertColors, "Color Splash") { onDismiss(); ctrl.splashItem = item }
                MenuRow(Icons.Filled.Cloud, "Replace Sky") { onDismiss(); ctrl.skyItem = item }
                MenuRow(Icons.Filled.Palette, "Hue Shift") { onDismiss(); ctrl.hueItem = item }
                MenuRow(Icons.Filled.Crop, "Smart Crop") { onDismiss(); ctrl.smartCropItem = item }
                MenuRow(Icons.Filled.Layers, "3D Parallax") { onDismiss(); ctrl.parallaxItem = item }
                MenuRow(Icons.Filled.Translate, "Text & Translate") { onDismiss(); ctrl.textItem = item }
                MenuRow(Icons.Filled.ContentCut, "Copy Subject") {
                    onDismiss()
                    scope.launch {
                        val cutout = withContext(Dispatchers.IO) { AiVision.segmentSubject(ctx, item) ?: liftSubject(ctx, item) }
                        val saved = if (cutout != null) withContext(Dispatchers.IO) { savePngCopy(ctx, cutout) } else null
                        if (saved != null) { toast(ctx, "Subject cutout saved to Pictures"); ctrl.reload(force = true) }
                        else toast(ctx, "Couldn't lift the subject from this photo")
                    }
                }
            }
            MenuRow(Icons.Filled.Slideshow, "Play Slideshow") { onSlideshow() }
            if (!item.isVideo && !item.isDemo) {
                MenuRow(Icons.Outlined.AutoAwesome, "More Like This") {
                    onDismiss()
                    scope.launch {
                        val results = withContext(Dispatchers.IO) {
                            VisualSimilarity.findSimilar(ctx, item, ctrl.visibleItems(), ctrl)
                        }
                        if (results.isEmpty()) toast(ctx, "No similar photos found")
                        else {
                            ctrl.closeViewer()
                            ctrl.openDetail("More Like This", "${results.size} photos", results, "similar")
                        }
                    }
                }
            }
            if (!fromTrash) {
                MenuRow(if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (isFav) "Remove from Favorites" else "Add to Favorites") { ctrl.setFav(item, !isFav) }
                MenuRow(Icons.Outlined.Folder, "Add to Album") { onAlbumPicker() }
                MenuRow(Icons.Filled.VisibilityOff, "Hide Photo") { onHideToggle() }
                if (!item.isVideo && !item.isDemo) {
                    MenuRow(Icons.Filled.Lock, "Move to Encrypted Vault") {
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { Vault.moveToVault(ctx, item) }
                            if (ok) {
                                ctrl.onVaultChanged(); ctrl.reload(force = true)
                                toast(ctx, "Moved to encrypted vault")
                                onDismiss(); ctrl.closeViewer()
                            } else {
                                toast(ctx, "Couldn't move to vault (original may be owned by another app)")
                                onDismiss()
                            }
                        }
                    }
                }
                MenuRow(Icons.Filled.ContentCopy, "Duplicate") {
                    scope.launch {
                        val uri = withContext(Dispatchers.IO) { PhotoRepository.duplicateItem(ctx, item) }
                        if (uri != null) { toast(ctx, "Duplicate saved"); ctrl.reload() } else toast(ctx, "Couldn't duplicate")
                        onDismiss()
                    }
                }
                MenuRow(Icons.Filled.FileCopy, "Copy Photo") { PhotoActions.copyPhoto(ctx, item); onDismiss() }
                MenuRow(Icons.Outlined.Print, "Print") {
                    scope.launch {
                        val bmp = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, item, 1600) }
                        if (bmp != null) PhotoActions.printItem(ctx, item, bmp)
                        onDismiss()
                    }
                }
                MenuRow(Icons.Outlined.Wallpaper, "Set as Wallpaper") {
                    scope.launch {
                        val bmp = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, item, 1600) }
                        val ok = bmp != null && PhotoActions.setWallpaper(ctx, bmp)
                        toast(ctx, if (ok) "Wallpaper set" else "Couldn't set wallpaper"); onDismiss()
                    }
                }
                MenuRow(Icons.Outlined.DateRange, "Adjust Date & Time") { onDismiss(); adjustDateTime(ctx, item, ctrl) }
                MenuRow(Icons.Filled.DeleteOutline, "Delete Photo", destructive = true) { onDelete() }
            } else {
                MenuRow(Icons.Filled.Restore, "Recover") { ctrl.restoreFromTrash(listOf(item.key)); ctrl.reload(); onDismiss() }
                MenuRow(Icons.Filled.DeleteForever, "Delete Permanently", destructive = true) { onDelete() }
            }
          }
            Spacer(Modifier.height(20.dp))
        }
    }
}

// ---------------------------------------------------------------- slideshow (Memories play)

class PhotoPresentation(context: android.content.Context, display: Display) : Presentation(context, display) {
    private val imageView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setBackgroundColor(android.graphics.Color.BLACK)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(imageView)
    }
    fun showBitmap(bmp: Bitmap) { imageView.setImageBitmap(bmp) }
}

@Composable
fun SlideshowScreen(ctrl: GalleryController) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val items0 = ctrl.slideshowItems ?: return
    val title = ctrl.slideshowTitle
    var items by remember(items0) { mutableStateOf(items0) }
    var index by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(true) }
    var chrome by remember { mutableStateOf(true) }
    var intervalMs by remember { mutableLongStateOf(3200L) }
    val ken = remember(index, items) { Animatable(1f) }
    // device music for Memories playback
    data class Song(val title: String, val artist: String, val uri: Uri)
    val songs by produceState<List<Song>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            val out = mutableListOf<Song>()
            try {
                ctx.contentResolver.query(
                    android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(android.provider.MediaStore.Audio.Media._ID, android.provider.MediaStore.Audio.Media.TITLE, android.provider.MediaStore.Audio.Media.ARTIST),
                    null, null,
                    android.provider.MediaStore.Audio.Media.DATE_ADDED + " DESC"
                )?.use { c ->
                    val idI = c.getColumnIndexOrThrow(android.provider.MediaStore.Audio.Media._ID)
                    val tI = c.getColumnIndex(android.provider.MediaStore.Audio.Media.TITLE)
                    val aI = c.getColumnIndex(android.provider.MediaStore.Audio.Media.ARTIST)
                    while (c.moveToNext() && out.size < 30) {
                        out += Song(
                            if (tI >= 0) c.getString(tI) ?: "Unknown" else "Unknown",
                            if (aI >= 0) c.getString(aI) ?: "" else "",
                            android.content.ContentUris.withAppendedId(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(idI))
                        )
                    }
                }
            } catch (_: Exception) {}
            out
        }
    }
    var musicOn by remember { mutableStateOf(false) }
    var songIndex by remember { mutableIntStateOf(0) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    LaunchedEffect(musicOn, songIndex, songs, playing) {
        val p = mediaPlayer
        if (musicOn && playing && songs.isNotEmpty()) {
            if (p == null) {
                try {
                    val np = MediaPlayer()
                    np.setDataSource(ctx, songs[songIndex % songs.size].uri)
                    np.isLooping = true
                    np.setOnCompletionListener {
                        songIndex = (songIndex + 1) % songs.size
                        np.reset()
                        try { np.setDataSource(ctx, songs[songIndex % songs.size].uri); np.prepare(); np.start() } catch (_: Exception) {}
                    }
                    np.prepare(); np.start()
                    mediaPlayer = np
                } catch (_: Exception) { mediaPlayer = null }
            } else if (!p.isPlaying) {
                try { p.start() } catch (_: Exception) {
                    try { p.release() } catch (_: Exception) {}
                    mediaPlayer = null
                }
            }
        } else {
            try { if (p?.isPlaying == true) p.pause() } catch (_: Exception) {}
        }
    }
    var showCast by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(-1f) }
    var exportCancelled by remember { mutableStateOf(false) }
    var presentation by remember { mutableStateOf<PhotoPresentation?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            try { mediaPlayer?.release() } catch (_: Exception) {}
            try { presentation?.dismiss() } catch (_: Exception) {}
        }
    }

    if (items.isEmpty()) { LaunchedEffect(Unit) { ctrl.stopSlideshow() }; return }
    val item = items[index.coerceIn(0, items.lastIndex)]
    LaunchedEffect(index, playing) {
        ken.snapTo(1f)
        if (playing) {
            ken.animateTo(1.12f, tween(intervalMs.toInt()))
            delay(250)
            index = (index + 1) % items.size
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).clickable { chrome = !chrome }) {
        if (item.isVideo) {
            VideoPlayer(item, active = playing, modifier = Modifier.fillMaxSize(), controlsBottomPadding = 122.dp, onCompletion = { if (playing) index = (index + 1) % items.size })
        } else {
            val bmp = remember(item.key) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(item.key) {
                val b = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, item, 1600) }
                bmp.value = b
                if (b != null) presentation?.showBitmap(b)
            }
            bmp.value?.let { b ->
                Image(b.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = ken.value; scaleY = ken.value }, contentScale = ContentScale.Crop)
            } ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator(color = Color.White) }
        }
        // progress segments
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items.forEachIndexed { i, _ ->
                Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(50)).background(if (i <= index) Color.White else Color.White.copy(alpha = 0.35f)))
            }
        }
        if (chrome) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                LiquidGlassCircleButton(onClick = { ctrl.stopSlideshow() }) {
                    Icon(Icons.Filled.Close, contentDescription = "Stop Slideshow", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${index + 1} of ${items.size} • ${fmtDateShort(item.dateTakenMs)}", color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
                }
                Spacer(Modifier.weight(1f))
                LiquidGlassCircleButton(onClick = {
                    if (exportProgress < 0f) {
                        exportCancelled = false
                        exportProgress = 0f
                        val exportItems = items
                        val exportMusic = if (musicOn && songs.isNotEmpty()) songs[songIndex % songs.size].uri else null
                        val exportTitle = title
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) {
                                VideoRender.renderMemoriesMovie(
                                    ctx, exportItems, exportTitle, exportMusic,
                                    onProgress = { p -> exportProgress = p },
                                    isCancelled = { exportCancelled }
                                )
                            }
                            exportProgress = -1f
                            if (saved != null) {
                                toast(ctx, "Movie saved to Movies/GaneshGallery")
                                ctrl.reload(force = true)
                            } else if (!exportCancelled) {
                                toast(ctx, "Couldn't export this movie")
                            }
                        }
                    }
                }) {
                    Icon(Icons.Filled.Movie, contentDescription = "Export Movie", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(8.dp))
                LiquidGlassCircleButton(onClick = { showCast = true }) {
                    Icon(Icons.Filled.Cast, contentDescription = "Cast", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
            Row(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 22.dp)
                    .clip(RoundedCornerShape(34.dp)).liquidGlass(RoundedCornerShape(34.dp), palette, elevated = true, tintColor = Color(0xFF2C2C2E))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                @Composable fun SBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { onClick() }.padding(6.dp)) {
                        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(24.dp))
                        Text(label, color = Color.White, fontSize = 10.sp)
                    }
                }
                SBtn(Icons.Filled.SkipPrevious, "Previous") { index = (index - 1 + items.size) % items.size }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(CircleShape).clickable { playing = !playing }.padding(6.dp)) {
                    Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = if (playing) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(34.dp))
                    Text(if (playing) "Pause" else "Play", color = Color.White, fontSize = 10.sp)
                }
                SBtn(Icons.Filled.SkipNext, "Next") { index = (index + 1) % items.size }
                SBtn(Icons.Filled.Shuffle, "Shuffle") { items = items.shuffled() }
                SBtn(Icons.Filled.Timer, "Speed") { intervalMs = when (intervalMs) { 3200L -> 1500L; 1500L -> 6000L; else -> 3200L } }
                SBtn(Icons.Filled.MusicNote, if (musicOn) "Music" else "No Music") {
                    if (songs.isEmpty()) toast(ctx, "No music found on this device")
                    else musicOn = !musicOn
                }
                if (musicOn && songs.isNotEmpty()) {
                    SBtn(Icons.Filled.SkipNext, "Next Song") {
                        songIndex = (songIndex + 1) % songs.size
                        try { mediaPlayer?.release() } catch (_: Exception) {}
                        mediaPlayer = null
                    }
                }
            }
            if (musicOn && songs.isNotEmpty()) {
                val song = songs[songIndex % songs.size]
                Text(
                    "♪ ${song.title}" + if (song.artist.isNotBlank()) " — ${song.artist}" else "",
                    color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 146.dp, start = 24.dp, end = 24.dp)
                )
            }
            Text("Every ${intervalMs / 1000}s", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 86.dp))
        }
    }
    if (showCast) {
        val routes: List<android.media.MediaRouter.RouteInfo> = remember {
            try {
                val router = ctx.getSystemService(android.media.MediaRouter::class.java)
                if (router == null) emptyList()
                else (0 until router.routeCount).mapNotNull { router.getRouteAt(it) }
                    .filter { it.presentationDisplay != null }
            } catch (_: Exception) { emptyList() }
        }
        GlassDialog(onDismiss = { showCast = false }) {
            Text("Cast Slideshow", color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("Photos will play full-screen on the TV or display.", color = palette.textSecondary, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            if (routes.isEmpty()) {
                Text("No cast devices found. Make sure your TV is on the same Wi-Fi and screen mirroring/Cast is on.", color = palette.textSecondary, fontSize = 14.sp, lineHeight = 19.sp)
            } else {
                routes.forEach { route ->
                    MenuRow(Icons.Filled.Cast, route.getName(ctx).toString()) {
                        val disp = route.presentationDisplay
                        if (disp != null) {
                            try {
                                presentation?.dismiss()
                                val p = PhotoPresentation(ctx, disp)
                                presentation = p
                                p.show()
                                scope.launch {
                                    val b = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, item, 1600) }
                                    if (b != null) p.showBitmap(b)
                                }
                                toast(ctx, "Casting to ${route.getName(ctx)}")
                            } catch (_: Exception) { toast(ctx, "Couldn't start casting") }
                        } else toast(ctx, "This device can't show presentations")
                        showCast = false
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            LiquidGlassPillButton(onClick = { showCast = false }, modifier = Modifier.fillMaxWidth()) {
                Text("Cancel", color = palette.blue, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    if (exportProgress >= 0f) {
        GlassDialog(onDismiss = { exportCancelled = true }) {
            Text("Exporting movie…", color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("Rendering your memories into a video. This can take a minute for long slideshows.", color = palette.textSecondary, fontSize = 13.sp)
            Spacer(Modifier.height(16.dp))
            androidx.compose.material3.LinearProgressIndicator(
                progress = { exportProgress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Text("${(exportProgress.coerceIn(0f, 1f) * 100).toInt()}%", color = palette.textSecondary, fontSize = 13.sp)
            Spacer(Modifier.height(14.dp))
            LiquidGlassPillButton(onClick = { exportCancelled = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Cancel", color = palette.blue, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// ---------------------------------------------------------------- editor

val EditFilters = listOf("Original", "Vivid", "Dramatic", "Mono", "Noir", "Chrome", "Fade", "Instant", "Cool", "Warm")
val CropAspects = listOf("Free", "Square", "4:5", "3:4", "16:9", "9:16", "3:2", "2:3")

fun aspectRatioOf(label: String): Float = when (label) {
    "Square" -> 1f; "4:5" -> 4f / 5f; "3:4" -> 3f / 4f; "16:9" -> 16f / 9f; "9:16" -> 9f / 16f; "3:2" -> 3f / 2f; "2:3" -> 2f / 3f
    else -> 0f
}

fun adjustColorMatrix(brightness: Int, contrast: Int, saturation: Int): FloatArray {
    val cm = ColorMatrix()
    cm.setSaturation((100 + saturation) / 100f)
    val f = (259f * (contrast * 2.55f + 255)) / (255f * (259f - contrast * 2.55f))
    val t = (1f - f) * 127.5f + brightness * 2.55f
    val contrastM = ColorMatrix(floatArrayOf(f, 0f, 0f, 0f, t, 0f, f, 0f, 0f, t, 0f, 0f, f, 0f, t, 0f, 0f, 0f, 1f, 0f))
    cm.postConcat(contrastM)
    return cm.array
}

fun filterMatrix(name: String): FloatArray = when (name) {
    "Vivid" -> adjustColorMatrix(4, 14, 55)
    "Dramatic" -> adjustColorMatrix(-8, 42, 18)
    "Mono" -> adjustColorMatrix(0, 8, -100)
    "Noir" -> adjustColorMatrix(-18, 55, -100)
    "Chrome" -> adjustColorMatrix(10, -8, 28)
    "Fade" -> adjustColorMatrix(24, -26, -32)
    "Instant" -> floatArrayOf(1.1f, 0.1f, -0.05f, 0f, 12f, 0.05f, 0.95f, 0.05f, 0f, 6f, -0.05f, 0.05f, 0.9f, 0f, 4f, 0f, 0f, 0f, 1f, 0f)
    "Cool" -> floatArrayOf(0.88f, 0f, 0f, 0f, -6f, 0f, 0.98f, 0.04f, 0f, 4f, 0.02f, 0f, 1.18f, 0f, 14f, 0f, 0f, 0f, 1f, 0f)
    "Warm" -> floatArrayOf(1.16f, 0.03f, 0f, 0f, 12f, 0f, 1.0f, 0.02f, 0f, 2f, 0f, 0f, 0.84f, 0f, -10f, 0f, 0f, 0f, 1f, 0f)
    else -> adjustColorMatrix(0, 0, 0)
}

fun multiplyMatrices(a: FloatArray, b: FloatArray): FloatArray {
    // 4x5 matrices: convert to 5x5 homogeneous multiply
    fun expand(m: FloatArray) = doubleArrayOf(
        m[0].toDouble(), m[1].toDouble(), m[2].toDouble(), m[3].toDouble(), m[4].toDouble(),
        m[5].toDouble(), m[6].toDouble(), m[7].toDouble(), m[8].toDouble(), m[9].toDouble(),
        m[10].toDouble(), m[11].toDouble(), m[12].toDouble(), m[13].toDouble(), m[14].toDouble(),
        m[15].toDouble(), m[16].toDouble(), m[17].toDouble(), m[18].toDouble(), m[19].toDouble(),
        0.0, 0.0, 0.0, 0.0, 1.0
    )
    val A = expand(a); val B = expand(b); val out = FloatArray(20)
    fun idx(r: Int, c: Int) = r * 5 + c
    for (r in 0..3) for (c in 0..4) {
        var s = 0.0; for (k in 0..4) s += B[idx(r, k)] * A[idx(k, c)]
        out[r * 5 + c] = s.toFloat()
    }
    return out
}

/** Blend a color matrix toward identity by [amount] (1 = full filter, 0 = no filter). */
fun blendMatrixWithIdentity(m: FloatArray, amount: Float): FloatArray {
    if (amount >= 1f) return m
    val identity = floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
    val a = amount.coerceIn(0f, 1f)
    return FloatArray(20) { i -> m[i] * a + identity[i] * (1f - a) }
}

fun applyGrainVignette(src: Bitmap, grain: Float, vignette: Float): Bitmap {
    if (grain <= 0.001f && vignette <= 0.001f) return src
    val w = src.width; val h = src.height
    val out = src.copy(Bitmap.Config.ARGB_8888, true)
    val pixels = IntArray(w * h)
    out.getPixels(pixels, 0, w, 0, 0, w, h)
    val cx = w / 2f; val cy = h / 2f
    val maxDist = kotlin.math.sqrt(cx * cx + cy * cy).coerceAtLeast(1f)
    val rnd = kotlin.random.Random(42)
    val grainAmp = grain.coerceIn(0f, 1f) * 64f
    val vigAmp = vignette.coerceIn(0f, 1f)
    for (y in 0 until h) {
        val dy = (y - cy) / maxDist
        for (x in 0 until w) {
            val idx = y * w + x
            val c = pixels[idx]
            val dx = (x - cx) / maxDist
            val d2 = dx * dx + dy * dy
            val vig = 1f - vigAmp * d2 * d2 * 0.85f
            val noise = if (grainAmp > 0f) (rnd.nextFloat() - 0.5f) * 2f * grainAmp else 0f
            val r = (android.graphics.Color.red(c) * vig + noise).toInt().coerceIn(0, 255)
            val g = (android.graphics.Color.green(c) * vig + noise).toInt().coerceIn(0, 255)
            val b = (android.graphics.Color.blue(c) * vig + noise).toInt().coerceIn(0, 255)
            pixels[idx] = android.graphics.Color.argb(android.graphics.Color.alpha(c), r, g, b)
        }
    }
    out.setPixels(pixels, 0, w, 0, 0, w, h)
    return out
}

/** Grayscale mask (white = subject) from a segmentation foreground bitmap's alpha channel. */
fun subjectMaskFromFg(src: Bitmap, fg: Bitmap): Bitmap {
    val scaled = if (fg.width != src.width || fg.height != src.height)
        Bitmap.createScaledBitmap(fg, src.width, src.height, true) else fg
    val w = src.width; val h = src.height
    val pixels = IntArray(w * h)
    scaled.getPixels(pixels, 0, w, 0, 0, w, h)
    val out = IntArray(w * h)
    for (i in pixels.indices) {
        val a = android.graphics.Color.alpha(pixels[i])
        out[i] = android.graphics.Color.argb(a, a, a, a)
    }
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
}

fun invertMask(mask: Bitmap): Bitmap {
    val w = mask.width; val h = mask.height
    val pixels = IntArray(w * h)
    mask.getPixels(pixels, 0, w, 0, 0, w, h)
    val out = IntArray(w * h)
    for (i in pixels.indices) {
        val a = 255 - android.graphics.Color.red(pixels[i])
        out[i] = android.graphics.Color.argb(255, a, a, a)
    }
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
}

/** Heuristic sky mask: blue-dominant pixels in the upper frame, feathered by row. */
fun buildSkyMask(src: Bitmap): Bitmap {
    val w = src.width; val h = src.height
    val pixels = IntArray(w * h)
    src.getPixels(pixels, 0, w, 0, 0, w, h)
    val out = IntArray(w * h)
    for (y in 0 until h) {
        val rowFade = (1f - (y.toFloat() / h) / 0.62f).coerceIn(0f, 1f)
        for (x in 0 until w) {
            val idx = y * w + x
            val c = pixels[idx]
            val r = android.graphics.Color.red(c); val g = android.graphics.Color.green(c); val b = android.graphics.Color.blue(c)
            val blueness = ((b - r).toFloat() / 255f).coerceIn(0f, 1f)
            val notTooDark = if (b + g + r < 90) 0.35f else 1f
            val a = (blueness * rowFade * notTooDark * 255f).toInt().coerceIn(0, 255)
            out[idx] = android.graphics.Color.argb(255, a, a, a)
        }
    }
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
}

/** Apply brightness/contrast/saturation only where [mask] (white = apply) is set. */
fun applySelectiveAdjust(src: Bitmap, maskIn: Bitmap, brightness: Int, contrast: Int, saturation: Int): Bitmap {
    if (brightness == 0 && contrast == 0 && saturation == 0) return src
    val mask = if (maskIn.width != src.width || maskIn.height != src.height)
        Bitmap.createScaledBitmap(maskIn, src.width, src.height, true) else maskIn
    val adjusted = applyEdits(src, 0, false, false, 0f, brightness, contrast, saturation, "Original", "Free")
    val w = src.width; val h = src.height
    val srcPx = IntArray(w * h); src.getPixels(srcPx, 0, w, 0, 0, w, h)
    val adjPx = IntArray(w * h); adjusted.getPixels(adjPx, 0, w, 0, 0, w, h)
    val maskPx = IntArray(w * h); mask.getPixels(maskPx, 0, w, 0, 0, w, h)
    val out = IntArray(w * h)
    for (i in srcPx.indices) {
        val a = android.graphics.Color.red(maskPx[i]) / 255f
        if (a <= 0f) { out[i] = srcPx[i]; continue }
        if (a >= 1f) { out[i] = adjPx[i]; continue }
        val s = srcPx[i]; val t = adjPx[i]
        fun blend(sv: Int, tv: Int) = (sv * (1f - a) + tv * a).toInt().coerceIn(0, 255)
        out[i] = android.graphics.Color.argb(
            android.graphics.Color.alpha(s),
            blend(android.graphics.Color.red(s), android.graphics.Color.red(t)),
            blend(android.graphics.Color.green(s), android.graphics.Color.green(t)),
            blend(android.graphics.Color.blue(s), android.graphics.Color.blue(t))
        )
    }
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
}

/**
 * Portrait depth v2: background blur masked by the segmentation subject alpha
 * (feathered), instead of the radial falloff around the detected face.
 */
fun applyPortraitBlurV2(src: Bitmap, fg: Bitmap, strength: Float): Bitmap {
    if (strength <= 0.01f) return src
    val factor = (1f - strength * 0.93f).coerceIn(0.05f, 1f)
    val sw = (src.width * factor).roundToInt().coerceAtLeast(8)
    val sh = (src.height * factor).roundToInt().coerceAtLeast(8)
    val tiny = Bitmap.createScaledBitmap(src, sw, sh, true)
    val blurred = Bitmap.createScaledBitmap(tiny, src.width, src.height, true)
    val out = blurred.copy(Bitmap.Config.ARGB_8888, true)
    // subject layer: src kept only where the (feathered) mask alpha is opaque
    var mask = subjectMaskFromFg(src, fg)
    val mw = max(8, src.width / 4); val mh = max(8, src.height / 4)
    mask = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(mask, mw, mh, true), src.width, src.height, true)
    val layer = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    val lc = Canvas(layer)
    lc.drawBitmap(src, 0f, 0f, null)
    val mp = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN) }
    lc.drawBitmap(mask, 0f, 0f, mp)
    Canvas(out).drawBitmap(layer, 0f, 0f, null)
    return out
}

fun makeNoiseBitmap(size: Int): Bitmap {
    val rnd = kotlin.random.Random(1234)
    val pixels = IntArray(size * size)
    for (i in pixels.indices) {
        val v = rnd.nextInt(256)
        pixels[i] = android.graphics.Color.argb(255, v, v, v)
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

fun applyEdits(
    src: Bitmap, rotationSteps: Int, flipH: Boolean, flipV: Boolean, straighten: Float,
    brightness: Int, contrast: Int, saturation: Int, filter: String, cropAspect: String,
    filterAmount: Float = 1f, grain: Float = 0f, vignette: Float = 0f,
    uprightH: Float = 0f, uprightV: Float = 0f
): Bitmap {
    var bmp = src
    if (flipH || flipV || rotationSteps != 0 || straighten != 0f) {
        val m = android.graphics.Matrix().apply {
            if (flipH || flipV) postScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f)
            val deg = rotationSteps * 90f + straighten
            if (deg != 0f) postRotate(deg)
        }
        val preW = bmp.width; val preH = bmp.height
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        bmp = if (straighten != 0f && (rotationSteps % 4 == 0 || rotationSteps % 4 == 2)) {
            // centre-crop back to original frame after straightening
            val cw = minOf(preW, rotated.width); val ch = minOf(preH, rotated.height)
            val x = ((rotated.width - cw) / 2).coerceAtLeast(0); val y = ((rotated.height - ch) / 2).coerceAtLeast(0)
            try { Bitmap.createBitmap(rotated, x, y, cw, ch) } catch (_: Exception) { rotated }
        } else rotated
    }
    if (uprightH != 0f || uprightV != 0f) {
        val w = bmp.width; val h = bmp.height
        val insetTop = uprightV * 0.20f * w
        val insetBottom = -insetTop * 0.6f
        val shiftTopX = uprightH * 0.20f * w
        val shiftBotX = -uprightH * 0.10f * w
        val srcPts = floatArrayOf(0f, 0f, w.toFloat(), 0f, 0f, h.toFloat(), w.toFloat(), h.toFloat())
        val dstPts = floatArrayOf(
            insetTop + shiftTopX, 0f,
            w - insetTop + shiftTopX, 0f,
            insetBottom + shiftBotX, h.toFloat(),
            w - insetBottom + shiftBotX, h.toFloat()
        )
        val m2 = android.graphics.Matrix()
        m2.setPolyToPoly(srcPts, 0, dstPts, 0, 4)
        val warped = Bitmap.createBitmap(bmp, 0, 0, w, h, m2, true)
        bmp = if (warped.width == w && warped.height == h) warped else {
            val cw = minOf(w, warped.width); val ch = minOf(h, warped.height)
            val x = ((warped.width - cw) / 2).coerceAtLeast(0); val y = ((warped.height - ch) / 2).coerceAtLeast(0)
            try { Bitmap.createBitmap(warped, x, y, cw, ch) } catch (_: Exception) { warped }
        }
    }
    val needsColor = brightness != 0 || contrast != 0 || saturation != 0 || (filter != "Original" && filterAmount > 0.001f)
    if (needsColor) {
        val combined = multiplyMatrices(blendMatrixWithIdentity(filterMatrix(filter), filterAmount), adjustColorMatrix(brightness, contrast, saturation))
        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(combined) }
        canvas.drawBitmap(bmp, 0f, 0f, paint)
        bmp = out
    }
    val ratio = aspectRatioOf(cropAspect)
    if (ratio > 0f) {
        val cur = bmp.width.toFloat() / bmp.height
        var cw = bmp.width; var ch = bmp.height
        if (cur > ratio) cw = (bmp.height * ratio).toInt() else ch = (bmp.width / ratio).toInt()
        cw = cw.coerceIn(1, bmp.width); ch = ch.coerceIn(1, bmp.height)
        val x = (bmp.width - cw) / 2; val y = (bmp.height - ch) / 2
        if (cw != bmp.width || ch != bmp.height) bmp = Bitmap.createBitmap(bmp, x, y, cw, ch)
    }
    if (grain > 0.001f || vignette > 0.001f) bmp = applyGrainVignette(bmp, grain, vignette)
    return bmp
}

@Composable
fun EditScreen(ctrl: GalleryController, item: MediaItem) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var src by remember(item.key) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.key) { src = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, item, 1600) } }

    var tab by remember { mutableStateOf("Adjust") }
    var brightness by remember { mutableIntStateOf(0) }
    var contrast by remember { mutableIntStateOf(0) }
    var saturation by remember { mutableIntStateOf(0) }
    var autoEnhance by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("Original") }
    var filterAmount by remember { mutableFloatStateOf(1f) }
    var grainAmount by remember { mutableFloatStateOf(0f) }
    var vignetteAmount by remember { mutableFloatStateOf(0f) }
    var selectiveRegion by remember { mutableStateOf("Off") }
    var rotationSteps by remember { mutableIntStateOf(0) }
    var flipH by remember { mutableStateOf(false) }
    var flipV by remember { mutableStateOf(false) }
    var straighten by remember { mutableFloatStateOf(0f) }
    var cropAspect by remember { mutableStateOf("Free") }
    var uprightH by remember { mutableFloatStateOf(0f) }
    var uprightV by remember { mutableFloatStateOf(0f) }
    var saving by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var selectedTool by remember { mutableStateOf("Exposure") }
    var portraitLighting by remember { mutableStateOf("Natural") }
    var portraitIntensity by remember { mutableFloatStateOf(60f) }
    var portraitActive by remember { mutableStateOf(false) }
    var showEditMenu by remember { mutableStateOf(false) }
    var portraitDepth by remember { mutableFloatStateOf(0f) }
    var faceCenter by remember { mutableStateOf(0.5f to 0.42f) }
    var showOriginal by remember { mutableStateOf(false) }
    LaunchedEffect(tab) {
        if (tab == "Portrait") faceCenter = detectFaceCenter(ctx, item)
    }
    val portraitPreview by produceState<Bitmap?>(null, item.key, (portraitDepth * 20).toInt(), faceCenter) {
        if (portraitDepth > 0.02f) {
            val s = PhotoRepository.loadBitmap(ctx, item, 900)
            val fg = if (s != null) AiVision.segmentSubject(ctx, item) else null
            value = s?.let {
                if (fg != null) applyPortraitBlurV2(it, fg, portraitDepth)
                else applyPortraitBlur(it, portraitDepth, faceCenter.first, faceCenter.second)
            }
        }
    }
    // Upright preview: perspective warp baked into the bitmap (Compose can't poly-warp).
    val uprightPreview by produceState<Bitmap?>(null, item.key, (uprightH * 50).roundToInt(), (uprightV * 50).roundToInt()) {
        if (uprightH != 0f || uprightV != 0f) {
            val s1600 = PhotoRepository.loadBitmap(ctx, item, 1600)
            if (s1600 != null) {
                value = withContext(Dispatchers.IO) {
                    applyEdits(s1600, 0, false, false, 0f, 0, 0, 0, "Original", "Free", uprightH = uprightH, uprightV = uprightV)
                }
            }
        }
    }
    // Selective preview: filter-only base, then region-masked adjust baked into the bitmap.
    val selectiveActive = selectiveRegion != "Off"
    val effBrightness0 = if (autoEnhance) brightness + 6 else brightness
    val effContrast0 = if (autoEnhance) contrast + 12 else contrast
    val effSaturation0 = saturation + (if (autoEnhance) 22 else 0) + (if (portraitActive) ((portraitIntensity - 50f) / 2f).toInt() else 0)
    val selectivePreview by produceState<Bitmap?>(null, item.key, selectiveRegion, effBrightness0, effContrast0, effSaturation0, filter, filterAmount, (portraitDepth * 20).toInt()) {
        val anyAdj = effBrightness0 != 0 || effContrast0 != 0 || effSaturation0 != 0
        if (selectiveRegion != "Off" && anyAdj) {
            val s900 = PhotoRepository.loadBitmap(ctx, item, 900)
            if (s900 != null) {
                val base = applyEdits(s900, 0, false, false, 0f, 0, 0, 0, filter, "Free", filterAmount)
                val mask = when (selectiveRegion) {
                    "Subject" -> AiVision.segmentSubject(ctx, item)?.let { subjectMaskFromFg(base, it) }
                    "Background" -> AiVision.segmentSubject(ctx, item)?.let { invertMask(subjectMaskFromFg(base, it)) }
                    "Sky" -> buildSkyMask(base)
                    else -> null
                }
                var result = if (mask != null) applySelectiveAdjust(base, mask, effBrightness0, effContrast0, effSaturation0) else null
                if (result != null && portraitDepth > 0.02f) {
                    result = applyPortraitBlur(result, portraitDepth, faceCenter.first, faceCenter.second)
                }
                value = result
            }
        }
    }

    val yellow = Color(0xFFFFD60A)
    val accentText = if (palette.isDark) yellow else Color(0xFF9A7B00)
    val modified = brightness != 0 || contrast != 0 || saturation != 0 || autoEnhance || portraitActive || filter != "Original" || filterAmount < 0.999f || grainAmount > 0.001f || vignetteAmount > 0.001f || selectiveRegion != "Off" || rotationSteps != 0 || flipH || flipV || straighten != 0f || cropAspect != "Free" || uprightH != 0f || uprightV != 0f
    val effBrightness = if (autoEnhance) brightness + 6 else brightness
    val effContrast = if (autoEnhance) contrast + 12 else contrast
    val effSaturation = saturation + (if (autoEnhance) 22 else 0) + (if (portraitActive) ((portraitIntensity - 50f) / 2f).toInt() else 0)

    fun close() { ctrl.editingItem = null }
    fun tryClose() { if (modified) confirmDiscard = true else close() }
    // System Back must return to the viewer (with the discard confirm when there
    // are unsaved edits), not exit the app: no root BackHandler covers editing.
    // Registered after the root handlers, so it takes precedence while editing.
    androidx.activity.compose.BackHandler { tryClose() }
    fun resetAll() {
        brightness = 0; contrast = 0; saturation = 0; autoEnhance = false
        filter = "Original"; filterAmount = 1f; grainAmount = 0f; vignetteAmount = 0f; selectiveRegion = "Off"
        portraitActive = false; portraitLighting = "Natural"
        rotationSteps = 0; flipH = false; flipV = false; straighten = 0f; cropAspect = "Free"; uprightH = 0f; uprightV = 0f
    }
    fun undoCurrent() {
        when (tab) {
            "Crop" -> { straighten = 0f; uprightH = 0f; uprightV = 0f }
            "Styles" -> { filter = "Original"; filterAmount = 1f; grainAmount = 0f; vignetteAmount = 0f; portraitActive = false }
            "Portrait" -> { portraitActive = false; portraitLighting = "Natural"; filter = "Original" }
            "Tools" -> { brightness = 0; contrast = 0; saturation = 0; selectiveRegion = "Off" }
            else -> when (selectedTool) {
                "Exposure" -> brightness = 0
                "Contrast" -> contrast = 0
                "Saturation" -> saturation = 0
                else -> autoEnhance = false
            }
        }
    }
    fun doSave() {
        if (saving) return
        val s = src ?: return
        saving = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
              try {
                // Full-resolution save: re-decode up to 4096px (2048px on low-RAM devices)
                // for the export instead of saving the 1600px preview bitmap. On OOM the
                // preview bitmap is used instead of crashing (OOM is an Error, not an
                // Exception, so it needs this dedicated catch).
                val full = PhotoRepository.loadBitmap(ctx, item, if (isLowRamDevice(ctx)) 2048 else 4096) ?: s
                val selective = selectiveRegion != "Off"
                var edited = applyEdits(
                    full, rotationSteps, flipH, flipV, straighten,
                    if (selective) 0 else effBrightness, if (selective) 0 else effContrast, if (selective) 0 else effSaturation,
                    filter, cropAspect, filterAmount, grainAmount, vignetteAmount, uprightH, uprightV
                )
                if (selective && (effBrightness != 0 || effContrast != 0 || effSaturation != 0)) {
                    val mask = when (selectiveRegion) {
                        "Subject" -> AiVision.segmentSubject(ctx, item)?.let { subjectMaskFromFg(edited, it) }
                        "Background" -> AiVision.segmentSubject(ctx, item)?.let { invertMask(subjectMaskFromFg(edited, it)) }
                        "Sky" -> buildSkyMask(edited)
                        else -> null
                    }
                    if (mask != null) edited = applySelectiveAdjust(edited, mask, effBrightness, effContrast, effSaturation)
                }
                if (portraitDepth > 0.02f) {
                    val fg = AiVision.segmentSubject(ctx, item)
                    edited = if (fg != null) applyPortraitBlurV2(edited, fg, portraitDepth)
                    else applyPortraitBlur(edited, portraitDepth, faceCenter.first, faceCenter.second)
                }
                PhotoRepository.saveBitmapCopy(ctx, edited, item.baseName)
              } catch (_: OutOfMemoryError) {
                try {
                    val edited = applyEdits(s, rotationSteps, flipH, flipV, straighten, effBrightness, effContrast, effSaturation, filter, cropAspect, filterAmount, grainAmount, vignetteAmount, uprightH, uprightV)
                    PhotoRepository.saveBitmapCopy(ctx, edited, item.baseName)
                } catch (_: Exception) { null }
              } catch (_: Exception) { null }
            }
            saving = false
            if (result != null) {
                toast(ctx, "Saved edited copy")
                close()
                ctrl.reload(force = true)
                delay(1000)
                val found = ctrl.allItems.firstOrNull { it.uri == result }
                if (found != null) ctrl.openViewer(listOf(found), 0)
            } else toast(ctx, "Couldn't save the edited photo")
        }
    }

    @Composable fun ToolChipBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.clip(RoundedCornerShape(16.dp))
                .background(if (active) palette.textPrimary.copy(alpha = 0.14f) else palette.surfaceElevated)
                .clickable { onClick() }.padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Icon(icon, contentDescription = label, tint = palette.textPrimary, modifier = Modifier.size(22.dp))
            Text(label, color = palette.textPrimary, fontSize = 11.sp)
        }
    }

    val currentLabel = when (tab) {
        "Adjust" -> selectedTool
        "Styles" -> filter
        "Portrait" -> if (portraitActive) portraitLighting else "Portrait"
        "Crop" -> cropAspect.replace("Free", "Original")
        else -> "Tools"
    }
    val toolValue: Float = when (selectedTool) {
        "Contrast" -> effContrast.toFloat()
        "Saturation" -> effSaturation.toFloat()
        "Vibrance" -> if (autoEnhance) 60f else 0f
        else -> effBrightness.toFloat()
    }
    fun setToolValue(v: Float) {
        when (selectedTool) {
            "Contrast" -> contrast = (v - if (autoEnhance) 12 else 0).toInt().coerceIn(-60, 60)
            "Saturation" -> saturation = (v - (if (autoEnhance) 22 else 0) - (if (portraitActive) ((portraitIntensity - 50f) / 2f).toInt() else 0)).toInt().coerceIn(-60, 60)
            "Vibrance" -> autoEnhance = v > 30f
            else -> brightness = (v - if (autoEnhance) 6 else 0).toInt().coerceIn(-60, 60)
        }
    }

    Column(Modifier.fillMaxSize().background(palette.background)) {
        // Cancel ···· Done (yellow)
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Cancel", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { tryClose() }.padding(6.dp)
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(yellow).clickable { doSave() }
                    .padding(horizontal = 26.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                if (saving) androidx.compose.material3.CircularProgressIndicator(color = Color.Black, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text("Done", color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
        // undo/redo · TAB NAME · auto-enhance wand · •••
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiquidGlassCircleButton(onClick = { undoCurrent() }, size = 40.dp) {
                Icon(Icons.Filled.Undo, contentDescription = "Undo", tint = palette.textPrimary, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(8.dp))
            LiquidGlassCircleButton(onClick = {}, size = 40.dp) {
                Icon(Icons.Filled.Redo, contentDescription = "Redo", tint = palette.textSecondary.copy(alpha = 0.4f), modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(tab.uppercase(), color = palette.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
            Spacer(Modifier.weight(1f))
            LiquidGlassCircleButton(onClick = { autoEnhance = !autoEnhance }, size = 40.dp, tintColor = if (autoEnhance) yellow else null) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = "Auto Enhance", tint = if (autoEnhance) Color.Black else palette.textPrimary, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(8.dp))
            LiquidGlassCircleButton(onClick = { showEditMenu = true }, size = 40.dp) {
                Icon(Icons.Filled.MoreHoriz, contentDescription = "More", tint = palette.textPrimary, modifier = Modifier.size(19.dp))
            }
        }

        // preview + tool label pill
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val s = src
            if (s == null) {
                androidx.compose.material3.CircularProgressIndicator(color = palette.blue)
            } else {
                val ratio = aspectRatioOf(cropAspect)
                val combined = multiplyMatrices(
                    blendMatrixWithIdentity(filterMatrix(filter), filterAmount),
                    adjustColorMatrix(if (selectiveActive) 0 else effBrightness, if (selectiveActive) 0 else effContrast, if (selectiveActive) 0 else effSaturation)
                )
                val previewBmp = if (showOriginal) s
                    else if (selectiveActive) selectivePreview ?: s
                    else if (uprightH != 0f || uprightV != 0f) uprightPreview ?: s
                    else if (portraitDepth > 0.02f) portraitPreview ?: s
                    else s
                val noiseBmp = remember(item.key) { makeNoiseBitmap(256) }
                Box(
                    Modifier.then(if (ratio > 0f) Modifier.fillMaxWidth().aspectRatio(ratio) else Modifier.fillMaxSize())
                        .pointerInput(item.key) {
                            detectTapGestures(onPress = {
                                showOriginal = true
                                tryAwaitRelease()
                                showOriginal = false
                            })
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = previewBmp.asImageBitmap(), contentDescription = "Editing ${item.displayName}",
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            rotationZ = rotationSteps * 90f + straighten
                            scaleX = if (flipH) -1f else 1f
                            scaleY = if (flipV) -1f else 1f
                        },
                        contentScale = if (ratio > 0f) ContentScale.Crop else ContentScale.Fit,
                        colorFilter = if (showOriginal || selectiveActive) null else ColorFilter.colorMatrix(ComposeColorMatrix(combined))
                    )
                    if (!showOriginal && vignetteAmount > 0.001f) {
                        Box(
                            Modifier.fillMaxSize().background(
                                Brush.radialGradient(
                                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = (vignetteAmount * 0.8f).coerceIn(0f, 0.85f)))
                                )
                            )
                        )
                    }
                    if (!showOriginal && grainAmount > 0.001f) {
                        Image(
                            bitmap = noiseBmp.asImageBitmap(), contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            alpha = (grainAmount * 0.45f).coerceIn(0f, 0.6f)
                        )
                    }
                    if (cropAspect != "Free" || tab == "Crop") {
                        Box(Modifier.fillMaxSize()) {
                            ComposeCanvas(Modifier.fillMaxSize()) {
                                val c = Color.White.copy(alpha = 0.4f)
                                drawLine(c, Offset(size.width / 3, 0f), Offset(size.width / 3, size.height), 1f)
                                drawLine(c, Offset(size.width * 2 / 3, 0f), Offset(size.width * 2 / 3, size.height), 1f)
                                drawLine(c, Offset(0f, size.height / 3), Offset(size.width, size.height / 3), 1f)
                                drawLine(c, Offset(0f, size.height * 2 / 3), Offset(size.width, size.height * 2 / 3), 1f)
                            }
                        }
                    }
                }
            }
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.48f)).padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(currentLabel.uppercase(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            }
        }

        // controls + bottom tab pill
        Box(Modifier.fillMaxWidth().height(if (tab == "Styles") 380.dp else 216.dp).background(palette.surface).padding(horizontal = 18.dp, vertical = 12.dp)) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    when (tab) {
                        "Portrait" -> {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                                val lighting = listOf(
                                    Triple("Natural", "Original", Icons.Filled.Person),
                                    Triple("Studio", "Vivid", Icons.Filled.CameraAlt),
                                    Triple("Contour", "Dramatic", Icons.Filled.Contrast),
                                    Triple("Silhouette", "Mono", Icons.Filled.DarkMode)
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                                    lighting.forEach { (name, preset, icon) ->
                                        val sel = portraitLighting == name
                                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable {
                                            portraitLighting = name; filter = preset; portraitActive = preset != "Original"
                                        }.padding(6.dp)) {
                                            Box(
                                                Modifier.size(56.dp).clip(CircleShape).background(palette.surfaceElevated)
                                                    .border(if (sel) 2.5.dp else 0.dp, yellow, CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) { Icon(icon, contentDescription = name, tint = if (sel) accentText else palette.textSecondary, modifier = Modifier.size(24.dp)) }
                                            Spacer(Modifier.height(4.dp))
                                            Text(name, color = palette.textPrimary, fontSize = 11.sp)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Depth  ƒ/${"%.1f".format(8f - portraitDepth * 6.6f)}" + if (portraitDepth > 0.02f) "  •  background blur on" else "  •  off",
                                    color = palette.textSecondary, fontSize = 12.sp
                                )
                                RulerSlider(portraitDepth * 100f, 0f..100f) {
                                    portraitDepth = it / 100f
                                    if (it > 2f) portraitActive = true
                                }
                                Spacer(Modifier.height(2.dp))
                            }
                        }
                        "Styles" -> {
                          Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            LazyRow(Modifier.height(116.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(top = 6.dp)) {
                                items(EditFilters) { f ->
                                    val sel = f == filter
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(72.dp).clip(RoundedCornerShape(14.dp)).clickable {
                                        filter = f; if (f == "Original") portraitActive = false
                                    }) {
                                        Box(
                                            Modifier.size(64.dp).clip(RoundedCornerShape(14.dp))
                                                .border(if (sel) 3.dp else 0.dp, yellow, RoundedCornerShape(14.dp))
                                        ) {
                                            val s = src
                                            if (s != null) Image(s.asImageBitmap(), contentDescription = f, modifier = Modifier.fillMaxSize(),
                                                contentScale = ContentScale.Crop, colorFilter = ColorFilter.colorMatrix(ComposeColorMatrix(filterMatrix(f))))
                                            else Box(Modifier.fillMaxSize().background(palette.surfaceElevated))
                                        }
                                        Spacer(Modifier.height(5.dp))
                                        Text(f, color = if (sel) palette.textPrimary else palette.textSecondary, fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                                    }
                                }
                            }
                            EditSliderRow("Intensity", "${(filterAmount * 100).roundToInt()}%", filterAmount * 100f, 0f..100f) { filterAmount = it / 100f }
                            EditSliderRow("Grain", "${(grainAmount * 100).roundToInt()}%", grainAmount * 100f, 0f..100f) { grainAmount = it / 100f }
                            EditSliderRow("Vignette", "${(vignetteAmount * 100).roundToInt()}%", vignetteAmount * 100f, 0f..100f) { vignetteAmount = it / 100f }
                          }
                        }
                        "Crop" -> {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CropAspects.forEach { label ->
                                        val sel = cropAspect == label
                                        Box(
                                            Modifier.clip(RoundedCornerShape(50))
                                                .background(if (sel) palette.textPrimary else palette.surfaceElevated)
                                                .clickable { cropAspect = label }.padding(horizontal = 14.dp, vertical = 9.dp)
                                        ) {
                                            Text(label, color = if (sel) palette.background else palette.textPrimary, fontSize = 13.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ToolChipBtn(Icons.Filled.RotateLeft, "Rotate") { rotationSteps = (rotationSteps + 3) % 4 }
                                    ToolChipBtn(Icons.Filled.RotateRight, "Rotate") { rotationSteps = (rotationSteps + 1) % 4 }
                                    ToolChipBtn(Icons.Filled.Flip, "Flip H", flipH) { flipH = !flipH }
                                    ToolChipBtn(Icons.Filled.Flip, "Flip V", flipV) { flipV = !flipV }
                                    ToolChipBtn(Icons.Filled.Refresh, "Reset") { rotationSteps = 0; flipH = false; flipV = false; straighten = 0f; cropAspect = "Free" }
                                }
                                Spacer(Modifier.height(12.dp))
                                EditSliderRow("Straighten", "${"%.1f".format(straighten)}°", straighten, -20f..20f) { straighten = it }
                                EditSliderRow("Perspective H", "${"%.2f".format(uprightH)}", uprightH, -0.9f..0.9f) { uprightH = it }
                                EditSliderRow("Perspective V", "${"%.2f".format(uprightV)}", uprightV, -0.9f..0.9f) { uprightV = it }
                            }
                        }
                        "Tools" -> {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ToolChipBtn(Icons.Filled.RotateRight, "Rotate") { rotationSteps = (rotationSteps + 1) % 4 }
                                    ToolChipBtn(Icons.Filled.Flip, "Flip", flipH) { flipH = !flipH }
                                    ToolChipBtn(Icons.Filled.Draw, "Markup") { ctrl.editingItem = null; ctrl.markupItem = item }
                                    ToolChipBtn(Icons.Filled.AutoFixHigh, "Clean Up") { ctrl.editingItem = null; ctrl.cleanupItem = item }
                                    ToolChipBtn(Icons.Filled.Refresh, "Reset All") { resetAll() }
                                    ToolChipBtn(Icons.Filled.InvertColors, "Splash") { ctrl.editingItem = null; ctrl.splashItem = item }
                                    ToolChipBtn(Icons.Filled.Cloud, "Sky") { ctrl.editingItem = null; ctrl.skyItem = item }
                                    ToolChipBtn(Icons.Filled.Palette, "Hue") { ctrl.editingItem = null; ctrl.hueItem = item }
                                }
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    if (selectiveRegion == "Off") "Selective edit — adjust sliders below apply to the whole photo"
                                    else "Selective edit — sliders apply only to: $selectiveRegion",
                                    color = palette.textSecondary, fontSize = 12.sp
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ToolChipBtn(Icons.Filled.Person, "Subject", selectiveRegion == "Subject") { selectiveRegion = if (selectiveRegion == "Subject") "Off" else "Subject" }
                                    ToolChipBtn(Icons.Filled.Landscape, "Sky", selectiveRegion == "Sky") { selectiveRegion = if (selectiveRegion == "Sky") "Off" else "Sky" }
                                    ToolChipBtn(Icons.Filled.Image, "Background", selectiveRegion == "Background") { selectiveRegion = if (selectiveRegion == "Background") "Off" else "Background" }
                                }
                                Spacer(Modifier.height(8.dp))
                                EditSliderRow("Brightness", "$effBrightness", effBrightness.toFloat(), -60f..60f) { brightness = it.toInt() }
                                EditSliderRow("Contrast", "$effContrast", effContrast.toFloat(), -60f..60f) { contrast = it.toInt() }
                                EditSliderRow("Saturation", "$effSaturation", effSaturation.toFloat(), -60f..60f) { saturation = it.toInt() }
                            }
                        }
                        else -> {
                            // Adjust: tool circles + ruler slider (image 4)
                            Column(Modifier.fillMaxWidth()) {
                                val tools = listOf(
                                    Triple("Exposure", Icons.Filled.WbSunny, effBrightness),
                                    Triple("Contrast", Icons.Filled.Contrast, effContrast),
                                    Triple("Saturation", Icons.Filled.WaterDrop, effSaturation),
                                    Triple("Vibrance", Icons.Filled.AutoAwesome, if (autoEnhance) 60 else 0)
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                    tools.forEach { (name, icon, value) ->
                                        val sel = selectedTool == name
                                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable { selectedTool = name }.padding(6.dp)) {
                                            Box(
                                                Modifier.size(58.dp).clip(CircleShape).background(palette.surfaceElevated)
                                                    .border(if (sel) 2.5.dp else 0.dp, yellow, CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Icon(icon, contentDescription = name, tint = if (sel) accentText else palette.textSecondary, modifier = Modifier.size(if (sel) 20.dp else 24.dp))
                                                    if (sel) Text("$value", color = accentText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                                }
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            Text(name, color = palette.textSecondary, fontSize = 10.sp)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                RulerSlider(
                                    value = toolValue,
                                    range = if (selectedTool == "Vibrance") 0f..100f else -60f..60f
                                ) { setToolValue(it) }
                            }
                        }
                    }
                }
                // bottom tab pill: Portrait · Styles · Adjust · Crop · Tools
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                        .background(palette.surfaceElevated.copy(alpha = 0.95f))
                        .border(1.dp, palette.separator.copy(alpha = 0.5f), RoundedCornerShape(28.dp))
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val tabs = listOf(
                        Triple("Portrait", "Portrait", Icons.Outlined.Person),
                        Triple("Styles", "Styles", Icons.Filled.Style),
                        Triple("Adjust", "Adjust", Icons.Filled.Tune),
                        Triple("Crop", "Crop", Icons.Outlined.Crop),
                        Triple("Tools", "Tools", Icons.Outlined.Settings)
                    )
                    tabs.forEach { (id, label, icon) ->
                        val sel = tab == id
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).clickable { tab = id }.padding(vertical = 6.dp)
                        ) {
                            Icon(icon, contentDescription = label, tint = if (sel) palette.textPrimary else palette.textSecondary, modifier = Modifier.size(21.dp))
                            Text(label, color = if (sel) palette.textPrimary else palette.textSecondary, fontSize = 10.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
        }
    }
    if (showEditMenu) {
        AnchoredPopover(onDismiss = { showEditMenu = false }, topPadding = 122.dp, endPadding = 14.dp, startPadding = 14.dp, width = 270.dp) {
            Text("Edit Options", color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            MenuRow(Icons.Filled.Check, "Save a Copy") { showEditMenu = false; doSave() }
            MenuRow(Icons.Filled.Draw, "Markup") { showEditMenu = false; ctrl.editingItem = null; ctrl.markupItem = item }
            MenuRow(Icons.Filled.AutoFixHigh, "Clean Up") { showEditMenu = false; ctrl.editingItem = null; ctrl.cleanupItem = item }
            MenuRow(Icons.Filled.Refresh, "Reset All Edits", destructive = true) { resetAll(); showEditMenu = false }
            MenuRow(Icons.Filled.Undo, "Reset Current Tool") { undoCurrent(); showEditMenu = false }
            Spacer(Modifier.height(10.dp))
            LiquidGlassPillButton(onClick = { showEditMenu = false }, modifier = Modifier.fillMaxWidth()) {
                Text("Cancel", color = palette.blue, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    if (confirmDiscard) {
        GlassConfirmDialog("Discard Changes?", "Your edits haven't been saved. The original photo won't be changed.",
            "Discard", destructive = true, onDismiss = { confirmDiscard = false },
            onConfirm = { confirmDiscard = false; close() })
    }
}

@Composable
fun RulerSlider(value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val palette = LocalIosPalette.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var lastTick by remember { mutableIntStateOf(value.roundToInt()) }
    LaunchedEffect(value) {
        val t = value.roundToInt()
        if (t != lastTick) {
            lastTick = t
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        }
    }
    Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
        ComposeCanvas(Modifier.fillMaxSize()) {
            val count = 41
            val mid = size.height / 2f
            for (i in 0..count) {
                val x = size.width * i / count
                val isMid = i == count / 2
                val h = if (isMid) size.height * 0.75f else if (i % 5 == 0) size.height * 0.55f else size.height * 0.28f
                drawLine(
                    color = if (isMid) Color(0xFFFFCC00) else palette.textSecondary.copy(alpha = 0.5f),
                    start = Offset(x, mid - h / 2), end = Offset(x, mid + h / 2),
                    strokeWidth = if (isMid) 2.5f else 1.2f
                )
            }
        }
        Slider(
            // clamp: callers pass auto-enhanced effective values that can exceed the
            // raw -60..60 range — an out-of-range Slider value crashes the editor.
            value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Color.White, activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun EditSliderRow(label: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val palette = LocalIosPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, color = palette.textPrimary.copy(alpha = 0.85f), fontSize = 14.sp, modifier = Modifier.width(96.dp))
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range,
            colors = SliderDefaults.colors(thumbColor = palette.blue, activeTrackColor = palette.blue, inactiveTrackColor = palette.separator),
            modifier = Modifier.weight(1f))
        Text(valueText, color = palette.textPrimary, fontSize = 13.sp, modifier = Modifier.width(44.dp), maxLines = 1)
    }
}
