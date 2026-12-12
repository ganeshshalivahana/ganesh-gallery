package com.ganesh.gallery

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.media.ExifInterface
import android.media.FaceDetector
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

// ---------------------------------------------------------------- data model

data class MediaItem(
    val id: Long,
    val uri: Uri,
    val isVideo: Boolean,
    val dateTakenMs: Long,
    val bucket: String,
    val displayName: String,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0,
    val sizeBytes: Long = 0,
    val lat: Double? = null,
    val lon: Double? = null,
    val storeFavorite: Boolean = false,
    val demoSeed: Int? = null
) {
    val key: String get() = uri.toString()
    val isDemo: Boolean get() = demoSeed != null
    /** Encrypted-vault item: uri is ganeshvault://photo/<hash>, bytes live only in app-private storage. */
    val isVault: Boolean get() = uri.scheme == "ganeshvault"
    val baseName: String get() = displayName.substringBeforeLast('.')
    val extension: String get() = displayName.substringAfterLast('.', "").lowercase()

    val isScreenshot: Boolean get() {
        val n = displayName.lowercase(); val b = bucket.lowercase()
        return b.contains("screenshot") || n.contains("screenshot") || n.startsWith("screen") ||
            n.contains("screencap") || n.startsWith("img_") && b.contains("screen")
    }
    val isSelfie: Boolean get() {
        val n = displayName.lowercase(); val b = bucket.lowercase()
        return b.contains("selfie") || n.contains("selfie") || n.contains("front") || n.startsWith("self")
    }
    val isScreenRecording: Boolean get() {
        val n = displayName.lowercase(); val b = bucket.lowercase()
        return b.contains("screenrecord") || b.contains("screen record") || n.contains("screen_rec") || n.contains("screenrec")
    }
    val isPortraitOrientation: Boolean get() = height > width && width > 0
    /** Heuristic like iOS Media Types: tall videos/photos flagged portrait, wide flag panorama. */
    val isPanorama: Boolean get() = width > 0 && height > 0 && width.toFloat() / height > 2.2f
    val isLiveCandidate: Boolean get() {
        if (isVideo) return false
        val n = displayName.lowercase()
        return n.contains("live") || n.contains("motion") || extension == "heic" && bucket.lowercase().contains("live")
    }
    val isBurstCandidate: Boolean get() = displayName.lowercase().contains("burst")
}

fun fmtDuration(ms: Long): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

fun fmtBytes(bytes: Long): String = when {
    bytes <= 0 -> "—"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1048576.0)
    else -> "%.2f GB".format(bytes / 1073741824.0)
}

fun fmtDate(ms: Long): String = SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()).format(java.util.Date(ms))
fun fmtDateShort(ms: Long): String = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(java.util.Date(ms))
fun fmtTime(ms: Long): String = SimpleDateFormat("h:mm a", Locale.getDefault()).format(java.util.Date(ms))
fun fmtDateTime(ms: Long): String = SimpleDateFormat("MMMM d, yyyy  •  h:mm a", Locale.getDefault()).format(java.util.Date(ms))
fun fmtDateTimeShort(ms: Long): String = SimpleDateFormat("MMM d, yyyy • h:mm a", Locale.getDefault()).format(java.util.Date(ms))
fun monthLabel(ms: Long): String = SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(java.util.Date(ms))
fun dayLabel(ms: Long): String = SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.getDefault()).format(java.util.Date(ms))
fun yearOf(ms: Long): Int = SimpleDateFormat("yyyy", Locale.US).format(java.util.Date(ms)).toInt()

data class CustomAlbum(
    val name: String,
    val keys: MutableList<String> = mutableListOf(),
    val createdMs: Long = System.currentTimeMillis(),
    var shared: Boolean = false
)

/** Auto-updating album from rules. kind: All/Photos/Videos; screenshots: -1 exclude, 0 any, 1 only; color: -1 any, 0..4 labels. */
data class SmartAlbum(
    val name: String,
    val label: String = "",
    val minStars: Int = 0,
    val color: Int = -1,
    val kind: String = "All",
    val favOnly: Boolean = false,
    val screenshots: Int = 0,
    val person: String = ""
)

data class PlaceGroup(val label: String, val lat: Double, val lon: Double, val items: List<MediaItem>)

data class PersonCluster(
    val id: String,
    val items: List<MediaItem>,
    val cover: MediaItem,
    val faceCx: Float = 0.5f, val faceCy: Float = 0.5f,
    var displayName: String = ""
)

// ---------------------------------------------------------------- persistent store (app-level library data)

object GalleryStore {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ganesh_gallery", Context.MODE_PRIVATE)

    // favourites: explicit override wins over the MediaStore flag
    fun favOverride(ctx: Context, key: String): Boolean? {
        val p = prefs(ctx)
        if (p.getStringSet("fav_true", emptySet())?.contains(key) == true) return true
        if (p.getStringSet("fav_false", emptySet())?.contains(key) == true) return false
        return null
    }
    fun isFavorite(ctx: Context, item: MediaItem): Boolean = favOverride(ctx, item.key) ?: item.storeFavorite
    fun setFavorite(ctx: Context, item: MediaItem, value: Boolean) {
        val p = prefs(ctx); val t = (p.getStringSet("fav_true", emptySet()) ?: emptySet()).toMutableSet()
        val f = (p.getStringSet("fav_false", emptySet()) ?: emptySet()).toMutableSet()
        if (value) { t += item.key; f -= item.key } else { f += item.key; t -= item.key }
        p.edit().putStringSet("fav_true", t).putStringSet("fav_false", f).apply()
        // best effort: also flag it in MediaStore (only works for media we own / on API 30+ with consent)
        if (!item.isDemo && Build.VERSION.SDK_INT >= 30) {
            try {
                val col = MediaStore.Images.Media.IS_FAVORITE
                ctx.contentResolver.update(item.uri, ContentValues().apply { put(col, if (value) 1 else 0) }, null, null)
            } catch (_: Exception) {}
        }
    }

    fun hiddenKeys(ctx: Context): Set<String> = prefs(ctx).getStringSet("hidden", emptySet()) ?: emptySet()
    fun setHidden(ctx: Context, key: String, hide: Boolean) {
        val s = (prefs(ctx).getStringSet("hidden", emptySet()) ?: emptySet()).toMutableSet()
        if (hide) s += key else s -= key
        prefs(ctx).edit().putStringSet("hidden", s).apply()
    }

    /** trash: "uriString|deletedAtMs" entries */
    fun trashMap(ctx: Context): Map<String, Long> =
        (prefs(ctx).getStringSet("trash", emptySet()) ?: emptySet()).mapNotNull {
            val i = it.lastIndexOf('|'); if (i < 0) null else it.substring(0, i) to (it.substring(i + 1).toLongOrNull() ?: 0L)
        }.toMap()
    fun moveToTrash(ctx: Context, keys: Collection<String>) {
        val now = System.currentTimeMillis()
        val s = (prefs(ctx).getStringSet("trash", emptySet()) ?: emptySet()).toMutableSet()
        keys.forEach { k -> s.removeAll { it.startsWith("$k|") }; s += "$k|$now" }
        prefs(ctx).edit().putStringSet("trash", s).apply()
    }
    fun restoreFromTrash(ctx: Context, keys: Collection<String>) {
        val s = (prefs(ctx).getStringSet("trash", emptySet()) ?: emptySet()).toMutableSet()
        s.removeAll { e -> keys.any { e.startsWith("$it|") } }
        prefs(ctx).edit().putStringSet("trash", s).apply()
    }
    fun removeFromTrash(ctx: Context, keys: Collection<String>) = restoreFromTrash(ctx, keys)

