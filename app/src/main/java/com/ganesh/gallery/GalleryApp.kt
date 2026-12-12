package com.ganesh.gallery

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.hazeEffect

// ---------------------------------------------------------------- controller

class GalleryController(
    val appCtx: Context,
    private val onThemeChanged: (String, Float) -> Unit
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var loading by mutableStateOf(true)
    var hasAccess by mutableStateOf(false)
    var useDemo by mutableStateOf(false)
    var allItems by mutableStateOf<List<MediaItem>>(emptyList())
    var externalItems by mutableStateOf<List<MediaItem>>(emptyList())
    var hidden by mutableStateOf<Set<String>>(emptySet())
    var trash by mutableStateOf<Map<String, Long>>(emptyMap())
    var albums by mutableStateOf<List<CustomAlbum>>(emptyList())
    var favTrue by mutableStateOf<Set<String>>(emptySet())
    var favFalse by mutableStateOf<Set<String>>(emptySet())
    var favVersion by mutableIntStateOf(0)

    var appearance by mutableStateOf(GalleryStore.appearance(appCtx))
    var glassTint by mutableFloatStateOf(GalleryStore.glassTint(appCtx))
    var gridCols by mutableIntStateOf(GalleryStore.gridColumns(appCtx))
    var sortDesc by mutableStateOf(GalleryStore.sortNewestFirst(appCtx))
    var showHiddenAlbum by mutableStateOf(GalleryStore.showHiddenAlbum(appCtx))
    var libraryFilter by mutableStateOf(GalleryStore.libraryFilter(appCtx))
    var grouping by mutableStateOf(GalleryStore.grouping(appCtx))

    var tab by mutableStateOf("Library")
    var viewerItems by mutableStateOf<List<MediaItem>?>(null)
    var viewerIndex by mutableStateOf(0)
    var viewerFromTrash by mutableStateOf(false)
    var detailActive by mutableStateOf(false)
    var detailTitle by mutableStateOf("")
    var detailSubtitle by mutableStateOf("")
    var detailItems by mutableStateOf<List<MediaItem>>(emptyList())
    var detailKind by mutableStateOf("")
    var detailPersonId by mutableStateOf<String?>(null)
    var editingItem by mutableStateOf<MediaItem?>(null)
    var heroKey by mutableStateOf<String?>(null)
    var heroRect by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    var requestCloseViewer by mutableIntStateOf(0)
    var slideshowItems by mutableStateOf<List<MediaItem>?>(null)
    var slideshowTitle by mutableStateOf("")
    var showSettings by mutableStateOf(false)
    var hiddenUnlocked by mutableStateOf(false)

    var toastMessage by mutableStateOf<String?>(null)
    var toastActionLabel by mutableStateOf<String?>(null)
    var toastAction by mutableStateOf<(() -> Unit)?>(null)
    var toastKey by mutableIntStateOf(0)

    var people by mutableStateOf<List<PersonCluster>>(emptyList())
    var peopleState by mutableStateOf("idle")
    var places by mutableStateOf<List<PlaceGroup>>(emptyList())
    var geoLabels by mutableStateOf<Map<String, String>>(emptyMap())
    var recentSearchVersion by mutableIntStateOf(0)
    private var placesLoaded = false
    var duplicateGroups by mutableStateOf<List<List<MediaItem>>>(emptyList())
    var duplicatesState by mutableStateOf("idle")
    var ocrMap by mutableStateOf<Map<String, String>>(emptyMap())
    var labelMap by mutableStateOf<Map<String, String>>(emptyMap())
    var aiIndexState by mutableStateOf("idle")
    var personFavIds by mutableStateOf<Set<String>>(emptySet())
    var ratings by mutableStateOf<Map<String, Pair<Int, Int>>>(GalleryStore.ratingsMap(appCtx))
    /** True while a grid is scrolling; UI drops live backdrop blur then (perf). */
    var libraryScrolling by mutableStateOf(false)
    var smartAlbums by mutableStateOf<List<SmartAlbum>>(GalleryStore.smartAlbums(appCtx))
    var albumCoverVersion by mutableIntStateOf(0)
    var vaultVersion by mutableIntStateOf(0)
    var vaultUnlocked by mutableStateOf(false)
    var onboardingSeen by mutableStateOf(GalleryStore.onboardingSeen(appCtx))
    var collageItems by mutableStateOf<List<MediaItem>?>(null)
    var markupItem by mutableStateOf<MediaItem?>(null)
    var cleanupItem by mutableStateOf<MediaItem?>(null)
    var splashItem by mutableStateOf<MediaItem?>(null)
    var skyItem by mutableStateOf<MediaItem?>(null)
    var hueItem by mutableStateOf<MediaItem?>(null)
    var smartCropItem by mutableStateOf<MediaItem?>(null)
    var parallaxItem by mutableStateOf<MediaItem?>(null)
    var textItem by mutableStateOf<MediaItem?>(null)
    var videoEditItem by mutableStateOf<MediaItem?>(null)
    var memoryEditItems by mutableStateOf<List<MediaItem>?>(null)
    var memoryEditTitle by mutableStateOf("")
    var pinnedKeys by mutableStateOf(GalleryStore.pinnedKeys(appCtx))
    private var purgedOnce = false
    private var heavyIndexRunning = false

    fun applyPinnedKeys(keys: List<String>) {
        pinnedKeys = keys
        GalleryStore.savePinnedKeys(appCtx, keys)
    }
    fun togglePin(key: String) {
        applyPinnedKeys(if (key in pinnedKeys) pinnedKeys - key else pinnedKeys + key)
    }

    var collapsedSections by mutableStateOf(GalleryStore.collapsedSections(appCtx))
    var sectionOrder by mutableStateOf(GalleryStore.sectionOrder(appCtx))
    fun toggleSectionCollapsed(id: String) {
        val s = collapsedSections.toMutableSet()
        if (id in s) s -= id else s += id
        collapsedSections = s
        GalleryStore.saveCollapsedSections(appCtx, s)
    }
    fun applyCollapsedSections(ids: Set<String>) {
        collapsedSections = ids
        GalleryStore.saveCollapsedSections(appCtx, ids)
    }
    fun moveSection(id: String, dir: Int) {
        val list = sectionOrder.toMutableList()
        val i = list.indexOf(id)
        if (i < 0) return
        val j = (i + dir).coerceIn(0, list.lastIndex)
        if (j == i) return
        list.removeAt(i); list.add(j, id)
        sectionOrder = list
        GalleryStore.saveSectionOrder(appCtx, list)
    }
    // Cached visible list: screens call visibleItems() on every recomposition, and a
    // fresh list each time forced the grid to rebuild all its rows every frame.
    private var visibleCache: List<MediaItem> = emptyList()
    private var visibleDirty = true
    private var lastReloadMs = 0L
    private var reloading = false

    var requestPermission: (() -> Unit)? = null
    var requestPickPhotos: (() -> Unit)? = null
    var requestPermanentDelete: ((List<MediaItem>) -> Unit)? = null
    var requestUnlock: (() -> Unit)? = null

    init {
        refreshStoreState()
    }

    private fun refreshStoreState(invalidateVisible: Boolean = true) {
        hidden = GalleryStore.hiddenKeys(appCtx)
        trash = GalleryStore.trashMap(appCtx)
        albums = GalleryStore.albums(appCtx)
        val p = appCtx.getSharedPreferences("ganesh_gallery", Context.MODE_PRIVATE)
        favTrue = p.getStringSet("fav_true", emptySet()) ?: emptySet()
        favFalse = p.getStringSet("fav_false", emptySet()) ?: emptySet()
        if (invalidateVisible) visibleDirty = true
    }

    fun reload(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && (reloading || (allItems.isNotEmpty() && now - lastReloadMs < 3000))) return
        lastReloadMs = now
        scope.launch {
            reloading = true
            try {
            // only show the spinner on the very first load — refreshes keep the
            // current grid on screen instead of flashing a loading state
            if (allItems.isEmpty()) loading = true
            val real = withContext(Dispatchers.IO) {
                hasAccess = PhotoRepository.hasReadAccess(appCtx)
                val list = mutableListOf<MediaItem>()
                list += PhotoRepository.loadAll(appCtx)
                GalleryStore.pickedUris(appCtx).forEach { s ->
                    val u = Uri.parse(s)
                    if (list.none { it.uri == u }) PhotoRepository.itemForUri(appCtx, u)?.let { list += it }
                }
                list += externalItems
                list.distinctBy { it.uri.toString() }.sortedByDescending { it.dateTakenMs }
            }
            refreshStoreState()
            if (real.isEmpty()) {
                useDemo = true
                // keep any session-external items visible even in demo mode
                allItems = if (externalItems.isNotEmpty()) (externalItems + SampleArt.demoItems()).distinctBy { it.key }.sortedByDescending { it.dateTakenMs }
                else SampleArt.demoItems()
            } else {
                useDemo = false
                allItems = real
            }
            placesLoaded = false
            visibleDirty = true
            loading = false
            purgeExpiredTrash()
            // NOTE: no ensurePlaces() here any more — the photo-library reload used to
            // kick off a full EXIF scan of every photo, competing with thumbnail
            // loading. Places are scanned (budgeted) when Collections/Search opens.
            } finally {
                reloading = false
            }
        }
    }

    fun visibleItems(): List<MediaItem> {
        if (visibleDirty) {
            val f = allItems.filter { it.key !in hidden && it.key !in trash }
            visibleCache = if (sortDesc) f else f.reversed()
            visibleDirty = false
        }
        return visibleCache
    }

    fun trashItems(): List<MediaItem> =
        allItems.filter { it.key in trash }.sortedByDescending { trash[it.key] ?: 0L }

    fun hiddenItems(): List<MediaItem> =
        allItems.filter { it.key in hidden && it.key !in trash }.let { if (sortDesc) it else it.reversed() }

    fun albumItems(album: CustomAlbum): List<MediaItem> {
        val byKey = allItems.associateBy { it.key }
        val got = album.keys.mapNotNull { byKey[it] }.filter { it.key !in trash }
        return if (sortDesc) got else got.reversed()
    }

    fun isFav(item: MediaItem): Boolean = when {
        item.key in favTrue -> true
        item.key in favFalse -> false
        else -> item.storeFavorite
    }

    fun setFav(item: MediaItem, value: Boolean) {
        GalleryStore.setFavorite(appCtx, item, value)
        refreshStoreState(invalidateVisible = false); favVersion++
    }

    fun smartAlbumItems(sa: SmartAlbum): List<MediaItem> {
        val labelNeedle = sa.label.lowercase()
        val personNeedle = sa.person.lowercase()
        return visibleItems().filter { item ->
            when (sa.kind) {
                "Photos" -> if (item.isVideo) return@filter false
                "Videos" -> if (!item.isVideo) return@filter false
            }
            if (sa.favOnly && !isFav(item)) return@filter false
            when (sa.screenshots) {
                -1 -> if (item.isScreenshot) return@filter false
                1 -> if (!item.isScreenshot) return@filter false
            }
            val (stars, color) = ratingOf(item)
            if (stars < sa.minStars) return@filter false
            if (sa.color >= 0 && color != sa.color) return@filter false
            if (labelNeedle.isNotBlank()) {
                val hay = (labelsForItem(item).joinToString(" ") + " " + ocrTextFor(item)).lowercase()
                if (!hay.contains(labelNeedle)) return@filter false
            }
            if (personNeedle.isNotBlank()) {
                val matches = people.any { p ->
                    personDisplayName(p).lowercase() == personNeedle && p.items.any { it.key == item.key }
                }
                if (!matches) return@filter false
            }
            true
        }
    }

    fun createSmartAlbum(sa: SmartAlbum) {
        val list = smartAlbums.toMutableList()
        val idx = list.indexOfFirst { it.name == sa.name }
        if (idx >= 0) list[idx] = sa else list += sa
        GalleryStore.saveSmartAlbums(appCtx, list)
        smartAlbums = GalleryStore.smartAlbums(appCtx)
    }

    fun deleteSmartAlbum(name: String) {
        val list = smartAlbums.filter { it.name != name }
        GalleryStore.saveSmartAlbums(appCtx, list)
        smartAlbums = GalleryStore.smartAlbums(appCtx)
    }

    fun setAlbumCover(albumName: String, itemKey: String) {
        GalleryStore.setAlbumCover(appCtx, albumName, itemKey)
        albumCoverVersion++
    }

    /** Batch rename with {n} (zero-padded), {date} (yyyyMMdd), {name} tokens. Own-media only; returns renamed count. */
    fun batchRename(items: List<MediaItem>, pattern: String): Int {
        if (pattern.isBlank()) return 0
        val sorted = items.sortedBy { it.dateTakenMs }
        val width = maxOf(3, sorted.size.toString().length)
        var done = 0
        sorted.forEachIndexed { idx, item ->
            if (item.isDemo || item.isVault) return@forEachIndexed
            val newBase = pattern
                .replace("{n}", (idx + 1).toString().padStart(width, '0'))
                .replace("{date}", java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date(item.dateTakenMs)))
                .replace("{name}", item.baseName)
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
            if (newBase.isBlank()) return@forEachIndexed
            val newName = if (item.extension.isNotBlank()) "$newBase.${item.extension}" else newBase
            val updated = try {
                appCtx.contentResolver.update(
                    item.uri,
                    android.content.ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, newName) },
                    null, null
                )
            } catch (_: Exception) { 0 }
            if (updated > 0) done++
        }
        return done
    }

    /** Erases all app-level data (prefs + vault files + caches). Library media files are untouched. */
    fun clearAllAppData() {
        GalleryStore.clearAllData(appCtx)
        try { ThumbCache.clear() } catch (_: Exception) {}
        refreshStoreState()
        ratings = emptyMap()
        smartAlbums = emptyList()
        albumCoverVersion++
        people = emptyList(); peopleState = "idle"
        places = emptyList(); geoLabels = emptyMap(); placesLoaded = false
        duplicateGroups = emptyList(); duplicatesState = "idle"
        ocrMap = emptyMap(); labelMap = emptyMap(); aiIndexState = "idle"
        personFavIds = emptySet()
        pinnedKeys = GalleryStore.pinnedKeys(appCtx)
        collapsedSections = GalleryStore.collapsedSections(appCtx)
        sectionOrder = GalleryStore.sectionOrder(appCtx)
        hiddenUnlocked = false; vaultUnlocked = false; vaultVersion++
        onboardingSeen = false
        reload(force = true)
    }

    fun ratingOf(item: MediaItem): Pair<Int, Int> = ratings[item.key] ?: (0 to -1)
    fun setRating(item: MediaItem, stars: Int, color: Int) {
        GalleryStore.setRating(appCtx, item.key, stars, color)
        ratings = GalleryStore.ratingsMap(appCtx)
    }

    fun vaultItems(): List<MediaItem> =
        GalleryStore.vaultEntries(appCtx).map { Vault.mediaItemFor(it) }.sortedByDescending { it.dateTakenMs }
    fun onVaultChanged() {
        vaultVersion++
        refreshStoreState()
    }

    fun setHidden(items: List<MediaItem>, hide: Boolean) {
        items.forEach { GalleryStore.setHidden(appCtx, it.key, hide) }
        refreshStoreState()
    }

    fun moveToTrash(items: List<MediaItem>, silent: Boolean = false) {
        val keys = items.map { it.key }
        GalleryStore.moveToTrash(appCtx, keys)
        refreshStoreState()
        if (!silent) showToast(if (keys.size == 1) "Moved to Recently Deleted" else "${keys.size} items moved to Recently Deleted", "Undo") {
            restoreFromTrash(keys)
        }
    }

    fun restoreFromTrash(keys: Collection<String>) {
        GalleryStore.restoreFromTrash(appCtx, keys)
        refreshStoreState()
    }

    /** iOS-style 30-day Recently Deleted expiry. Owned media deletes silently;
     *  other apps' media goes through the system consent dialog (once). */
    fun purgeExpiredTrash() {
        if (purgedOnce) return
        purgedOnce = true
        val cutoff = System.currentTimeMillis() - 30L * 24 * 3600 * 1000
        val expiredKeys = trash.filterValues { it in 1 until cutoff }.keys
        if (expiredKeys.isEmpty()) return
        val expiredItems = allItems.filter { it.key in expiredKeys }
        if (expiredItems.isEmpty()) {
            GalleryStore.removeFromTrash(appCtx, expiredKeys); refreshStoreState(); return
        }
        scope.launch {
            val needsConsent = mutableListOf<MediaItem>()
            val silentlyDeleted = mutableListOf<String>()
            withContext(Dispatchers.IO) {
                expiredItems.forEach { item ->
                    if (item.isDemo) silentlyDeleted += item.key
                    else {
                        val n = try { appCtx.contentResolver.delete(item.uri, null, null) } catch (_: Exception) { -1 }
                        if (n > 0) silentlyDeleted += item.key else needsConsent += item
                    }
                }
                if (silentlyDeleted.isNotEmpty()) GalleryStore.removeFromTrash(appCtx, silentlyDeleted)
            }
            refreshStoreState()
            if (needsConsent.isNotEmpty()) requestPermanentDelete?.invoke(needsConsent)
            else if (silentlyDeleted.isNotEmpty()) reload(force = true)
        }
    }

    fun kickNextIndex() { ensurePlaces(); ensurePeople(); ensureDuplicates(); ensureAiIndex() }

    fun ensureDuplicates() {
        if (duplicatesState == "loading" || duplicatesState == "done" || duplicatesState == "failed" || heavyIndexRunning) return
        duplicatesState = "loading"
        heavyIndexRunning = true
        scope.launch {
            try {
                val src = visibleItems().filter { !it.isVideo && !it.isDemo }
                // Default pool (not IO): keeps hash/decode work off the thumbnail IO pool
                duplicateGroups = withContext(Dispatchers.Default) { DuplicateFinder.find(appCtx, src) }
                duplicatesState = "done"
            } catch (_: Exception) {
                // terminal for this session: retrying via kickNextIndex() would loop forever
                duplicatesState = "failed"
            } finally { heavyIndexRunning = false; kickNextIndex() }
        }
    }

    /** OCR + labels index for Ask Photos, newest 250 photos, persisted across launches. */
    fun ensureAiIndex() {
        if (aiIndexState == "loading" || aiIndexState == "done" || aiIndexState == "failed" || heavyIndexRunning) return
        aiIndexState = "loading"
        heavyIndexRunning = true
        scope.launch {
            try {
            var ocr = GalleryStore.aiMap(appCtx, "ocr")
            var labels = GalleryStore.aiMap(appCtx, "lbl")
            // publish copies: the working maps keep mutating on the IO thread
            // while the UI reads ocrMap/labelMap concurrently
            ocrMap = HashMap(ocr); labelMap = HashMap(labels)
            val targets = visibleItems().filter { !it.isVideo && !it.isDemo }
                .sortedByDescending { it.dateTakenMs }.take(250)
            // Default pool (not IO): OCR decode work must not starve thumbnail loading
            withContext(Dispatchers.Default) {
                var changed = false
                var count = 0
                for (item in targets) {
                    if (item.key !in ocr) {
                        val txt = AiVision.recognizeText(appCtx, item)
                        if (txt != null) { ocr[item.key] = txt; changed = true }
                    }
                    if (item.key !in labels) {
                        val lbs = AiVision.labelsFor(appCtx, item)
                        if (lbs.isNotEmpty()) { labels[item.key] = lbs.joinToString("|"); changed = true }
                    }
                    count++
                    if (count % 15 == 0) {
                        GalleryStore.saveAiMap(appCtx, "ocr", ocr); GalleryStore.saveAiMap(appCtx, "lbl", labels)
                        withContext(Dispatchers.Main) { ocrMap = HashMap(ocr); labelMap = HashMap(labels) }
                    }
                }
                if (changed) { GalleryStore.saveAiMap(appCtx, "ocr", ocr); GalleryStore.saveAiMap(appCtx, "lbl", labels) }
            }
            ocrMap = HashMap(ocr); labelMap = HashMap(labels)
            aiIndexState = "done"
            } catch (_: Exception) {
                aiIndexState = "failed"
            } finally { heavyIndexRunning = false; kickNextIndex() }
        }
    }

    fun ocrTextFor(item: MediaItem): String = ocrMap[item.key] ?: ""
    fun labelsForItem(item: MediaItem): List<String> =
        labelMap[item.key]?.split("|")?.filter { it.isNotBlank() } ?: emptyList()

    fun createAlbum(name: String, keys: List<String>) {
        val list = GalleryStore.albums(appCtx)
        val existing = list.firstOrNull { it.name == name }
        if (existing == null) list += CustomAlbum(name, keys.toMutableList())
        else keys.forEach { if (it !in existing.keys) existing.keys += it }
        GalleryStore.saveAlbums(appCtx, list); albums = GalleryStore.albums(appCtx)
    }

    fun renameAlbum(oldName: String, newName: String) {
        val list = GalleryStore.albums(appCtx)
        list.firstOrNull { it.name == oldName }?.let { val idx = list.indexOf(it); list[idx] = it.copy(name = newName) }
        GalleryStore.saveAlbums(appCtx, list); albums = GalleryStore.albums(appCtx)
    }

    fun deleteAlbum(name: String) {
        val list = GalleryStore.albums(appCtx).filter { it.name != name }
        GalleryStore.saveAlbums(appCtx, list); albums = GalleryStore.albums(appCtx)
    }

    fun setAlbumShared(name: String, shared: Boolean) {
        val list = GalleryStore.albums(appCtx)
        list.firstOrNull { it.name == name }?.shared = shared
        GalleryStore.saveAlbums(appCtx, list); albums = GalleryStore.albums(appCtx)
    }

    fun addKeysToAlbum(name: String, keys: List<String>) {
        GalleryStore.addToAlbum(appCtx, name, keys)
        albums = GalleryStore.albums(appCtx)
    }

    // settings setters
    fun applyAppearance(v: String) { appearance = v; GalleryStore.setAppearance(appCtx, v); onThemeChanged(v, glassTint) }
    fun applyGlassTint(v: Float) { glassTint = v.coerceIn(0f, 1f); GalleryStore.setGlassTint(appCtx, v); onThemeChanged(appearance, glassTint) }
    fun setGridColumns(v: Int) { gridCols = v.coerceIn(2, 6); GalleryStore.setGridColumns(appCtx, gridCols) }
    fun applySortDesc(v: Boolean) { sortDesc = v; GalleryStore.setSortNewestFirst(appCtx, v); visibleDirty = true }
    fun applyShowHiddenAlbum(v: Boolean) { showHiddenAlbum = v; GalleryStore.setShowHiddenAlbum(appCtx, v) }
    fun applyLibraryFilter(v: String) { libraryFilter = v; GalleryStore.setLibraryFilter(appCtx, v) }
    fun applyGrouping(v: String) { grouping = v; GalleryStore.setGrouping(appCtx, v) }

    // navigation
    fun openViewer(list: List<MediaItem>, index: Int, fromTrash: Boolean = false) {
        if (list.isEmpty()) return
        viewerItems = list; viewerIndex = index.coerceIn(0, list.lastIndex); viewerFromTrash = fromTrash
    }
    fun closeViewer() { viewerItems = null; requestCloseViewer = 0 }
    fun openDetail(title: String, subtitle: String, items: List<MediaItem>, kind: String) {
        detailTitle = title; detailSubtitle = subtitle; detailItems = items; detailKind = kind; detailActive = true
        detailPersonId = if (kind == "person") people.firstOrNull { p -> p.items.map { it.key }.toSet() == items.map { it.key }.toSet() || (p.items.firstOrNull()?.key == items.firstOrNull()?.key) }?.id else null
    }
    fun closeDetail() { detailActive = false; detailItems = emptyList(); detailTitle = ""; detailSubtitle = ""; detailKind = "" }
    fun startSlideshow(items: List<MediaItem>, title: String) {
        if (items.isEmpty()) { showToast("No photos to play"); return }
        slideshowItems = items; slideshowTitle = title
    }
    fun stopSlideshow() { slideshowItems = null; slideshowTitle = "" }

    fun showToast(message: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        toastMessage = message; toastActionLabel = actionLabel; toastAction = action; toastKey++
    }

    // people
    fun ensurePeople() {
        if (peopleState == "loading" || peopleState == "done" || peopleState == "failed" || heavyIndexRunning) return
        peopleState = "loading"
        heavyIndexRunning = true
        scope.launch {
            try {
            val src = visibleItems()
            // Default dispatcher (CPU pool): face detection must not compete with
            // thumbnail decoding on the IO pool while the user is scrolling.
            val hits = withContext(Dispatchers.Default) { FaceClusterer.detect(appCtx, src) }
            var clusters = withContext(Dispatchers.Default) { FaceClusterer.cluster(hits) }
            // removed people stay removed; stored merges re-apply after every rescan
            val removedCovers = GalleryStore.personRemovedCovers(appCtx)
            clusters = clusters.filter { it.cover.key !in removedCovers }
            val merges = GalleryStore.personMerges(appCtx)
            if (merges.isNotEmpty()) {
                val byId = clusters.associateBy { it.id }.toMutableMap()
                val merged = mutableListOf<PersonCluster>()
                val mergedIndexById = mutableMapOf<String, Int>()
                val consumed = mutableSetOf<String>()
                for (c in clusters) {
                    if (c.id in consumed) continue
                    var targetId = c.id
                    val seen = mutableSetOf<String>()
                    while (merges[targetId] != null && seen.add(targetId)) targetId = merges[targetId]!!
                    if (targetId != c.id && byId[targetId] != null) {
                        val dst = byId[targetId]!!
                        val allItems = (dst.items + c.items).distinctBy { it.key }
                        val cover = if (c.items.size > dst.items.size) c.cover else dst.cover
                        // Chain merges (A->B, B->C) must fold into the already-merged
                        // entry for C instead of creating a second cluster with id C
                        // (duplicate ids break keyed lists in the People UI).
                        val existingIdx = mergedIndexById[targetId]
                        if (existingIdx != null) {
                            val prev = merged[existingIdx]
                            merged[existingIdx] = prev.copy(
                                items = (prev.items + c.items).distinctBy { it.key },
                                cover = cover
                            )
                        } else {
                            mergedIndexById[targetId] = merged.size
                            merged += dst.copy(items = allItems, cover = cover)
                        }
                        consumed += c.id; consumed += targetId
                    } else {
                        mergedIndexById[c.id] = merged.size
                        merged += c; consumed += c.id
                    }
                }
                clusters = merged
            }
            clusters.forEach { c ->
                val saved = GalleryStore.personName(appCtx, c.id)
                if (saved.isNotBlank()) c.displayName = saved
            }
            personFavIds = GalleryStore.personFavIds(appCtx)
            people = clusters.sortedWith(compareByDescending<PersonCluster> { it.id in personFavIds }.thenByDescending { it.items.size })
            try {
                GalleryStore.setWidgetPeople(
                    appCtx,
                    people.take(4).map { p ->
                        (GalleryStore.personName(appCtx, p.id).ifBlank { p.displayName.ifBlank { "Person" } }) to p.cover.uri.toString()
                    }
                )
            } catch (_: Exception) {}
            peopleState = "done"
            } catch (_: Exception) {
                peopleState = "failed"
            } finally { heavyIndexRunning = false; kickNextIndex() }
        }
    }
    fun forcePeople() { peopleState = "idle"; ensurePeople() }
    // Plain (non-state) cache: personDisplayName is called during composition for
    // every person row — a SharedPreferences read per row per recomposition was
    // measurable jank in People/Search lists. Written once per id, updated on rename.
    private val personNameCache = mutableMapOf<String, String>()
    fun personDisplayName(person: PersonCluster): String {
        val saved = personNameCache[person.id]
            ?: GalleryStore.personName(appCtx, person.id).also { personNameCache[person.id] = it }
        if (saved.isNotBlank()) return saved
        if (person.displayName.isNotBlank()) return person.displayName
        val idx = people.indexOfFirst { it.id == person.id }
        return "Person ${(if (idx < 0) 1 else idx + 1)}"
    }
    fun nameCurrentDetailPerson(name: String) {
        val id = detailPersonId ?: return
        GalleryStore.setPersonName(appCtx, id, name)
        personNameCache[id] = name
        people = people.map { if (it.id == id) it.copy(displayName = name) else it }
        detailTitle = name
    }

    fun setPersonFavorite(person: PersonCluster, fav: Boolean) {
        GalleryStore.setPersonFav(appCtx, person.id, fav)
        personFavIds = GalleryStore.personFavIds(appCtx)
        people = people.sortedWith(compareByDescending<PersonCluster> { it.id in personFavIds }.thenByDescending { it.items.size })
    }

    fun removeCurrentPerson() {
        val id = detailPersonId ?: return
        val person = people.firstOrNull { it.id == id } ?: return
        GalleryStore.removePersonCover(appCtx, person.cover.key)
        people = people.filter { it.id != id }
    }

    fun mergeCurrentPersonInto(target: PersonCluster) {
        val srcId = detailPersonId ?: return
        if (srcId == target.id) return
        GalleryStore.putPersonMerge(appCtx, srcId, target.id)
        val src = people.firstOrNull { it.id == srcId }
        if (src == null) return
        people = people.map { p ->
            if (p.id == target.id) p.copy(items = (p.items + src.items).distinctBy { it.key })
            else p
        }.filter { it.id != srcId }
        detailItems = people.firstOrNull { it.id == target.id }?.items ?: detailItems
        detailPersonId = target.id
        detailTitle = personDisplayName(target)
    }

    // places / geo
    fun ensurePlaces() {
        if (placesLoaded || heavyIndexRunning) return
        placesLoaded = true
        heavyIndexRunning = true
        scope.launch {
            try {
            val cached = GalleryStore.latLonCache(appCtx)
            var items = allItems
            val updated = withContext(Dispatchers.IO) {
                val list = items.toMutableList()
                var changed = false
                // Pass 1 (cheap, no file IO): apply previously cached GPS to every photo.
                for (i in list.indices) {
                    val it = list[i]
                    if (it.isVideo || it.isDemo || it.lat != null) continue
                    val c = cached[it.key]
                    if (c != null && !(c.first == 0.0 && c.second == 0.0)) { list[i] = it.copy(lat = c.first, lon = c.second); changed = true }
                }
                // Pass 2 (budgeted file IO): EXIF-read at most the newest 300 photos
                // per pass instead of every photo in the library, so thumbnails
                // are never starved by the Places scan.
                var budget = 300
                val pendingLatLon = mutableMapOf<String, Pair<Double, Double>>()
                for (i in list.indices) {
                    if (budget <= 0) break
                    val it = list[i]
                    if (it.isVideo || it.isDemo || it.lat != null || it.isScreenshot) continue
                    budget--
                    val ll = PhotoRepository.exifLatLon(appCtx, it)
                    if (ll != null) { pendingLatLon[it.key] = ll; list[i] = it.copy(lat = ll.first, lon = ll.second); changed = true }
                }
                // one whole-set write for the whole pass instead of one per photo
                if (pendingLatLon.isNotEmpty()) GalleryStore.putLatLons(appCtx, pendingLatLon)
                list
            }
            if (updated != items) { allItems = updated; items = updated; visibleDirty = true }
            places = computePlaces(items)
            // geocode labels for the biggest groups
            val labels = withContext(Dispatchers.IO) {
                val out = mutableMapOf<String, String>()
                places.take(14).forEach { p ->
                    val label = try {
                        val results = android.location.Geocoder(appCtx).getFromLocation(p.lat, p.lon, 1)
                        val a = results?.firstOrNull()
                        listOfNotNull(a?.locality, a?.adminArea, a?.countryName).firstOrNull { it.isNotBlank() } ?: ""
                    } catch (_: Exception) { "" }
                    if (label.isNotBlank()) out[placeKey(p.lat, p.lon)] = label
                }
                out
            }
            if (labels.isNotEmpty()) geoLabels = geoLabels + labels
            } catch (_: Exception) {
                // placesLoaded stays true: Places remain unavailable this session
                // instead of crashing or retry-looping via kickNextIndex()
            } finally { heavyIndexRunning = false; kickNextIndex() }
        }
    }

    private fun placeKey(lat: Double, lon: Double): String = "${(lat * 2).roundToInt()},${(lon * 2).roundToInt()}"

    fun computePlaces(items: List<MediaItem>): List<PlaceGroup> {
        val geo = items.filter { it.lat != null && it.lon != null && !(it.lat == 0.0 && it.lon == 0.0) }
        return geo.groupBy { placeKey(it.lat!!, it.lon!!) }.map { (_, group) ->
            val lat = group.map { it.lat!! }.average(); val lon = group.map { it.lon!! }.average()
            PlaceGroup(geoLabels[placeKey(lat, lon)] ?: "%.2f, %.2f".format(lat, lon), lat, lon, group)
        }.sortedByDescending { it.items.size }
    }

    fun placeLabel(place: PlaceGroup): String = geoLabels[placeKey(place.lat, place.lon)] ?: place.label
    fun placeLabelFor(item: MediaItem, lat: Double? = item.lat, lon: Double? = item.lon): String {
        if (lat == null || lon == null) return ""
        return geoLabels[placeKey(lat, lon)] ?: ""
    }
}

