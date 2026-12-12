package com.ganesh.gallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs

/** On-device duplicate detection (average perceptual hash), burst grouping and sharpness scoring. */
object DuplicateFinder {

    /** 64-bit average hash from a small thumbnail. Null when the photo can't be decoded. */
    fun aHash(ctx: Context, item: MediaItem): Long? {
        val bmp = PhotoRepository.loadThumbnail(ctx, item, 64) ?: return null
        return try {
            val small = Bitmap.createScaledBitmap(bmp, 8, 8, true)
            val grays = IntArray(64)
            var sum = 0L
            for (y in 0 until 8) for (x in 0 until 8) {
                val px = small.getPixel(x, y)
                val g = (0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)).toInt()
                grays[y * 8 + x] = g; sum += g
            }
            val avg = sum / 64
            var hash = 0L
            for (i in 0 until 64) if (grays[i] >= avg) hash = hash or (1L shl i)
            hash
        } catch (_: Exception) { null }
    }

    private fun hamming(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    /** Groups of visually duplicate images (Hamming distance ≤ 6 on the 64-bit aHash). */
    fun find(ctx: Context, items: List<MediaItem>, maxDistance: Int = 6): List<List<MediaItem>> {
        val hashed = items.mapNotNull { item -> aHash(ctx, item)?.let { item to it } }
        val groups = mutableListOf<MutableList<Pair<MediaItem, Long>>>()
        for ((item, hash) in hashed) {
            val g = groups.firstOrNull { hamming(it.first().second, hash) <= maxDistance }
            if (g != null) g += item to hash else groups += mutableListOf(item to hash)
        }
        return groups.map { it.map { e -> e.first } }.filter { it.size >= 2 }.sortedByDescending { it.size }
    }

    /** Burst groups: same-album shots within a 2s window from the first shot, 3+ shots.
     *  (Window-from-first-shot, not chaining — a camera burst spans under a second.) */
    fun bursts(items: List<MediaItem>): List<List<MediaItem>> {
        val sorted = items.filter { !it.isVideo }.sortedByDescending { it.dateTakenMs }
        val groups = mutableListOf<MutableList<MediaItem>>()
        var cur = mutableListOf<MediaItem>()
        var windowStart: MediaItem? = null
        for (it in sorted) {
            val start = windowStart
            if (start != null && it.bucket == start.bucket && abs(it.dateTakenMs - start.dateTakenMs) <= 2000L && cur.size < 30) {
                cur += it
            } else {
                if (cur.size >= 3) groups += cur
                cur = mutableListOf(it)
                windowStart = it
            }
        }
        if (cur.size >= 3) groups += cur
        return groups
    }

    /** Laplacian-detail variance on a small thumbnail — higher = sharper. */
    fun sharpness(ctx: Context, item: MediaItem): Double {
        val bmp = PhotoRepository.loadThumbnail(ctx, item, 256) ?: return 0.0
        return try {
            val w = bmp.width; val h = bmp.height
            if (w < 8 || h < 8) return 0.0
            val small = Bitmap.createScaledBitmap(bmp, 64, 64, true)
            fun gray(x: Int, y: Int): Double {
                val px = small.getPixel(x, y)
                return 0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)
            }
            var sum = 0.0; var sumSq = 0.0; var n = 0
            for (y in 1 until 63) for (x in 1 until 63) {
                val lap = 4 * gray(x, y) - gray(x - 1, y) - gray(x + 1, y) - gray(x, y - 1) - gray(x, y + 1)
                sum += lap; sumSq += lap * lap; n++
            }
            if (n == 0) 0.0 else {
                val mean = sum / n
                sumSq / n - mean * mean
            }
        } catch (_: Exception) { 0.0 }
    }

    /** The keeper of a duplicate set: favorite first, then sharpest, then largest file. */
    fun pickBest(ctx: Context, group: List<MediaItem>, isFav: (MediaItem) -> Boolean): MediaItem {
        return group.maxByOrNull { item ->
            (if (isFav(item)) 1_000_000.0 else 0.0) + sharpness(ctx, item) + item.sizeBytes / 100_000.0
        } ?: group.first()
    }

    /** Sharpest shot of a burst (for "Select Best"). */
    fun sharpest(ctx: Context, group: List<MediaItem>): MediaItem =
        group.maxByOrNull { sharpness(ctx, it) } ?: group.first()
}

/**
 * "More Like This" visual similarity: 4×4×4 RGB histogram intersection +
 * ML Kit label overlap (existing on-device index) + same person/bucket.
 * Runs on IO; candidates are capped so it stays snappy.
 */
object VisualSimilarity {

    fun colorHist(ctx: Context, item: MediaItem): FloatArray? {
        val bmp = PhotoRepository.loadThumbnail(ctx, item, 64) ?: return null
        return try {
            val hist = FloatArray(64)
            val w = bmp.width; val h = bmp.height
            if (w < 4 || h < 4) return null
            val stepX = maxOf(1, w / 32); val stepY = maxOf(1, h / 32)
            var n = 0
            var y = 0
            while (y < h) {
                var x = 0
                while (x < w) {
                    val c = bmp.getPixel(x, y)
                    val idx = ((Color.red(c) shr 6) shl 4) or ((Color.green(c) shr 6) shl 2) or (Color.blue(c) shr 6)
                    hist[idx]++
                    n++
                    x += stepX
                }
                y += stepY
            }
            if (n > 0) for (i in hist.indices) hist[i] /= n
            hist
        } catch (_: Exception) { null }
    }

    private fun intersection(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += minOf(a[i], b[i])
        return s
    }

    fun findSimilar(ctx: Context, target: MediaItem, items: List<MediaItem>, ctrl: GalleryController, limit: Int = 60): List<MediaItem> {
        val targetHist = colorHist(ctx, target) ?: return emptyList()
        val targetLabels = ctrl.labelsForItem(target).map { it.lowercase() }.toSet()
        val targetPeople = ctrl.people.filter { p -> p.items.any { it.key == target.key } }.map { it.id }.toSet()
        val candidates = items.filter { it.key != target.key && !it.isVideo && !it.isDemo && !it.isVault }.take(300)
        val scored = candidates.mapNotNull { cand ->
            val hist = colorHist(ctx, cand) ?: return@mapNotNull null
            val labels = ctrl.labelsForItem(cand).map { it.lowercase() }.toSet()
            val jaccard = if (targetLabels.isEmpty() && labels.isEmpty()) 0f
                else {
                    val inter = targetLabels.count { it in labels }
                    val union = (targetLabels + labels).size.coerceAtLeast(1)
                    inter.toFloat() / union
                }
            val samePerson = targetPeople.isNotEmpty() && ctrl.people.any { p ->
                p.id in targetPeople && p.items.any { it.key == cand.key }
            }
            var score = intersection(targetHist, hist) * 30f + jaccard * 40f
            if (cand.bucket == target.bucket) score += 10f
            if (samePerson) score += 20f
            if (ctrl.isFav(cand)) score += 5f
            cand to score
        }
        return scored.filter { it.second > 8f }.sortedByDescending { it.second }.take(limit).map { it.first }
    }
}