    fun albums(ctx: Context): MutableList<CustomAlbum> {
        val raw = prefs(ctx).getString("albums_json", null) ?: return mutableListOf()
        return try {
            val arr = org.json.JSONArray(raw); val out = mutableListOf<CustomAlbum>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i); val keys = mutableListOf<String>()
                val ka = o.optJSONArray("keys"); if (ka != null) for (j in 0 until ka.length()) keys += ka.getString(j)
                out += CustomAlbum(o.optString("name", "Album"), keys, o.optLong("created", 0), o.optBoolean("shared", false))
            }
            out
        } catch (_: Exception) { mutableListOf() }
    }
    fun saveAlbums(ctx: Context, albums: List<CustomAlbum>) {
        val arr = org.json.JSONArray()
        albums.forEach { a ->
            val o = org.json.JSONObject(); o.put("name", a.name); o.put("created", a.createdMs); o.put("shared", a.shared)
            val ka = org.json.JSONArray(); a.keys.forEach { ka.put(it) }; o.put("keys", ka); arr.put(o)
        }
        prefs(ctx).edit().putString("albums_json", arr.toString()).apply()
    }
    fun addToAlbum(ctx: Context, albumName: String, keys: Collection<String>) {
        val list = albums(ctx); val a = list.firstOrNull { it.name == albumName } ?: return
        keys.forEach { if (it !in a.keys) a.keys += it }
        saveAlbums(ctx, list)
    }

    fun caption(ctx: Context, key: String): String = prefs(ctx).getString("cap_" + key.hashCode(), "") ?: ""
    fun setCaption(ctx: Context, key: String, v: String) { prefs(ctx).edit().putString("cap_" + key.hashCode(), v).apply() }

    fun pickedUris(ctx: Context): List<String> = (prefs(ctx).getStringSet("picked", emptySet()) ?: emptySet()).toList()
    fun addPicked(ctx: Context, uris: Collection<Uri>) {
        val s = (prefs(ctx).getStringSet("picked", emptySet()) ?: emptySet()).toMutableSet()
        uris.forEach { s += it.toString() }
        prefs(ctx).edit().putStringSet("picked", s).apply()
    }

    fun latLonCache(ctx: Context): Map<String, Pair<Double, Double>> =
        (prefs(ctx).getStringSet("latlon", emptySet()) ?: emptySet()).mapNotNull {
            val parts = it.split('|'); if (parts.size < 3) null else parts[0] to ((parts[1].toDoubleOrNull() ?: return@mapNotNull null) to (parts[2].toDoubleOrNull() ?: return@mapNotNull null))
        }.toMap()
    fun putLatLon(ctx: Context, key: String, lat: Double, lon: Double) {
        val s = (prefs(ctx).getStringSet("latlon", emptySet()) ?: emptySet()).toMutableSet()
        s.removeAll { it.startsWith("$key|") }; s += "$key|$lat|$lon"
        prefs(ctx).edit().putStringSet("latlon", s).apply()
    }

    /** Batch version: one whole-set write for many entries (the Places scan
     *  otherwise rewrites the entire latlon set once per photo). */
    fun putLatLons(ctx: Context, entries: Map<String, Pair<Double, Double>>) {
        if (entries.isEmpty()) return
        val s = (prefs(ctx).getStringSet("latlon", emptySet()) ?: emptySet()).toMutableSet()
        val keys = entries.keys
        s.removeAll { e -> keys.any { e.startsWith("$it|") } }
        entries.forEach { (k, v) -> s += "$k|${v.first}|${v.second}" }
        prefs(ctx).edit().putStringSet("latlon", s).apply()
    }

    fun recentSearches(ctx: Context): List<String> = (prefs(ctx).getStringSet("recent_search", emptySet()) ?: emptySet()).toList()
    fun addRecentSearch(ctx: Context, q: String) {
        if (q.isBlank()) return
        val list = (listOf(q) + recentSearches(ctx)).distinct().take(8)
        prefs(ctx).edit().putStringSet("recent_search", list.toSet()).apply()
    }
    fun removeRecentSearch(ctx: Context, q: String) {
        prefs(ctx).edit().putStringSet("recent_search", recentSearches(ctx).filter { it != q }.toSet()).apply()
    }
    fun personName(ctx: Context, id: String): String = prefs(ctx).getString("person_" + id.hashCode(), "") ?: ""
    fun setPersonName(ctx: Context, id: String, name: String) { prefs(ctx).edit().putString("person_" + id.hashCode(), name).apply() }

    // ---- people: favorites / removed / merges (keyed by stable cluster id) ----
    fun personFavIds(ctx: Context): Set<String> = prefs(ctx).getStringSet("person_fav", emptySet()) ?: emptySet()
    fun setPersonFav(ctx: Context, id: String, fav: Boolean) {
        val s = (prefs(ctx).getStringSet("person_fav", emptySet()) ?: emptySet()).toMutableSet()
        if (fav) s += id else s -= id
        prefs(ctx).edit().putStringSet("person_fav", s).apply()
    }
    fun personRemovedCovers(ctx: Context): Set<String> = prefs(ctx).getStringSet("person_removed", emptySet()) ?: emptySet()
    fun removePersonCover(ctx: Context, coverKey: String) {
        val s = (prefs(ctx).getStringSet("person_removed", emptySet()) ?: emptySet()).toMutableSet(); s += coverKey
        prefs(ctx).edit().putStringSet("person_removed", s).apply()
    }
    fun personMerges(ctx: Context): Map<String, String> =
        (prefs(ctx).getStringSet("person_merge", emptySet()) ?: emptySet()).mapNotNull {
            val i = it.indexOf('|'); if (i < 0) null else it.substring(0, i) to it.substring(i + 1)
        }.toMap()
    fun putPersonMerge(ctx: Context, srcId: String, dstId: String) {
        val s = (prefs(ctx).getStringSet("person_merge", emptySet()) ?: emptySet()).toMutableSet()
        s.removeAll { it.startsWith("$srcId|") }; s += "$srcId|$dstId"
        prefs(ctx).edit().putStringSet("person_merge", s).apply()
    }

    // ---- star ratings + color labels: "key|stars|color" entries (stars 0..5, color -1 none, 0..4 palette) ----
    fun ratingsMap(ctx: Context): Map<String, Pair<Int, Int>> =
        (prefs(ctx).getStringSet("ratings", emptySet()) ?: emptySet()).mapNotNull {
            val colorPart = it.substringAfterLast('|', "")
            val starsPart = it.substringBeforeLast('|', "")
            val i = starsPart.lastIndexOf('|'); if (i < 0) null
            else starsPart.substring(0, i) to ((starsPart.substring(i + 1).toIntOrNull() ?: 0) to (colorPart.toIntOrNull() ?: -1))
        }.toMap()
    fun setRating(ctx: Context, key: String, stars: Int, color: Int) {
        val s = (prefs(ctx).getStringSet("ratings", emptySet()) ?: emptySet()).toMutableSet()
        s.removeAll { it.startsWith("$key|") }
        if (stars in 1..5 || color in 0..4) s += "$key|${stars.coerceIn(0, 5)}|${color.coerceIn(-1, 4)}"
        prefs(ctx).edit().putStringSet("ratings", s).apply()
    }

    // ---- encrypted vault index: encoded "key|hash|name|bucket|date|size|w|h|mime" entries ----
    private fun encField(v: String): String = java.net.URLEncoder.encode(v, "UTF-8")
    private fun decField(v: String): String = try { java.net.URLDecoder.decode(v, "UTF-8") } catch (_: Exception) { v }
    fun vaultEntries(ctx: Context): List<VaultEntry> =
        (prefs(ctx).getStringSet("vault", emptySet()) ?: emptySet()).mapNotNull { raw ->
            val p = raw.split('|'); if (p.size != 9) null
            else VaultEntry(
                key = decField(p[0]), hash = p[1], displayName = decField(p[2]), bucket = decField(p[3]),
                dateTakenMs = p[4].toLongOrNull() ?: 0L, sizeBytes = p[5].toLongOrNull() ?: 0L,
                width = p[6].toIntOrNull() ?: 0, height = p[7].toIntOrNull() ?: 0, mimeType = decField(p[8])
            )
        }
    fun addVaultEntry(ctx: Context, e: VaultEntry) {
        val s = (prefs(ctx).getStringSet("vault", emptySet()) ?: emptySet()).toMutableSet()
        s.removeAll { it.startsWith(encField(e.key) + "|") }
        s += listOf(e.key, e.hash, e.displayName, e.bucket, e.dateTakenMs.toString(), e.sizeBytes.toString(), e.width.toString(), e.height.toString(), e.mimeType)
            .joinToString("|") { encField(it) }
        prefs(ctx).edit().putStringSet("vault", s).apply()
    }
    fun removeVaultEntry(ctx: Context, key: String) {
        val s = (prefs(ctx).getStringSet("vault", emptySet()) ?: emptySet()).toMutableSet()
        s.removeAll { it.startsWith(encField(key) + "|") }
        prefs(ctx).edit().putStringSet("vault", s).apply()
    }

    // ---- smart albums (rules, auto-updating) ----
    fun smartAlbums(ctx: Context): List<SmartAlbum> {
        val raw = prefs(ctx).getString("smart_albums_json", null) ?: return emptyList()
        return try {
            val arr = org.json.JSONArray(raw); val out = mutableListOf<SmartAlbum>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out += SmartAlbum(
                    name = o.optString("name", "Smart Album"),
                    label = o.optString("label", ""),
                    minStars = o.optInt("minStars", 0),
                    color = o.optInt("color", -1),
                    kind = o.optString("kind", "All"),
                    favOnly = o.optBoolean("favOnly", false),
                    screenshots = o.optInt("screenshots", 0),
                    person = o.optString("person", "")
                )
            }
            out
        } catch (_: Exception) { emptyList() }
    }
    fun saveSmartAlbums(ctx: Context, albums: List<SmartAlbum>) {
        val arr = org.json.JSONArray()
        albums.forEach { a ->
            val o = org.json.JSONObject()
            o.put("name", a.name); o.put("label", a.label); o.put("minStars", a.minStars)
            o.put("color", a.color); o.put("kind", a.kind); o.put("favOnly", a.favOnly)
            o.put("screenshots", a.screenshots); o.put("person", a.person)
            arr.put(o)
        }
        prefs(ctx).edit().putString("smart_albums_json", arr.toString()).apply()
    }

    // ---- per-album cover photos: encoded "albumName|itemKey" entries ----
    fun albumCover(ctx: Context, albumName: String): String? {
        val prefix = encField(albumName) + "|"
        return (prefs(ctx).getStringSet("album_covers", emptySet()) ?: emptySet())
            .firstOrNull { it.startsWith(prefix) }?.substring(prefix.length)?.let { decField(it) }
    }
    fun setAlbumCover(ctx: Context, albumName: String, itemKey: String) {
        val s = (prefs(ctx).getStringSet("album_covers", emptySet()) ?: emptySet()).toMutableSet()
        val prefix = encField(albumName) + "|"
        s.removeAll { it.startsWith(prefix) }
        s += prefix + encField(itemKey)
        prefs(ctx).edit().putStringSet("album_covers", s).apply()
    }

    /** Wipes all app-level data: prefs (albums, ratings, hidden/trash, caches) + vault files + export/scan caches. */
    fun clearAllData(ctx: Context) {
        try {
            prefs(ctx).edit().clear().commit()
        } catch (_: Exception) {}
        try { File(ctx.filesDir, "vault").deleteRecursively() } catch (_: Exception) {}
        try { File(ctx.cacheDir, "exports").deleteRecursively() } catch (_: Exception) {}
        try { File(ctx.cacheDir, "nearby").deleteRecursively() } catch (_: Exception) {}
        try { File(ctx.cacheDir, "scan").deleteRecursively() } catch (_: Exception) {}
        try { File(ctx.cacheDir, "share").deleteRecursively() } catch (_: Exception) {}
    }

    // ---- onboarding + WebDAV backup settings (password stored Crypto-encrypted) ----
    fun onboardingSeen(ctx: Context): Boolean = prefs(ctx).getBoolean("onboarded", false)
    fun setOnboardingSeen(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("onboarded", v).apply()
    fun webDavUrl(ctx: Context): String = prefs(ctx).getString("webdav_url", "") ?: ""
    fun webDavUser(ctx: Context): String = prefs(ctx).getString("webdav_user", "") ?: ""
    fun webDavPassword(ctx: Context): String = Crypto.decryptText(prefs(ctx).getString("webdav_pass_enc", null)) ?: ""
    fun setWebDav(ctx: Context, url: String, user: String, password: String) {
        prefs(ctx).edit()
            .putString("webdav_url", url.trim())
            .putString("webdav_user", user.trim())
            .putString("webdav_pass_enc", if (password.isEmpty()) "" else Crypto.encryptText(password))
            .apply()
    }

    // ---- daily jobs (wallpaper shuffle / rediscovery notifications) ----
    fun dailyWallpaper(ctx: Context): Boolean = prefs(ctx).getBoolean("daily_wallpaper", false)
    fun setDailyWallpaper(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("daily_wallpaper", v).apply()
    fun rediscoveryEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("rediscovery_enabled", false)
    fun setRediscoveryEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("rediscovery_enabled", v).apply()
    fun rediscoveryLastMs(ctx: Context): Long = prefs(ctx).getLong("rediscovery_last_ms", 0L)
    fun setRediscoveryLastMs(ctx: Context, v: Long) = prefs(ctx).edit().putLong("rediscovery_last_ms", v).apply()

    // ---- widget configuration: per-widget source + cached people covers ----
    fun widgetSource(ctx: Context, widgetId: Int): String =
        prefs(ctx).getString("widget_source_$widgetId", "auto") ?: "auto"
    fun setWidgetSource(ctx: Context, widgetId: Int, source: String) =
        prefs(ctx).edit().putString("widget_source_$widgetId", source).apply()
    fun widgetPeople(ctx: Context): List<Pair<String, String>> {
        val raw = prefs(ctx).getString("widget_people_json", null) ?: return emptyList()
        return try {
            val arr = org.json.JSONArray(raw); val out = mutableListOf<Pair<String, String>>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out += (o.optString("name", "Person") to o.optString("uri", ""))
            }
            out.filter { it.second.isNotBlank() }
        } catch (_: Exception) { emptyList() }
    }
    fun setWidgetPeople(ctx: Context, people: List<Pair<String, String>>) {
        val arr = org.json.JSONArray()
        people.forEach { (name, uri) ->
            val o = org.json.JSONObject(); o.put("name", name); o.put("uri", uri); arr.put(o)
        }
        prefs(ctx).edit().putString("widget_people_json", arr.toString()).apply()
    }

    fun appIcon(ctx: Context): String = prefs(ctx).getString("app_icon", "default") ?: "default"
    fun setAppIcon(ctx: Context, v: String) = prefs(ctx).edit().putString("app_icon", v).apply()

    // ---- AI cache: OCR text / image labels per photo key, one JSON blob per kind ----
    fun aiMap(ctx: Context, kind: String): MutableMap<String, String> {
        val raw = prefs(ctx).getString("ai_${kind}_json", null) ?: return mutableMapOf()
        return try {
            val obj = org.json.JSONObject(raw); val out = mutableMapOf<String, String>()
            obj.keys().forEach { k -> out[k] = obj.optString(k, "") }
            out
        } catch (_: Exception) { mutableMapOf() }
    }
    fun saveAiMap(ctx: Context, kind: String, map: Map<String, String>) {
        val obj = org.json.JSONObject(); map.forEach { (k, v) -> obj.put(k, v) }
        prefs(ctx).edit().putString("ai_${kind}_json", obj.toString()).apply()
    }

    // ---- Collections sections: order + collapse state ----
    val defaultSectionOrder = listOf(
        "foryou", "recentdays", "peoplepets", "memories", "trips", "featured",
        "mediatypes", "utilities", "albums", "places", "pinned", "folders"
    )
    fun collapsedSections(ctx: Context): Set<String> =
        prefs(ctx).getStringSet("collapsed_sections", emptySet()) ?: emptySet()
    fun saveCollapsedSections(ctx: Context, ids: Set<String>) {
        prefs(ctx).edit().putStringSet("collapsed_sections", ids).apply()
    }
    fun sectionOrder(ctx: Context): List<String> {
        val raw = prefs(ctx).getString("section_order", null)
        if (raw.isNullOrBlank()) return defaultSectionOrder
        val saved = raw.split(",").filter { it in defaultSectionOrder }
        return (saved + defaultSectionOrder.filter { it !in saved }).distinct()
    }
    fun saveSectionOrder(ctx: Context, order: List<String>) {
        prefs(ctx).edit().putString("section_order", order.joinToString(",")).apply()
    }

    // ---- customizable Pinned tiles ----
    fun pinnedKeys(ctx: Context): List<String> {
        val raw = prefs(ctx).getString("pinned_keys", null)
        return if (raw.isNullOrBlank()) listOf("fav", "onthisday", "map", "videos", "deleted")
        else raw.split(",").filter { it.isNotBlank() }
    }
    fun savePinnedKeys(ctx: Context, keys: List<String>) {
        prefs(ctx).edit().putString("pinned_keys", keys.joinToString(",")).apply()
    }

    // settings
    fun appearance(ctx: Context): String = prefs(ctx).getString("appearance", "System") ?: "System"
    fun setAppearance(ctx: Context, v: String) = prefs(ctx).edit().putString("appearance", v).apply()
    fun glassTint(ctx: Context): Float = prefs(ctx).getFloat("glass_tint", 0.5f)
    fun setGlassTint(ctx: Context, v: Float) = prefs(ctx).edit().putFloat("glass_tint", v.coerceIn(0f, 1f)).apply()
    fun gridColumns(ctx: Context): Int = prefs(ctx).getInt("grid_cols", 3)
    fun setGridColumns(ctx: Context, v: Int) = prefs(ctx).edit().putInt("grid_cols", v.coerceIn(2, 6)).apply()
    fun sortNewestFirst(ctx: Context): Boolean = prefs(ctx).getBoolean("sort_desc", true)
    fun setSortNewestFirst(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("sort_desc", v).apply()
    fun showHiddenAlbum(ctx: Context): Boolean = prefs(ctx).getBoolean("show_hidden", true)
    fun setShowHiddenAlbum(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("show_hidden", v).apply()
    fun libraryFilter(ctx: Context): String = prefs(ctx).getString("lib_filter", "All") ?: "All"
    fun setLibraryFilter(ctx: Context, v: String) = prefs(ctx).edit().putString("lib_filter", v).apply()
    fun grouping(ctx: Context): String = prefs(ctx).getString("grouping", "All") ?: "All"
    fun setGrouping(ctx: Context, v: String) = prefs(ctx).edit().putString("grouping", v).apply()
}

// ---------------------------------------------------------------- repository

object PhotoRepository {

    fun requiredPermissions(): Array<String> {
        val list = mutableListOf<String>()
        when {
            Build.VERSION.SDK_INT >= 33 -> list += arrayOf(
                android.Manifest.permission.READ_MEDIA_IMAGES,
                android.Manifest.permission.READ_MEDIA_VIDEO,
                android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
            else -> list += android.Manifest.permission.READ_EXTERNAL_STORAGE
        }
        // ACCESS_MEDIA_LOCATION (+ fine location) stops MediaStore redacting EXIF GPS,
        // which Places needs. Denying it simply leaves Places empty.
        if (Build.VERSION.SDK_INT >= 29) {
            list += android.Manifest.permission.ACCESS_MEDIA_LOCATION
            list += android.Manifest.permission.ACCESS_FINE_LOCATION
            list += android.Manifest.permission.ACCESS_COARSE_LOCATION
        }
        return list.toTypedArray()
    }

    fun hasReadAccess(ctx: Context): Boolean {
        val perms = listOf(
            android.Manifest.permission.READ_MEDIA_IMAGES,
            android.Manifest.permission.READ_MEDIA_VIDEO,
            android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            android.Manifest.permission.READ_EXTERNAL_STORAGE
        )
        return perms.any { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
    }

    fun loadAll(ctx: Context): List<MediaItem> {
        if (!hasReadAccess(ctx)) return emptyList()
        val out = mutableListOf<MediaItem>()
        out += query(ctx, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false)
        out += query(ctx, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
        return out.sortedByDescending { it.dateTakenMs }
    }

    private fun query(ctx: Context, uri: Uri, video: Boolean, selection: String? = null, selectionArgs: Array<String>? = null): List<MediaItem> {
        val isFavCol = "is_favorite"
        val cols = mutableListOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME, MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT, MediaStore.MediaColumns.SIZE
        )
        if (video) cols += MediaStore.Video.Media.DURATION
        if (!video && Build.VERSION.SDK_INT >= 30) cols += isFavCol
        val list = mutableListOf<MediaItem>()
        try {
            ctx.contentResolver.query(uri, cols.toTypedArray(), selection, selectionArgs, null)?.use { c ->
                val idI = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val dateI = c.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                val dateAddedI = c.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                val dateModifiedI = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val bucketI = c.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                val nameI = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val wI = c.getColumnIndex(MediaStore.MediaColumns.WIDTH)
                val hI = c.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
                val sizeI = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val durI = if (video) c.getColumnIndex(MediaStore.Video.Media.DURATION) else -1
                val favI = if (!video) c.getColumnIndex(isFavCol) else -1
                while (c.moveToNext()) {
                    val id = c.getLong(idI)
                    list += MediaItem(
                        id = id,
                        uri = ContentUris.withAppendedId(uri, id),
                        isVideo = video,
                        // DATE_TAKEN is 0/null for downloads & many videos — fall back to
                        // DATE_ADDED, then DATE_MODIFIED (both epoch seconds; some OEM
                        // providers only populate the latter) instead of showing
                        // Jan 1, 1970 and sorting/grouping at the dawn of time.
                        dateTakenMs = if (dateI >= 0 && c.getLong(dateI) > 0L) c.getLong(dateI)
                            else if (dateAddedI >= 0 && c.getLong(dateAddedI) > 0L) c.getLong(dateAddedI) * 1000L
                            else if (dateModifiedI >= 0) c.getLong(dateModifiedI) * 1000L else 0L,
                        bucket = if (bucketI >= 0) c.getString(bucketI) ?: "Camera" else "Camera",
                        displayName = if (nameI >= 0) c.getString(nameI) ?: "IMG" else "IMG",
                        width = if (wI >= 0) c.getInt(wI) else 0,
                        height = if (hI >= 0) c.getInt(hI) else 0,
                        durationMs = if (durI >= 0) c.getLong(durI) else 0L,
                        sizeBytes = if (sizeI >= 0) c.getLong(sizeI) else 0L,
                        storeFavorite = favI >= 0 && c.getInt(favI) == 1
                    )
                }
            }
        } catch (_: Exception) {}
        return list
    }

    /** Resolve one arbitrary content Uri (photo-picker grant, VIEW/SEND intent, persisted pick). */
    fun itemForUri(ctx: Context, uri: Uri): MediaItem? {
        // first try a direct MediaStore match by id for media URIs
        try {
            val seg = uri.lastPathSegment ?: ""
            val id = seg.substringAfterLast('/').toLongOrNull()
            // Query by _ID directly: resolving up to 50 shared URIs used to load the
            // ENTIRE library table once per URI just to find a single row.
            val byId = MediaStore.MediaColumns._ID + "=?"
            if (id != null && (uri.toString().contains("media/external/images") || uri.toString().contains("/images/media"))) {
                val found = query(ctx, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, byId, arrayOf(id.toString())).firstOrNull { it.id == id }
                if (found != null) return found
            }
            if (id != null && uri.toString().contains("media/external/video")) {
                val found = query(ctx, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, byId, arrayOf(id.toString())).firstOrNull { it.id == id }
                if (found != null) return found
            }
        } catch (_: Exception) {}
        return try {
            var name = uri.lastPathSegment ?: "IMG"; var date = 0L; var w = 0; var h = 0; var size = 0L; var dur = 0L; var bucket = "Picked Photos"
            var isVideo = false
            val type = ctx.contentResolver.getType(uri) ?: ""
            isVideo = type.startsWith("video")
            ctx.contentResolver.query(uri, arrayOf(
                MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_TAKEN,
                MediaStore.MediaColumns.BUCKET_DISPLAY_NAME, MediaStore.MediaColumns.WIDTH,
                MediaStore.MediaColumns.HEIGHT, MediaStore.MediaColumns.SIZE
            ), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    name = c.getString(0) ?: name; date = c.getLong(1); bucket = c.getString(2) ?: bucket
                    w = c.getInt(3); h = c.getInt(4); size = c.getLong(5)
                }
            }
            if (w == 0 || date == 0L) {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(ctx, uri)
                    if (isVideo) dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_IMAGE_WIDTH)?.toIntOrNull() ?: w
                    h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_IMAGE_HEIGHT)?.toIntOrNull() ?: h
                } finally {
                    try { r.release() } catch (_: Exception) {}
                }
            }
            if (!isVideo && (w == 0 || date == 0L)) {
                ctx.contentResolver.openInputStream(uri)?.use { ins ->
                    val ex = ExifInterface(ins)
                    if (date == 0L) date = ex.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { parseExifDate(it) } ?: 0L
                }
            }
            MediaItem(
                id = uri.hashCode().toLong(), uri = uri, isVideo = isVideo,
                dateTakenMs = if (date == 0L) System.currentTimeMillis() else date,
                bucket = bucket, displayName = name, width = w, height = h, durationMs = dur, sizeBytes = size
            )
        } catch (_: Exception) { null }
    }

    fun parseExifDate(s: String): Long = try {
        SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(s)?.time ?: 0L
    } catch (_: Exception) { 0L }

    fun loadBitmap(ctx: Context, item: MediaItem, maxDim: Int = 1600): Bitmap? {
        if (item.isDemo) return SampleArt.bitmap(item.demoSeed ?: 0, 1200)
        if (item.isVault) return try { Vault.loadBitmapForUri(ctx, item.uri, maxDim) } catch (_: Exception) { null }
        return try {
            if (item.isVideo) {
                val r = MediaMetadataRetriever()
                val bmp = try {
                    r.setDataSource(ctx, item.uri)
                    r.getFrameAtTime(0)
                } finally {
                    try { r.release() } catch (_: Exception) {}
                }
                bmp?.let { scaleBitmap(it, maxDim) }
            } else {
                ctx.contentResolver.openInputStream(item.uri)?.use { ins ->
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeStream(ins, null, bounds)
                    val opts = BitmapFactory.Options().apply {
                        var sample = 1
                        var w = bounds.outWidth; var h = bounds.outHeight
                        while (max(w, h) / 2 >= maxDim && w > 0 && h > 0) { sample *= 2; w /= 2; h /= 2 }
                        inSampleSize = sample
                    }
                    ctx.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                        ?.let { applyExifRotation(ctx, item, it) }
                }
            }
        } catch (_: Exception) { null }
    }

    private fun applyExifRotation(ctx: Context, item: MediaItem, bmp: Bitmap): Bitmap {
        return try {
            ctx.contentResolver.openInputStream(item.uri)?.use { ins ->
                val ex = ExifInterface(ins)
                val o = ex.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                val m = android.graphics.Matrix()
                when (o) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
                    ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
                    ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
                    ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
                    else -> return bmp
                }
                Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            } ?: bmp
        } catch (_: Exception) { bmp }
    }

    fun scaleBitmap(bmp: Bitmap, maxDim: Int): Bitmap {
        val m = max(bmp.width, bmp.height); if (m <= maxDim || m == 0) return bmp
        val s = maxDim.toFloat() / m
        return Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt().coerceAtLeast(1), (bmp.height * s).toInt().coerceAtLeast(1), true)
    }

    fun loadThumbnail(ctx: Context, item: MediaItem, px: Int): Bitmap? {
        if (item.isDemo) return SampleArt.bitmap(item.demoSeed ?: 0, 600)
        if (item.isVault) return try { Vault.loadBitmapForUri(ctx, item.uri, px) } catch (_: Exception) { null }
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val bmp = ctx.contentResolver.loadThumbnail(item.uri, Size(px, px), null)
                // some providers ignore the requested size and return a huge bitmap — downscale now
                if (bmp != null && max(bmp.width, bmp.height) > px * 3 / 2) {
                    val scaled = scaleBitmap(bmp, px)
                    if (scaled !== bmp) bmp.recycle()
                    scaled
                } else bmp
            } else null
        } catch (_: Exception) {
            try { loadBitmap(ctx, item, px) } catch (_: Exception) { null }
        }
    }

    fun exifLatLon(ctx: Context, item: MediaItem): Pair<Double, Double>? {
        if (item.isDemo || item.isVideo) return item.lat?.let { it to (item.lon ?: 0.0) }
        if (item.isVault) {
            val bytes = Vault.decryptBytes(ctx, item.uri.lastPathSegment ?: return null) ?: return null
            return try {
                val ex = ExifInterface(ByteArrayInputStream(bytes)); val out = FloatArray(2)
                if (ex.getLatLong(out) && !(out[0] == 0f && out[1] == 0f)) out[0].toDouble() to out[1].toDouble()
                else parseGpsManual(bytes)
            } catch (_: Exception) { null }
        }
        return try {
            // Cap the manual-parser buffer: GPS lives in the first segments, and
            // reading a whole (potentially huge) file could OOM — which catch(Exception) can't handle.
            val bytes = ctx.contentResolver.openInputStream(item.uri)?.use { ins ->
                val buf = ByteArray(1024 * 1024)
                var total = 0
                while (total < buf.size) {
                    val n = ins.read(buf, total, buf.size - total)
                    if (n <= 0) break
                    total += n
                }
                buf.copyOf(total)
            } ?: return null
            ctx.contentResolver.openInputStream(item.uri)?.use { ins ->
                val ex = ExifInterface(ins); val out = FloatArray(2)
                // many screenshots carry a 0,0 GPS tag — that's "no location", not the Gulf of Guinea
                if (ex.getLatLong(out) && !(out[0] == 0f && out[1] == 0f)) {
                    out[0].toDouble() to out[1].toDouble()
                } else {
                    // Fallback 1: parse GPS DMS rationals from framework tags.
                    val lat = parseDms(ex.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
                    val lon = parseDms(ex.getAttribute(ExifInterface.TAG_GPS_LONGITUDE))
                    val fwPair = if (lat != null && lon != null) {
                        val latRef = ex.getAttribute(ExifInterface.TAG_GPS_LATITUDE_REF) ?: "N"
                        val lonRef = ex.getAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF) ?: "E"
                        val la = if (latRef.startsWith("S")) -lat else lat
                        val lo = if (lonRef.startsWith("W")) -lon else lon
                        if (la == 0.0 && lo == 0.0) null else la to lo
                    } else null
                    // Fallback 2: minimal manual TIFF/GPS parser (some writers' GPS IFD
                    // is skipped by the framework parser entirely).
                    fwPair ?: parseGpsManual(bytes)
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun parseDms(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        return try {
            val parts = raw.split(",").map { part ->
                val r = part.trim().split("/")
                if (r.size == 2) r[0].toDouble() / r[1].toDouble().coerceAtLeast(1.0) else part.trim().toDouble()
            }
            if (parts.size < 3) null else parts[0] + parts[1] / 60.0 + parts[2] / 3600.0
        } catch (_: Exception) { null }
    }

    /** Minimal JPEG/TIFF GPS parser used when the framework ExifInterface finds no GPS tags. */
    private fun parseGpsManual(b: ByteArray): Pair<Double, Double>? {
        try {
            if (b.size < 20 || b[0] != 0xFF.toByte() || b[1] != 0xD8.toByte()) { return null }
            var pos = 2
            var tiff = -1
            while (pos + 4 <= b.size) {
                if (b[pos] != 0xFF.toByte()) break
                val marker = b[pos + 1].toInt() and 0xFF
                if (marker == 0xDA || marker == 0xD9) break
                val segLen = ((b[pos + 2].toInt() and 0xFF) shl 8) or (b[pos + 3].toInt() and 0xFF)
                if (segLen < 2) break
                if (marker == 0xE1 && pos + 10 <= b.size &&
                    b[pos + 4] == 'E'.code.toByte() && b[pos + 5] == 'x'.code.toByte() &&
                    b[pos + 6] == 'i'.code.toByte() && b[pos + 7] == 'f'.code.toByte()
                ) { tiff = pos + 10; break }
                pos += 2 + segLen
            }
            if (tiff < 0 || tiff + 8 > b.size) { return null }
            val le = b[tiff] == 'I'.code.toByte()
            fun u16(off: Int): Int {
                val x = b[off].toInt() and 0xFF; val y = b[off + 1].toInt() and 0xFF
                return if (le) (y shl 8) or x else (x shl 8) or y
            }
            fun u32(off: Int): Long {
                val v = longArrayOf(
                    (b[off].toInt() and 0xFF).toLong(), (b[off + 1].toInt() and 0xFF).toLong(),
                    (b[off + 2].toInt() and 0xFF).toLong(), (b[off + 3].toInt() and 0xFF).toLong()
                )
                return if (le) v[0] or (v[1] shl 8) or (v[2] shl 16) or (v[3] shl 24)
                else (v[0] shl 24) or (v[1] shl 16) or (v[2] shl 8) or v[3]
            }
            val typeSize = intArrayOf(0, 1, 1, 2, 4, 8, 1, 1, 2, 4, 8, 4, 8)
            fun readIfd(ifdOff: Int): Map<Int, Pair<Int, Int>> { // tag -> (valueOffsetAbs, type)
                val out = mutableMapOf<Int, Pair<Int, Int>>()
                val count = u16(ifdOff)
                for (i in 0 until count) {
                    val e = ifdOff + 2 + i * 12
                    if (e + 12 > b.size) break
                    out[u16(e)] = (e + 8) to u16(e + 2)
                }
                return out
            }
            fun entryCount(valueOffField: Int, type: Int, countFieldOff: Int): Long = u32(countFieldOff)
            fun dataOffset(valueOffField: Int, type: Int, count: Long): Int {
                val total = (typeSize.getOrElse(type) { 1 }) * count
                return if (total <= 4) valueOffField else (tiff + u32(valueOffField)).toInt()
            }
            val ifd0Off = tiff + u32(tiff + 4).toInt()
            if (ifd0Off + 2 > b.size) return null
            val ifd0 = readIfd(ifd0Off)
            val gpsPtr = ifd0[0x8825] ?: return null
            val gpsOff = tiff + u32(gpsPtr.first).toInt()
            if (gpsOff + 2 > b.size) return null
            val gps = readIfd(gpsOff)
            fun ascii(tag: Int): String? {
                val (fieldOff, type) = gps[tag] ?: return null
                val count = entryCount(fieldOff, type, fieldOff - 4)
                val start = dataOffset(fieldOff, type, count)
                if (start + count > b.size) return null
                return String(b, start, count.toInt(), Charsets.US_ASCII).trimEnd('\u0000')
            }
            fun dms(tag: Int): Double? {
                val (fieldOff, type) = gps[tag] ?: return null
                val count = entryCount(fieldOff, type, fieldOff - 4)
                if (count < 3) return null
                val start = dataOffset(fieldOff, type, count)
                if (start + 24 > b.size) return null
                fun rational(off: Int): Double {
                    val num = u32(off).toDouble(); val den = u32(off + 4).toDouble()
                    return if (den == 0.0) 0.0 else num / den
                }
                return rational(start) + rational(start + 8) / 60.0 + rational(start + 16) / 3600.0
            }
            val lat = dms(2) ?: return null
            val lon = dms(4) ?: return null
            val la = if (ascii(1)?.startsWith("S") == true) -lat else lat
            val lo = if (ascii(3)?.startsWith("W") == true) -lon else lon
            return if (la == 0.0 && lo == 0.0) null else la to lo
        } catch (_: Exception) { return null }
    }

    data class ExifInfo(
        val make: String = "", val model: String = "", val lens: String = "",
        val exposure: String = "", val fNumber: String = "", val focal: String = "",
        val iso: String = "", val software: String = "", val width: Int = 0, val height: Int = 0,
        val videoRes: String = "", val videoFps: String = ""
    )

    fun exifInfo(ctx: Context, item: MediaItem): ExifInfo {
        if (item.isDemo) return ExifInfo(model = "Demo Camera", width = item.width, height = item.height)
        if (item.isVault) return try {
            val bytes = Vault.decryptBytes(ctx, item.uri.lastPathSegment ?: return ExifInfo(width = item.width, height = item.height))
                ?: return ExifInfo(width = item.width, height = item.height)
            val ex = ExifInterface(ByteArrayInputStream(bytes))
            ExifInfo(
                make = ex.getAttribute(ExifInterface.TAG_MAKE) ?: "",
                model = ex.getAttribute(ExifInterface.TAG_MODEL) ?: "",
                lens = ex.getAttribute("LensModel") ?: "",
                exposure = ex.getAttribute(ExifInterface.TAG_EXPOSURE_TIME) ?: "",
                fNumber = ex.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { "ƒ/$it" } ?: "",
                focal = ex.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { "${it}mm" } ?: "",
                iso = ex.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)?.let { "ISO $it" } ?: "",
                software = ex.getAttribute(ExifInterface.TAG_SOFTWARE) ?: "",
                width = item.width, height = item.height
            )
        } catch (_: Exception) { ExifInfo(width = item.width, height = item.height) }
        return try {
            if (item.isVideo) {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(ctx, item.uri)
                    ExifInfo(
                        model = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: "",
                        videoRes = "${item.width} × ${item.height}",
                        videoFps = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE) ?: ""
                    )
                } finally {
                    try { r.release() } catch (_: Exception) {}
                }
            } else {
                ctx.contentResolver.openInputStream(item.uri)?.use { ins ->
                    val ex = ExifInterface(ins)
                    ExifInfo(
                        make = ex.getAttribute(ExifInterface.TAG_MAKE) ?: "",
                        model = ex.getAttribute(ExifInterface.TAG_MODEL) ?: "",
                        lens = ex.getAttribute("LensModel") ?: "",
                        exposure = ex.getAttribute(ExifInterface.TAG_EXPOSURE_TIME) ?: "",
                        fNumber = ex.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { "ƒ/$it" } ?: "",
                        focal = ex.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { "${it}mm" } ?: "",
                        iso = ex.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)?.let { "ISO $it" } ?: "",
                        software = ex.getAttribute(ExifInterface.TAG_SOFTWARE) ?: "",
                        width = item.width, height = item.height
                    )
                } ?: ExifInfo(width = item.width, height = item.height)
            }
        } catch (_: Exception) { ExifInfo(width = item.width, height = item.height) }
    }

    fun saveBitmapCopy(ctx: Context, bitmap: Bitmap, baseName: String): Uri? {
        val name = "IMG_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(java.util.Date()) + "_edited.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/GaneshGallery")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        var saved = false
        try {
            ctx.contentResolver.openOutputStream(uri)?.use { out -> saved = bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out) }
        } catch (_: Exception) { saved = false }
        if (!saved) {
            // don't leave an empty/corrupt IS_PENDING row behind (same failure mode
            // B15 fixed for duplicateItem, this path was missed)
            try { ctx.contentResolver.delete(uri, null, null) } catch (_: Exception) {}
            return null
        }
        if (Build.VERSION.SDK_INT >= 29) {
            values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
            ctx.contentResolver.update(uri, values, null, null)
        }
        return uri
    }

    fun duplicateItem(ctx: Context, item: MediaItem): Uri? {
        if (item.isDemo) {
            val bmp = SampleArt.bitmap(item.demoSeed ?: 0, 1200) ?: return null
            return saveBitmapCopy(ctx, bmp, item.baseName)
        }
        return try {
            val isVideo = item.isVideo
            val uriOut = if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val mime = ctx.contentResolver.getType(item.uri) ?: if (isVideo) "video/mp4" else "image/jpeg"
            val ext = item.extension.ifBlank { if (isVideo) "mp4" else "jpg" }
            val name = item.baseName + " copy." + ext
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, if (isVideo) "Movies/GaneshGallery" else "Pictures/GaneshGallery")
                if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val dest = ctx.contentResolver.insert(uriOut, values) ?: return null
            var copied = false
            try {
                ctx.contentResolver.openInputStream(item.uri)?.use { input ->
                    ctx.contentResolver.openOutputStream(dest)?.use { out -> input.copyTo(out); copied = true }
                }
            } catch (_: Exception) { copied = false }
            if (!copied) {
                // don't leave an empty IS_PENDING row orphaned in MediaStore
                try { ctx.contentResolver.delete(dest, null, null) } catch (_: Exception) {}
                return null
            }
            if (Build.VERSION.SDK_INT >= 29) {
                values.clear(); values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                ctx.contentResolver.update(dest, values, null, null)
            }
            dest
        } catch (_: Exception) { null }
    }

    fun adjustDate(ctx: Context, item: MediaItem, newMs: Long): Boolean {
        if (item.isDemo) return false
        return try {
            val v = ContentValues().apply { put(MediaStore.MediaColumns.DATE_TAKEN, newMs) }
            ctx.contentResolver.update(item.uri, v, null, null) > 0
        } catch (_: Exception) { false }
    }
}