// ---------------------------------------------------------------- activity

class MainActivity : ComponentActivity() {
    private var appearanceState by mutableStateOf("System")
    private var glassTintState by mutableFloatStateOf(0.5f)
    private var incomingUris by mutableStateOf<List<Uri>>(emptyList())
    private var incomingSeq by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appearanceState = GalleryStore.appearance(this)
        glassTintState = GalleryStore.glassTint(this)
        applyBarStyle(appearanceState)
        incomingUris = parseIncomingUris(intent)
        setContent {
            GaneshGalleryTheme(appearanceMode = appearanceState, glassTint = glassTintState) {
                GalleryApp(
                    initialUris = incomingUris, incomingSeq = incomingSeq,
                    onThemeChanged = { mode, tint ->
                        appearanceState = mode; glassTintState = tint; applyBarStyle(mode)
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // singleTop: VIEW/SEND intents arriving while the app is already running
        // land here, not in onCreate — without this they were silently ignored.
        // The seq bump forces re-processing even for the same URI shared twice.
        incomingUris = parseIncomingUris(intent)
        incomingSeq++
    }

    private fun applyBarStyle(mode: String) {
        val wantDark = when (mode) {
            "Dark" -> true; "Light" -> false
            else -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        if (wantDark) enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        ) else enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK)
        )
    }

    companion object {
        @Suppress("DEPRECATION")
        fun parseIncomingUris(intent: Intent?): List<Uri> {
            if (intent == null) return emptyList()
            val uris = when (intent.action) {
                Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
                Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.toList() ?: emptyList()
                Intent.ACTION_VIEW -> listOfNotNull(intent.data)
                else -> emptyList()
            }
            // Only content:// URIs: file:// paths supplied by other apps/browsers
            // must never be opened by this app (arbitrary local file access).
            // Cap the count so a hostile sender can't flood the picked-items store.
            return uris.filter { it.scheme == "content" }.take(50)
        }
    }
}

// ---------------------------------------------------------------- app root

@Composable
fun GalleryApp(initialUris: List<Uri>, incomingSeq: Int = 0, onThemeChanged: (String, Float) -> Unit) {
    val ctx = LocalContext.current
    val ctrl = remember { GalleryController(ctx.applicationContext, onThemeChanged) }

    // permissions
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        ctrl.hasAccess = PhotoRepository.hasReadAccess(ctx)
        ctrl.reload(force = true)
    }
    ctrl.requestPermission = { permissionLauncher.launch(PhotoRepository.requiredPermissions()) }