/** True on low-RAM devices (typically ≤2GB): used to cap bitmap sizes and backdrop-blur radii. */
fun isLowRamDevice(ctx: Context): Boolean =
    (ctx.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true)

// ---------------------------------------------------------------- thumbnails cache

object ThumbCache {
    // 80 MB of thumbnails: at the small sizes the grid requests (~256px ≈ 256 KB)
    // this holds ~300 photos, so fast scrolling no longer re-decodes constantly.
    private val cache = object : LruCache<String, Bitmap>(80 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }
    fun get(key: String): Bitmap? = synchronized(cache) { cache.get(key) }
    fun put(key: String, bmp: Bitmap) { synchronized(cache) { cache.put(key, bmp) } }
    fun clear() { synchronized(cache) { cache.evictAll() } }
}

/**
 * Coalescing thumbnail loader. Requests are bucketed to a few standard sizes
 * (so the same photo asked at 300px and 340px shares one decode), concurrent
 * requests for the same photo share one in-flight decode, and grids can
 * prefetch upcoming rows so scrolling never waits on disk.
 */
object ThumbLoader {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val inFlight = ConcurrentHashMap<String, Deferred<Bitmap?>>()

    fun bucket(px: Int): Int = when {
        px <= 160 -> 160
        px <= 256 -> 256
        px <= 384 -> 384
        else -> 512
    }

    fun cacheKey(item: MediaItem, px: Int): String = item.key + "@" + bucket(px)

    fun deferred(ctx: Context, item: MediaItem, px: Int): Deferred<Bitmap?> {
        val key = cacheKey(item, px)
        ThumbCache.get(key)?.let { return CompletableDeferred(it) }
        return inFlight.computeIfAbsent(key) {
            scope.async {
                try {
                    val bmp = PhotoRepository.loadThumbnail(ctx.applicationContext, item, bucket(px))
                    if (bmp != null) ThumbCache.put(key, bmp)
                    bmp
                } catch (_: Exception) { null } finally {
                    // otherwise this map grows by one entry per photo ever requested
                    inFlight.remove(key)
                }
            }
        }
    }

    suspend fun awaitThumb(ctx: Context, item: MediaItem, px: Int): Bitmap? =
        deferred(ctx, item, px).await()

    fun prefetch(ctx: Context, items: List<MediaItem>, px: Int) {
        for (item in items) {
            if (ThumbCache.get(cacheKey(item, px)) == null) deferred(ctx, item, px)
        }
    }
}

// face detection (People) — runs off the main thread, results feed clustering in the UI
object FaceClusterer {
    /** quality: ML Kit eyes-open/smile score (0.5 for the framework-detector fallback). */
    data class FaceHit(val item: MediaItem, val cx: Float, val cy: Float, val hist: FloatArray, val crop: Bitmap?, val quality: Float = 0.5f)