    // photo picker (works without broad library access)
    val pickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { u ->
                try { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            }
            GalleryStore.addPicked(ctx, uris)
            ctrl.showToast("${uris.size} photo(s) added to your library")
            ctrl.reload(force = true)
        }
    }
    ctrl.requestPickPhotos = {
        pickLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
    }

    // permanent delete via system consent dialog (API 30+)
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        ctrl.reload(force = true)
    }
    ctrl.requestPermanentDelete = { items ->
        ctrl.scope.launch {
            val real = items.filter { !it.isDemo }
            var handled = false
            if (Build.VERSION.SDK_INT >= 30 && real.isNotEmpty()) {
                try {
                    val sender = MediaStore.createDeleteRequest(ctx.contentResolver, real.map { it.uri })
                    deleteLauncher.launch(androidx.activity.result.IntentSenderRequest.Builder(sender).build())
                    handled = true
                } catch (_: Exception) {}
            }
            if (!handled) {
                withContext(Dispatchers.IO) {
                    real.forEach { try { ctx.contentResolver.delete(it.uri, null, null) } catch (_: Exception) {} }
                    GalleryStore.removeFromTrash(ctx, items.map { it.key })
                }
                ctrl.reload(force = true)
                Toast.makeText(ctx, "Deleted permanently", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // hidden album unlock (device credential)
    val unlockLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == android.app.Activity.RESULT_OK) { ctrl.hiddenUnlocked = true; ctrl.vaultUnlocked = true }
        else Toast.makeText(ctx, "Hidden album stays locked", Toast.LENGTH_SHORT).show()
    }
    ctrl.requestUnlock = {
        val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km == null || !km.isKeyguardSecure) ctrl.hiddenUnlocked = true
        else {
            val intent = km.createConfirmDeviceCredentialIntent("Unlock Hidden Album", "Confirm your screen lock to view hidden photos.")
            if (intent != null) unlockLauncher.launch(intent) else ctrl.hiddenUnlocked = true
        }
    }

    LaunchedEffect(initialUris, incomingSeq) {
        PhotosWidgetProvider.requestUpdateAll(ctx)
        ctrl.hasAccess = PhotoRepository.hasReadAccess(ctx)
        if (initialUris.isNotEmpty()) {
            val resolved = withContext(Dispatchers.IO) { initialUris.mapNotNull { PhotoRepository.itemForUri(ctx, it) } }
            ctrl.externalItems = resolved
            ctrl.reload(force = true)
            if (resolved.isNotEmpty()) { delay(350); ctrl.openViewer(resolved, 0) }
        } else {
            ctrl.reload(force = true)
        }
    }

    // refresh when returning / when MediaStore changes
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, ctrl) {
        var first = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (first) first = false
                else {
                    // Only reload when access actually changed. Real library changes
                    // arrive via the MediaStore observer below; reloading the whole
                    // library on every resume made returning to the app feel slow.
                    val now = PhotoRepository.hasReadAccess(ctx)
                    if (now != ctrl.hasAccess) { ctrl.hasAccess = now; ctrl.reload(force = true) }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(ctrl) {
        val handler = Handler(Looper.getMainLooper())
        var pending: Runnable? = null
        val observer = object : android.database.ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                pending?.let { handler.removeCallbacks(it) }
                val r = Runnable { ctrl.reload(force = true) }
                pending = r; handler.postDelayed(r, 700)
            }
        }
        try {
            ctx.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
            ctx.contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        } catch (_: Exception) {}
        onDispose {
            pending?.let { handler.removeCallbacks(it) }
            try { ctx.contentResolver.unregisterContentObserver(observer) } catch (_: Exception) {}
        }
    }

    // Single prioritized back handler. Multiple BackHandlers dispatch LIFO
    // (last registered wins), which let the viewer handler steal Back from
    // tool screens opened over the viewer (markup/cleanup/AI tools/video
    // edit/slideshow). Priority here mirrors the when{} visual precedence
    // below. Screen-local handlers (editor discard-confirm, sheets, dialogs,
    // preview overlay) register later and still win over this one.
    val backEnabled = ctrl.slideshowItems != null || ctrl.markupItem != null || ctrl.cleanupItem != null ||
        ctrl.splashItem != null || ctrl.skyItem != null || ctrl.hueItem != null || ctrl.smartCropItem != null ||
        ctrl.parallaxItem != null || ctrl.textItem != null || ctrl.videoEditItem != null || ctrl.collageItems != null ||
        ctrl.memoryEditItems != null || (ctrl.editingItem == null && ctrl.viewerItems != null) ||
        (ctrl.viewerItems == null && ctrl.detailActive) ||
        (ctrl.showSettings && ctrl.viewerItems == null && !ctrl.detailActive)
    BackHandler(enabled = backEnabled) {
        when {
            ctrl.slideshowItems != null -> ctrl.stopSlideshow()
            ctrl.markupItem != null -> ctrl.markupItem = null
            ctrl.cleanupItem != null -> ctrl.cleanupItem = null
            ctrl.splashItem != null -> ctrl.splashItem = null
            ctrl.skyItem != null -> ctrl.skyItem = null
            ctrl.hueItem != null -> ctrl.hueItem = null
            ctrl.smartCropItem != null -> ctrl.smartCropItem = null
            ctrl.parallaxItem != null -> ctrl.parallaxItem = null
            ctrl.textItem != null -> ctrl.textItem = null
            ctrl.videoEditItem != null -> ctrl.videoEditItem = null
            ctrl.collageItems != null -> ctrl.collageItems = null
            ctrl.memoryEditItems != null -> ctrl.memoryEditItems = null
            ctrl.viewerItems != null -> ctrl.requestCloseViewer++
            ctrl.detailActive -> ctrl.closeDetail()
            ctrl.showSettings -> ctrl.showSettings = false
        }
    }

    val palette = LocalIosPalette.current
    var lastViewerItems by remember { mutableStateOf<List<MediaItem>?>(null) }
    LaunchedEffect(ctrl.viewerItems) {
        val v = ctrl.viewerItems
        if (v != null) lastViewerItems = v
        else { delay(280); lastViewerItems = null }
    }
    // Library photos sit behind the status bar (image 2): white status icons there,
    // normal light/dark icons on every other screen.
    LaunchedEffect(ctrl.tab, ctrl.detailActive, ctrl.viewerItems, ctrl.slideshowItems, palette.isDark) {
        val activity = ctx as? ComponentActivity ?: return@LaunchedEffect
        val overPhotos = ctrl.tab == "Library" && !ctrl.detailActive && ctrl.viewerItems == null && ctrl.slideshowItems == null && ctrl.editingItem == null
        if (overPhotos || palette.isDark) {
            activity.enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            )
        } else {
            activity.enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK),
                navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK)
            )
        }
    }
    val hazeState = remember { HazeState() }
    val isTv = remember {
        (ctx.getSystemService(android.app.UiModeManager::class.java)?.currentModeType
            ?: android.content.res.Configuration.UI_MODE_TYPE_NORMAL) ==
            android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
    }
    LiquidGlassAmbientBackground(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
        when {
            isTv -> TvSlideshowScreen(ctrl)
            !ctrl.onboardingSeen -> OnboardingScreen(ctrl)
            ctrl.slideshowItems != null -> SlideshowScreen(ctrl)
            ctrl.markupItem != null -> MarkupScreen(ctrl, ctrl.markupItem!!)
            ctrl.cleanupItem != null -> CleanupScreen(ctrl, ctrl.cleanupItem!!)
            ctrl.splashItem != null -> ColorSplashScreen(ctrl, ctrl.splashItem!!)
            ctrl.skyItem != null -> SkyReplaceScreen(ctrl, ctrl.skyItem!!)
            ctrl.hueItem != null -> HueShiftScreen(ctrl, ctrl.hueItem!!)
            ctrl.smartCropItem != null -> SmartCropScreen(ctrl, ctrl.smartCropItem!!)
            ctrl.parallaxItem != null -> ParallaxScreen(ctrl, ctrl.parallaxItem!!)
            ctrl.textItem != null -> TextTranslateScreen(ctrl, ctrl.textItem!!)
            ctrl.videoEditItem != null -> VideoEditScreen(ctrl, ctrl.videoEditItem!!)
            ctrl.collageItems != null -> CollageScreen(ctrl, ctrl.collageItems!!)
            ctrl.memoryEditItems != null -> MemoryEditScreen(ctrl, ctrl.memoryEditItems!!, ctrl.memoryEditTitle)
            ctrl.editingItem != null -> EditScreen(ctrl, ctrl.editingItem!!)
            ctrl.viewerItems != null || lastViewerItems != null -> {
                androidx.compose.animation.AnimatedVisibility(
                    visible = ctrl.viewerItems != null,
                    enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) +
                        androidx.compose.animation.scaleIn(initialScale = 0.93f, animationSpec = androidx.compose.animation.core.spring()),
                    exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)) +
                        androidx.compose.animation.scaleOut(targetScale = 0.95f, animationSpec = androidx.compose.animation.core.tween(200)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    lastViewerItems?.let { ViewerScreen(ctrl, it) }
                }
            }
            ctrl.detailActive -> Box(Modifier.fillMaxSize().statusBarsPadding()) { DetailScreen(ctrl) }
            ctrl.showSettings -> Box(Modifier.fillMaxSize().background(palette.background).statusBarsPadding()) { SettingsScreen(ctrl) }
            else -> {
                Box(Modifier.fillMaxSize()) {
                    Column(
                        if (ctrl.tab == "Library") Modifier.fillMaxSize()
                        else Modifier.fillMaxSize().statusBarsPadding()
                    ) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            when (ctrl.tab) {
                                "Collections" -> CollectionsScreen(ctrl)
                                "Search" -> SearchScreen(ctrl)
                                else -> LibraryScreen(ctrl)
                            }
                        }
                    }
                }
            }
        }
        }
        if (ctrl.onboardingSeen && ctrl.viewerItems == null && lastViewerItems == null && ctrl.slideshowItems == null &&
            ctrl.editingItem == null && ctrl.markupItem == null && ctrl.cleanupItem == null &&
            ctrl.splashItem == null && ctrl.skyItem == null && ctrl.hueItem == null && ctrl.smartCropItem == null && ctrl.parallaxItem == null && ctrl.textItem == null &&
            ctrl.videoEditItem == null && ctrl.collageItems == null && ctrl.memoryEditItems == null &&
            !ctrl.detailActive && !ctrl.showSettings
        ) {
            FloatingTabBar(ctrl, Modifier.align(Alignment.BottomCenter), hazeState)
        }
        ctrl.toastMessage?.let { msg ->
            key(ctrl.toastKey) {
                GlassToast(msg, ctrl.toastActionLabel, ctrl.toastAction) {
                    ctrl.toastMessage = null; ctrl.toastActionLabel = null; ctrl.toastAction = null
                }
            }
        }
    }
}