    fun detect(ctx: Context, items: List<MediaItem>, limit: Int = 80): List<FaceHit> {
        val hits = mutableListOf<FaceHit>()
        val photos = items.filter { !it.isVideo && !it.isDemo && !it.isScreenshot && !it.isVault }.take(limit)
        // ML Kit first (bounding boxes + eyes-open/smile quality); the framework
        // FaceDetector remains the fallback when Play services/model are unavailable.
        val mlClient = try {
            FaceDetection.getClient(
                FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                    .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                    .setMinFaceSize(0.15f)
                    .build()
            )
        } catch (_: Exception) { null }
        try {
            for (item in photos) {
                try {
                    val bmp = PhotoRepository.loadBitmap(ctx, item, 384) ?: continue
                    val rgb = if (bmp.config == Bitmap.Config.RGB_565) bmp else bmp.copy(Bitmap.Config.RGB_565, true)
                    fun addHit(midX: Float, midY: Float, quality: Float) {
                        val cx = (midX / rgb.width).coerceIn(0f, 1f); val cy = (midY / rgb.height).coerceIn(0f, 1f)
                        // simple colour histogram of the face patch -> crude identity signature
                        val hist = FloatArray(12)
                        val box = 90
                        val x0 = (midX - box / 2).toInt().coerceIn(0, max(0, rgb.width - 1))
                        val y0 = (midY - box / 2).toInt().coerceIn(0, max(0, rgb.height - 1))
                        val w = min(box, rgb.width - x0); val h = min(box, rgb.height - y0)
                        if (w > 8 && h > 8) {
                            val patch = Bitmap.createBitmap(rgb, x0, y0, w, h)
                            val small = Bitmap.createScaledBitmap(patch, 12, 12, true)
                            for (y in 0 until 12) for (x in 0 until 12) {
                                val px = small.getPixel(x, y)
                                hist[0] += android.graphics.Color.red(px) / 255f
                                hist[1] += android.graphics.Color.green(px) / 255f
                                hist[2] += android.graphics.Color.blue(px) / 255f
                                hist[3] += ((android.graphics.Color.red(px) + android.graphics.Color.green(px) + android.graphics.Color.blue(px)) / 765f)
                            }
                            val crop = try { Bitmap.createScaledBitmap(patch, 160, 160, true) } catch (_: Exception) { null }
                            hits += FaceHit(item, cx, cy, hist, crop, quality.coerceIn(0f, 1f))
                        }
                    }
                    var usedMl = false
                    if (mlClient != null) {
                        try {
                            val faces = com.google.android.gms.tasks.Tasks.await(
                                mlClient.process(InputImage.fromBitmap(rgb, 0)), 8, java.util.concurrent.TimeUnit.SECONDS
                            )
                            if (!faces.isNullOrEmpty()) {
                                usedMl = true
                                for (face in faces) {
                                    val b = face.boundingBox
                                    val q = (((face.leftEyeOpenProbability ?: 0.5f) + (face.rightEyeOpenProbability ?: 0.5f)) / 2f) * 0.7f +
                                        (face.smilingProbability ?: 0.5f) * 0.3f
                                    addHit(b.exactCenterX(), b.exactCenterY(), q)
                                }
                            }
                        } catch (_: Exception) {}
                    }
                    if (!usedMl) {
                        val detector = FaceDetector(rgb.width, rgb.height, 4)
                        val faces = arrayOfNulls<FaceDetector.Face>(4)
                        val n = detector.findFaces(rgb, faces)
                        for (i in 0 until n) {
                            val f = faces[i] ?: continue
                            val mid = android.graphics.PointF(); f.getMidPoint(mid); val eyes = f.eyesDistance()
                            if (eyes <= 0f) continue
                            addHit(mid.x, mid.y, 0.5f)
                        }
                    }
                } catch (_: Exception) {}
            }
        } finally {
            try { mlClient?.close() } catch (_: Exception) {}
        }
        return hits
    }

    fun cluster(hits: List<FaceHit>): List<PersonCluster> {
        val groups = mutableListOf<MutableList<FaceHit>>()
        fun dist(a: FloatArray, b: FloatArray): Float {
            var s = 0f; for (i in a.indices) s += abs(a[i] - b[i]); return s / a.size.coerceAtLeast(1)
        }
        for (h in hits) {
            val g = groups.firstOrNull { g -> dist(g.first().hist, h.hist) < 1.6f }
            if (g != null) g += h else groups += mutableListOf(h)
        }
        val raw = groups.map { g ->
            // cover = highest-quality shot (eyes open / smiling), then largest crop
            val cover = g.maxWithOrNull(compareBy<FaceHit> { it.quality }.thenBy { it.crop?.width ?: 0 }) ?: g.first()
            val petNamed = (cover.item.bucket + " " + cover.item.displayName).lowercase().let {
                it.contains("pet") || it.contains("dog") || it.contains("cat")
            }
            PersonCluster(
                // Stable across rescans, and unique even when one photo (the cover)
                // contains two faces in different clusters: include the quantized
                // face centre so the two clusters never share an id.
                id = "person_" + cover.item.key.hashCode() + "_" + (cover.cx * 20).toInt() + "_" + (cover.cy * 20).toInt(),
                items = g.map { it.item }.distinctBy { it.key },
                cover = cover.item, faceCx = cover.cx, faceCy = cover.cy,
                displayName = if (petNamed) "Pets" else ""
            )
        }
        // Defensive merge in the unlikely event two clusters still share an id.
        return raw.groupBy { it.id }.values.map { sameId ->
            if (sameId.size == 1) sameId.first()
            else {
                val main = sameId.maxByOrNull { it.items.size }!!
                main.copy(
                    items = sameId.flatMap { it.items }.distinctBy { it.key },
                    displayName = sameId.firstOrNull { it.displayName.isNotBlank() }?.displayName ?: ""
                )
            }
        }.filter { it.items.isNotEmpty() }.sortedByDescending { it.items.size }
    }
}