@Composable
fun FloatingTabBar(ctrl: GalleryController, modifier: Modifier = Modifier, hazeState: HazeState? = null) {
    val palette = LocalIosPalette.current
    val haptic = LocalHapticFeedback.current
    // Backdrop blur re-renders every scroll frame; smaller radius on low-RAM devices.
    val tabBlurR = if (isLowRamDevice(ctrl.appCtx)) 10.dp else 16.dp
    @Composable fun DarkCircle(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, active: Boolean, onClick: () -> Unit) {
        Box(
            Modifier.size(50.dp).clip(CircleShape)
                .then(
                    if (hazeState != null && !ctrl.libraryScrolling) Modifier.hazeEffect(hazeState) { this.blurRadius = tabBlurR; this.backgroundColor = Color(0xFF17171C).copy(alpha = 0.72f); this.tints = listOf(dev.chrisbanes.haze.HazeTint(this.backgroundColor)) }
                    else Modifier.background(Color(0xFF17171C).copy(alpha = 0.78f))
                )
                .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                .clickable { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() },
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = desc, tint = if (active) Color(0xFF409CFF) else Color.White, modifier = Modifier.size(24.dp))
        }
    }
    if (ctrl.tab == "Library") {
        // image 2 bar: [library icon] ( Years | Months | All ) [search]
        Row(
            modifier.navigationBarsPadding().padding(bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DarkCircle(Icons.Filled.PhotoLibrary, "Library / Collections", active = true) {
                // tapping the library button again opens Collections, like iOS Photos
                ctrl.tab = "Collections"
            }
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .then(
                        if (hazeState != null && !ctrl.libraryScrolling) Modifier.hazeEffect(hazeState) { this.blurRadius = tabBlurR; this.backgroundColor = Color(0xFF17171C).copy(alpha = 0.72f); this.tints = listOf(dev.chrisbanes.haze.HazeTint(this.backgroundColor)) }
                        else Modifier.background(Color(0xFF17171C).copy(alpha = 0.78f))
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(50))
                    .padding(4.dp)
            ) {
                val segOptions = listOf("Years", "Months", "All")
                val segWidths = listOf(64.dp, 76.dp, 52.dp)
                val selIdx = segOptions.indexOf(ctrl.grouping).coerceAtLeast(0)
                val indOffset by androidx.compose.animation.core.animateDpAsState(
                    segWidths.take(selIdx).fold(0.dp) { a, b -> a + b }, spring(), label = "segOff"
                )
                val indWidth by androidx.compose.animation.core.animateDpAsState(segWidths[selIdx], spring(), label = "segW")
                Box(
                    Modifier.offset(x = indOffset).width(indWidth).height(38.dp)
                        .clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.24f))
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    segOptions.forEachIndexed { idx, opt ->
                        val sel = ctrl.grouping == opt
                        val textColor by animateColorAsState(
                            if (sel) Color.White else Color.White.copy(alpha = 0.72f), spring(), label = "segTxt"
                        )
                        Box(
                            Modifier.width(segWidths[idx])
                                .clickable { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); ctrl.applyGrouping(opt) }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(opt, color = textColor, fontSize = 13.sp, maxLines = 1, softWrap = false,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
            DarkCircle(Icons.Outlined.Search, "Search", active = false) { ctrl.tab = "Search" }
        }
    } else {
        // Collections / Search: light glass tab pill (Library | Collections) + detached search circle
        val tabs = listOf(
            Triple("Library", Icons.Filled.PhotoLibrary, "Library"),
            Triple("Collections", Icons.Filled.Collections, "Collections")
        )
        Row(
            modifier.navigationBarsPadding().padding(bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier.shadow(10.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50))
                    .then(
                        if (hazeState != null && !ctrl.libraryScrolling) Modifier.hazeEffect(hazeState) { this.blurRadius = tabBlurR; this.backgroundColor = palette.surfaceElevated.copy(alpha = 0.85f); this.tints = listOf(dev.chrisbanes.haze.HazeTint(this.backgroundColor)) }
                        else Modifier.background(palette.surfaceElevated.copy(alpha = 0.92f))
                    )
                    .border(1.dp, palette.glassBorderHighlight, RoundedCornerShape(50))
                    .padding(5.dp)
            ) {
                val selIdx = tabs.indexOfFirst { it.first == ctrl.tab }
                val indOff by androidx.compose.animation.core.animateDpAsState(
                    if (selIdx < 0) 0.dp else (selIdx * 82).dp, spring(), label = "tabOff"
                )
                val indW by androidx.compose.animation.core.animateDpAsState(
                    if (selIdx < 0) 0.dp else 82.dp, spring(), label = "tabW"
                )
                Box(
                    Modifier.offset(x = indOff).width(indW).height(49.dp)
                        .clip(RoundedCornerShape(50)).background(palette.blue.copy(alpha = 0.16f))
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    tabs.forEach { (id, icon, label) ->
                        val sel = ctrl.tab == id
                        val iconScale by animateFloatAsState(if (sel) 1.12f else 1f, spring(), label = "tabIconScale")
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.width(82.dp)
                                .clickable { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); ctrl.tab = id }
                                .padding(vertical = 7.dp, horizontal = 4.dp)
                        ) {
                            Icon(
                                icon, contentDescription = label,
                                tint = if (sel) palette.blue else palette.textSecondary,
                                modifier = Modifier.size(22.dp).graphicsLayer { scaleX = iconScale; scaleY = iconScale }
                            )
                            Text(label, color = if (sel) palette.blue else palette.textSecondary, fontSize = 10.sp, maxLines = 1, softWrap = false,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
            val searchActive = ctrl.tab == "Search"
            Box(
                Modifier.size(54.dp).shadow(10.dp, CircleShape).clip(CircleShape)
                    .then(
                        if (hazeState != null && !ctrl.libraryScrolling) Modifier.hazeEffect(hazeState) { this.blurRadius = tabBlurR; this.backgroundColor = if (searchActive) palette.blue.copy(alpha = 0.45f) else palette.surfaceElevated.copy(alpha = 0.85f) } else Modifier.background(if (searchActive) palette.blue.copy(alpha = 0.18f) else palette.surfaceElevated.copy(alpha = 0.92f))
                    )
                    .border(1.dp, palette.glassBorderHighlight, CircleShape)
                    .clickable { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); ctrl.tab = "Search" },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Search, contentDescription = "Search",
                    tint = if (searchActive) palette.blue else palette.textPrimary, modifier = Modifier.size(23.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- TV slideshow

@Composable
fun TvSlideshowScreen(ctrl: GalleryController) {
    val ctx = LocalContext.current
    val items = remember(ctrl.allItems, ctrl.favVersion) { ctrl.visibleItems() }
    var index by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(true) }
    LaunchedEffect(index, playing) {
        if (playing && items.isNotEmpty()) {
            delay(5000)
            index = (index + 1) % items.size
        }
    }
    val item = items.getOrNull(index.coerceIn(0, maxOf(0, items.lastIndex)))
    var bmp by remember(item?.key) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(item?.key) {
        val it = item
        if (it != null) bmp = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, it, 1920) }
    }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    androidx.activity.compose.BackHandler { (ctx as? android.app.Activity)?.finish() }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(focusRequester).focusable()
            .onKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (ev.key) {
                    Key.DirectionRight -> { if (items.isNotEmpty()) index = (index + 1) % items.size; true }
                    Key.DirectionLeft -> { if (items.isNotEmpty()) index = (index - 1 + items.size) % items.size; true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { playing = !playing; true }
                    else -> false
                }
            }
    ) {
        val b = bmp
        if (b != null) {
            Image(b.asImageBitmap(), contentDescription = item?.displayName, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            androidx.compose.material3.CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
        }
        Column(Modifier.align(Alignment.BottomStart).padding(36.dp)) {
            Text(item?.let { fmtDate(it.dateTakenMs) } ?: "", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                if (items.isEmpty()) "No photos" else "${index + 1} of ${items.size}  •  ◀ ▶ browse  •  OK ${if (playing) "pause" else "play"}",
                color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp
            )
        }
    }
}

// ---------------------------------------------------------------- onboarding

@Composable
fun OnboardingScreen(ctrl: GalleryController) {
    val palette = LocalIosPalette.current
    var page by remember { mutableIntStateOf(0) }
    fun finish() {
        ctrl.onboardingSeen = true
        GalleryStore.setOnboardingSeen(ctrl.appCtx, true)
    }
    val pages = listOf(
        Triple(Icons.Filled.AutoAwesome, "Your photos, beautifully organized", "Memories, people, places and albums — built automatically on your device. Nothing leaves your phone."),
        Triple(Icons.Filled.Lock, "Private by design", "Face detection, search and editing all run on-device. Your hidden vault is encrypted with a key that never leaves this phone."),
        Triple(Icons.Filled.PhotoLibrary, "Access your library", "Allow full access for the complete experience, or pick just a few photos. You can change this anytime in Settings.")
    )
    Box(Modifier.fillMaxSize().background(palette.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 28.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (page < pages.lastIndex) {
                    Text(
                        "Skip", color = palette.blue, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(CircleShape).clickable { finish() }.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                val (icon, title, body) = pages[page]
                LiquidGlassCircleButton(onClick = {}, size = 88.dp) {
                    Icon(icon, contentDescription = null, tint = palette.blue, modifier = Modifier.size(42.dp))
                }
                Spacer(Modifier.height(26.dp))
                Text("Photos", color = palette.textPrimary, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text("GANESH GALLERY", color = palette.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                Spacer(Modifier.height(30.dp))
                Text(title, color = palette.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                Text(body, color = palette.textSecondary, fontSize = 16.sp, lineHeight = 23.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pages.indices.forEach { i ->
                    Box(
                        Modifier.size(if (i == page) 10.dp else 7.dp).clip(CircleShape)
                            .background(if (i == page) palette.blue else palette.separator)
                    )
                }
            }
            Spacer(Modifier.height(26.dp))
            if (page < pages.lastIndex) {
                LiquidGlassPillButton(
                    onClick = { page++ }, tintColor = palette.blue,
                    modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 16.dp)
                ) { Text("Continue", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
            } else {
                LiquidGlassPillButton(
                    onClick = { finish(); ctrl.requestPermission?.invoke() }, tintColor = palette.blue,
                    modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 16.dp)
                ) { Text("Allow Photo Access", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.height(12.dp))
                LiquidGlassPillButton(
                    onClick = { finish(); ctrl.requestPickPhotos?.invoke() },
                    modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 16.dp)
                ) { Text("Pick Photos…", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Explore with sample photos", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.CenterHorizontally).clip(CircleShape).clickable { finish() }.padding(10.dp)
                )
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

// ---------------------------------------------------------------- settings

@Composable
fun SettingsScreen(ctrl: GalleryController) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val settingsScope = rememberCoroutineScope()
    var tintPct by remember { mutableFloatStateOf(ctrl.glassTint * 100f) }
    var davUrl by remember { mutableStateOf(GalleryStore.webDavUrl(ctx)) }
    var davUser by remember { mutableStateOf(GalleryStore.webDavUser(ctx)) }
    var davPass by remember { mutableStateOf(GalleryStore.webDavPassword(ctx)) }
    var davBusy by remember { mutableStateOf(false) }
    var davProgress by remember { mutableFloatStateOf(0f) }
    var davText by remember { mutableStateOf("") }
    var davCancelled by remember { mutableStateOf(false) }
    var showPrivacy by remember { mutableStateOf(false) }
    var showClearData by remember { mutableStateOf(false) }
    var dailyWp by remember { mutableStateOf(GalleryStore.dailyWallpaper(ctx)) }
    var rediscoveryOn by remember { mutableStateOf(GalleryStore.rediscoveryEnabled(ctx)) }
    var iconChoice by remember { mutableStateOf(GalleryStore.appIcon(ctx)) }
    var showIconPicker by remember { mutableStateOf(false) }
    val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { /* scheduling works regardless; notifications just won't post if denied */ }
    fun applyAppIcon(choice: String) {
        iconChoice = choice
        GalleryStore.setAppIcon(ctx, choice)
        val pm = ctx.packageManager
        fun setEnabled(component: android.content.ComponentName, enabled: Boolean) {
            try {
                pm.setComponentEnabledSetting(
                    component,
                    if (enabled) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP
                )
            } catch (_: Exception) {}
        }
        setEnabled(android.content.ComponentName(ctx.packageName, MainActivity::class.java.name), choice == "default")
        setEnabled(android.content.ComponentName(ctx.packageName, ctx.packageName + ".MainActivityIconSunset"), choice == "sunset")
        setEnabled(android.content.ComponentName(ctx.packageName, ctx.packageName + ".MainActivityIconOcean"), choice == "ocean")
        setEnabled(android.content.ComponentName(ctx.packageName, ctx.packageName + ".MainActivityIconMono"), choice == "mono")
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LiquidGlassCircleButton(onClick = { ctrl.showSettings = false }) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = palette.textPrimary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
            Text("Settings", color = palette.textPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(18.dp))

        SettingsSection("Appearance")
        SegmentedGlass(listOf("System", "Light", "Dark", "Dynamic"), ctrl.appearance, { ctrl.applyAppearance(it) }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        SettingNavRow(Icons.Filled.Apps, "App Icon", when (iconChoice) { "sunset" -> "Sunset"; "ocean" -> "Ocean"; "mono" -> "Mono"; else -> "Default" }) { showIconPicker = true }
        if (showIconPicker) {
            GlassDialog(onDismiss = { showIconPicker = false }) {
                Text("App Icon", color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                listOf("default" to "Default", "sunset" to "Sunset", "ocean" to "Ocean", "mono" to "Mono").forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                            applyAppIcon(value); showIconPicker = false; toast(ctx, "Launcher icon updated")
                        }.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, color = palette.textPrimary, fontSize = 16.sp, modifier = Modifier.weight(1f))
                        if (iconChoice == value) Text("✓", color = palette.blue, fontSize = 16.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Liquid Glass", color = palette.textPrimary, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text(when { tintPct < 25f -> "Ultraclear"; tintPct < 70f -> "Balanced"; else -> "Fully Tinted" },
                color = palette.textSecondary, fontSize = 13.sp)
        }
        Slider(
            value = tintPct, onValueChange = { tintPct = it; ctrl.applyGlassTint(it / 100f) }, valueRange = 0f..100f,
            colors = SliderDefaults.colors(thumbColor = palette.blue, activeTrackColor = palette.blue, inactiveTrackColor = palette.surfaceElevated)
        )
        Row(Modifier.fillMaxWidth()) {
            Text("Ultraclear", color = palette.textSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text("Fully Tinted", color = palette.textSecondary, fontSize = 12.sp)
        }

        Spacer(Modifier.height(20.dp))
        SettingsSection("Library")
        SettingSwitchRow(Icons.Filled.Sort, "Newest First", "Sort photos by capture date", ctrl.sortDesc) { ctrl.applySortDesc(it) }
        SettingNavRow(Icons.Filled.GridOn, "Grid Size", "${ctrl.gridCols} across") { ctrl.setGridColumns(if (ctrl.gridCols >= 6) 2 else ctrl.gridCols + 1) }
        SettingActionRow(Icons.Filled.ZoomIn, "Larger Thumbnails") { ctrl.setGridColumns(ctrl.gridCols - 1) }
        SettingActionRow(Icons.Filled.ZoomOut, "Smaller Thumbnails") { ctrl.setGridColumns(ctrl.gridCols + 1) }
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Grouping", color = palette.textPrimary, fontSize = 16.sp, modifier = Modifier.weight(1f))
        }
        SegmentedGlass(listOf("Years", "Months", "Days", "All"), ctrl.grouping, { ctrl.applyGrouping(it) }, Modifier.fillMaxWidth())

        Spacer(Modifier.height(20.dp))
        SettingsSection("Privacy")
        SettingSwitchRow(Icons.Filled.VisibilityOff, "Show Hidden Album", "Hidden appears in Collections", ctrl.showHiddenAlbum) { ctrl.applyShowHiddenAlbum(it) }
        SettingNavRow(Icons.Filled.Lock, "Hidden Photos", "${ctrl.hiddenItems().size} • ${if (ctrl.hiddenUnlocked) "Unlocked" else "Locked"}") { ctrl.requestUnlock?.invoke() }
        SettingNavRow(Icons.Filled.Delete, "Recently Deleted", "${ctrl.trashItems().size} items") {
            ctrl.openDetail("Recently Deleted", "Items are permanently deleted after 30 days", ctrl.trashItems(), "trash")
            ctrl.showSettings = false
        }

        Spacer(Modifier.height(20.dp))
        SettingsSection("Access")
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = palette.blue, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Photo Library Access", color = palette.textPrimary, fontSize = 16.sp)
                Text(if (ctrl.hasAccess) "Allowed — showing your photos" else "Not allowed — showing sample photos", color = palette.textSecondary, fontSize = 13.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiquidGlassPillButton(onClick = { ctrl.requestPermission?.invoke() }, modifier = Modifier.weight(1f)) {
                Text("Allow Access", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            LiquidGlassPillButton(onClick = { ctrl.requestPickPhotos?.invoke() }, modifier = Modifier.weight(1f)) {
                Text("Pick Photos", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(10.dp))
        LiquidGlassPillButton(onClick = {
            settingsScope.launch {
                val pool = ctrl.visibleItems()
                if (pool.isEmpty()) toast(ctx, "No photos to shuffle")
                else {
                    val pick = pool.random()
                    val bmp = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, pick, 1600) }
                    val ok = bmp != null && PhotoActions.setWallpaper(ctx, bmp)
                    toast(ctx, if (ok) "Wallpaper shuffled to ${pick.displayName}" else "Couldn't set wallpaper")
                }
            }
        }, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Shuffle, contentDescription = null, tint = palette.blue, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Shuffle Wallpaper", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(Modifier.height(20.dp))
        Spacer(Modifier.height(20.dp))
        SettingsSection("Daily Automations")
        SettingSwitchRow(Icons.Filled.Wallpaper, "Daily Shuffle Wallpaper", "A new wallpaper every day", dailyWp) { v ->
            dailyWp = v
            GalleryStore.setDailyWallpaper(ctx, v)
            DailyJobs.scheduleWallpaper(ctx, v)
            toast(ctx, if (v) "Daily wallpaper on" else "Daily wallpaper off")
        }
        SettingSwitchRow(Icons.Filled.Notifications, "Weekly Rediscoveries", "A memory in your notifications", rediscoveryOn) { v ->
            rediscoveryOn = v
            GalleryStore.setRediscoveryEnabled(ctx, v)
            DailyJobs.scheduleRediscovery(ctx, v)
            if (v && android.os.Build.VERSION.SDK_INT >= 33) {
                notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
            toast(ctx, if (v) "Weekly rediscoveries on" else "Weekly rediscoveries off")
        }

        SettingsSection("Backup (WebDAV)")
        Text(
            "Back up your library to your own Nextcloud/NAS server. Files already present are skipped, so re-running resumes. Encrypted-vault photos are not uploaded.",
            color = palette.textSecondary, fontSize = 13.sp
        )
        Spacer(Modifier.height(10.dp))
        GlassTextField(davUrl, { davUrl = it }, "Server URL — https://files.example.com/remote.php/dav/files/you/", Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        GlassTextField(davUser, { davUser = it }, "Username", Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        GlassTextField(davPass, { davPass = it }, "Password / app password", Modifier.fillMaxWidth(), password = true)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiquidGlassPillButton(onClick = {
                GalleryStore.setWebDav(ctx, davUrl, davUser, davPass)
                toast(ctx, "Backup settings saved")
            }, modifier = Modifier.weight(1f)) {
                Text("Save", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            LiquidGlassPillButton(onClick = {
                if (davBusy) return@LiquidGlassPillButton
                GalleryStore.setWebDav(ctx, davUrl, davUser, davPass)
                davBusy = true; davText = "Connecting…"
                settingsScope.launch {
                    val ok = withContext(Dispatchers.IO) { WebDavBackup.testConnection(davUrl, davUser, davPass) }
                    davBusy = false; davText = ""
                    toast(ctx, if (ok) "Connected — folder GaneshGallery is ready" else "Couldn't connect — check URL and credentials")
                }
            }, modifier = Modifier.weight(1f)) {
                Text("Test Connection", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (davBusy) {
            androidx.compose.material3.LinearProgressIndicator(progress = { davProgress }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(davText, color = palette.textSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text(
                    "Cancel", color = palette.blue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).clickable { davCancelled = true }.padding(6.dp)
                )
            }
        } else {
            LiquidGlassPillButton(onClick = {
                if (davUrl.isBlank()) { toast(ctx, "Enter your WebDAV server URL first"); return@LiquidGlassPillButton }
                GalleryStore.setWebDav(ctx, davUrl, davUser, davPass)
                val pool = ctrl.visibleItems().filter { !it.isDemo && !it.isVault }
                davBusy = true; davCancelled = false; davProgress = 0f; davText = "Preparing…"
                settingsScope.launch {
                    val done = withContext(Dispatchers.IO) {
                        WebDavBackup.backupAll(
                            ctx.applicationContext, pool, davUrl, davUser, davPass,
                            onProgress = { d, t ->
                                davProgress = if (t > 0) d.toFloat() / t else 0f
                                davText = "Backed up $d of $t"
                            },
                            isCancelled = { davCancelled }
                        )
                    }
                    davBusy = false; davText = ""
                    if (done < 0) toast(ctx, "Couldn't reach the server — check URL and credentials")
                    else toast(ctx, if (davCancelled) "Backup cancelled after $done file(s)" else "Backup complete — $done file(s) on your server")
                }
            }, modifier = Modifier.fillMaxWidth(), tintColor = palette.blue) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Back Up Library", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        SettingsSection("Privacy & Data")
        SettingNavRow(Icons.Filled.Lock, "Privacy Policy", "How your photos stay on your device") { showPrivacy = true }
        SettingNavRow(Icons.Filled.DeleteForever, "Clear All App Data", "Albums, ratings, vault, caches — permanently") { showClearData = true }

        SettingsSection("About")
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).liquidGlass(RoundedCornerShape(20.dp), palette, elevated = true).padding(16.dp)
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = Color(0xFFFF9500), modifier = Modifier.size(26.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Photos", color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text("Ganesh Gallery • Version 1.1", color = palette.textSecondary, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("An iOS 27 Liquid Glass gallery for Android: library, collections, memories, people, places, search, full-screen viewer and a working editor — all on-device, no account needed.",
                    color = palette.textSecondary, fontSize = 14.sp, lineHeight = 19.sp)
            }
        }
        Spacer(Modifier.height(40.dp))
    }
    if (showPrivacy) {
        GlassDialog(onDismiss = { showPrivacy = false }) {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                Text("Privacy Policy", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text(
                    "Ganesh Gallery (\"Photos\") — v1.1\n\n" +
                        "• No accounts, no ads, no analytics, no tracking. There is no server operated by us.\n\n" +
                        "• Your photos and videos stay on this device unless you explicitly share, cast, send nearby, or back them up.\n\n" +
                        "• Face detection, OCR, image labeling, duplicates and search run on-device (ML Kit / Android frameworks). The ML Kit face model may be downloaded via Google Play services on first use; no photo data is sent for analysis.\n\n" +
                        "• Places map tiles are fetched from OpenStreetMap over HTTPS when you view the map; like any map app, tile requests reveal the map area you are viewing to OSM.\n\n" +
                        "• Optional WebDAV backup sends photos only to the server URL you configure. Your password is stored encrypted (AES-GCM, Android Keystore) on this device.\n\n" +
                        "• Albums, ratings, captions, hidden/vault items and caches live only in this app's private storage. The encrypted vault uses AES-GCM with a Keystore-held key, and Android backup/extract is disabled for the app.\n\n" +
                        "• Permissions are requested only when you use the related feature: photo access (or the system picker instead), location for Places EXIF, notifications only if you enable Weekly Rediscoveries, nearby devices only when you open Nearby Share.\n\n" +
                        "• Deleting data: Recently Deleted purges after 30 days. Settings → Clear All App Data permanently erases the vault and all app data (your library files themselves are not touched). Uninstalling the app also removes all app data including the vault — restore vault photos to your library before uninstalling, or they will be lost.",
                    color = palette.textSecondary, fontSize = 14.sp, lineHeight = 20.sp
                )
            }
            Spacer(Modifier.height(14.dp))
            LiquidGlassPillButton(onClick = { showPrivacy = false }, modifier = Modifier.fillMaxWidth()) {
                Text("Close", color = palette.blue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    if (showClearData) {
        GlassConfirmDialog(
            "Clear All App Data?",
            "This permanently deletes your albums, ratings, captions, hidden list, encrypted vault (including its photos), smart albums, covers and all caches. Photos in your library itself are not deleted. This can't be undone.",
            "Clear Everything", destructive = true,
            onDismiss = { showClearData = false },
            onConfirm = {
                showClearData = false
                ctrl.clearAllAppData()
                toast(ctx, "All app data cleared")
                ctrl.showSettings = false
            }
        )
    }
}

@Composable
fun SettingsSection(title: String) {
    val palette = LocalIosPalette.current
    Text(title.uppercase(), color = palette.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
fun SettingSwitchRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val palette = LocalIosPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = palette.blue, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.textPrimary, fontSize = 16.sp)
            Text(subtitle, color = palette.textSecondary, fontSize = 13.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = palette.green, uncheckedThumbColor = Color.White, uncheckedTrackColor = palette.switchOffTrack))
    }
}

@Composable
fun SettingNavRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val palette = LocalIosPalette.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onClick() }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = palette.blue, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.textPrimary, fontSize = 16.sp)
            Text(subtitle, color = palette.textSecondary, fontSize = 13.sp)
        }
        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = palette.textSecondary)
    }
}

@Composable
fun SettingActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, onClick: () -> Unit) {
    SettingNavRow(icon, title, "", onClick)
}