// ---------------------------------------------------------------- sample / demo photos (shown until the real library has photos)

object SampleArt {
    private val palettes = listOf(
        listOf(0xFF2B4C8C.toInt(), 0xFF7FB2E5.toInt(), 0xFFF7C873.toInt(), 0xFF1E2A4A.toInt()),
        listOf(0xFFFF8C5A.toInt(), 0xFFFF5E7A.toInt(), 0xFF5A3D8A.toInt(), 0xFF241A3E.toInt()),
        listOf(0xFF0E7C6B.toInt(), 0xFF4FD1A5.toInt(), 0xFFD9F99D.toInt(), 0xFF083344.toInt()),
        listOf(0xFFB5179E.toInt(), 0xFF7209B7.toInt(), 0xFF4361EE.toInt(), 0xFF10002B.toInt()),
        listOf(0xFFF59E0B.toInt(), 0xFFEF4444.toInt(), 0xFF7C2D12.toInt(), 0xFF1C0A00.toInt()),
        listOf(0xFF38BDF8.toInt(), 0xFF818CF8.toInt(), 0xFFE0E7FF.toInt(), 0xFF172554.toInt())
    )
    private val cache = object : LruCache<Int, Bitmap>(16 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun bitmap(seed: Int, size: Int = 800): Bitmap? {
        synchronized(cache) { cache.get(seed)?.let { if (it.width >= size) return it } }
        val bmp = try { render(seed, size) } catch (_: Exception) { return null }
        synchronized(cache) { cache.put(seed, bmp) }
        return bmp
    }

    private fun render(seed: Int, size: Int): Bitmap {
        val rnd = Random(seed * 7919 + 13)
        val pal = palettes[abs(seed) % palettes.size]
        val portrait = seed % 3 == 1
        val w = if (portrait) (size * 0.75).toInt() else size
        val h = size
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sky = Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(), pal[0], pal[1], android.graphics.Shader.TileMode.CLAMP) }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), sky)
        // sun / moon
        val sun = Paint().apply { color = pal[2] }
        c.drawCircle(w * (0.25f + rnd.nextFloat() * 0.5f), h * 0.28f, w * 0.09f, sun)
        val glow = Paint().apply { color = pal[2]; alpha = 60 }
        c.drawCircle(w * 0.5f, h * 0.28f, w * 0.18f, glow)
        // stars
        val star = Paint().apply { color = android.graphics.Color.WHITE; alpha = 180 }
        repeat(40) { c.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h * 0.5f, 2.5f, star) }
        // mountain layers
        for (layer in 0..2) {
            val p = Paint().apply { color = pal[3]; alpha = 90 + layer * 55 }
            val path = android.graphics.Path()
            val baseY = h * (0.55f + layer * 0.13f)
            path.moveTo(0f, h.toFloat())
            var x = 0f; var y = baseY
            while (x < w) { path.lineTo(x, y); x += w * (0.08f + rnd.nextFloat() * 0.12f); y = baseY + (rnd.nextFloat() - 0.5f) * h * 0.16f }
            path.lineTo(w.toFloat(), h.toFloat()); path.close()
            c.drawPath(path, p)
        }
        // ground trees silhouette
        val tree = Paint().apply { color = 0xFF06110D.toInt() }
        repeat(9) {
            val tx = rnd.nextFloat() * w; val th = h * (0.08f + rnd.nextFloat() * 0.12f)
            val tri = android.graphics.Path(); tri.moveTo(tx - th * 0.35f, h.toFloat()); tri.lineTo(tx, h - th); tri.lineTo(tx + th * 0.35f, h.toFloat()); tri.close()
            c.drawPath(tri, tree)
        }
        return bmp
    }

    fun demoItems(): List<MediaItem> {
        val buckets = listOf("Camera", "Camera", "Camera", "Trips · Mountains", "Family", "Screenshots", "Camera", "Travel · Coast")
        val now = Calendar.getInstance()
        return (0 until 18).map { i ->
            val cal = Calendar.getInstance(); cal.timeInMillis = now.timeInMillis
            cal.add(Calendar.MONTH, -(i / 3)); cal.add(Calendar.DAY_OF_YEAR, -(i * 11 % 27))
            cal.add(Calendar.HOUR_OF_DAY, i % 12); cal.set(Calendar.MINUTE, (i * 7) % 60)
            val portrait = i % 3 == 1
            val uri = Uri.parse("ganeshgallery://demo/$i")
            MediaItem(
                id = -(i + 1).toLong(), uri = uri, isVideo = false,
                dateTakenMs = cal.timeInMillis,
                bucket = buckets[i % buckets.size],
                displayName = if (i % 7 == 6) "Screenshot_2026_$i.png" else "IMG_04${String.format("%02d", i)}.jpg",
                width = if (portrait) 1080 else 1600, height = if (portrait) 1440 else 1200,
                sizeBytes = 2_400_000L + i * 137_000L,
                storeFavorite = i % 5 == 0,
                demoSeed = i
            )
        }.sortedByDescending { it.dateTakenMs }
    }
}

// ---------------------------------------------------------------- intents / actions helpers

fun shareItems(ctx: Context, items: List<MediaItem>, title: String = "Share") {
    if (items.isEmpty()) return
    try {
        if (items.size == 1) {
            val it = items.first()
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = if (it.isVideo) "video/*" else "image/*"
                putExtra(Intent.EXTRA_STREAM, it.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(intent, title))
        } else {
            val uris = ArrayList(itToUri(items))
            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = if (items.all { it.isVideo }) "video/*" else "image/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(intent, title))
        }
    } catch (_: Exception) {}
}
private fun itToUri(items: List<MediaItem>) = items.map { it.uri }

fun shareUriFile(ctx: Context, bmp: Bitmap): Uri? {
    return try {
        val dir = File(ctx.cacheDir, "share"); dir.mkdirs()
        val f = File(dir, "photo_" + System.currentTimeMillis() + ".jpg")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    } catch (_: Exception) { null }
}
