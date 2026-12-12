package com.ganesh.gallery

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.ByteArrayOutputStream

/**
 * Minimal GIF89a encoder: shared median-cut palette (sampled across frames),
 * per-frame nearest-color mapping (cached over RGB555 keys), standard LZW GIF
 * compression, infinite loop. Quality is "good enough for sharing" — frames
 * are expected pre-scaled (<=640px wide) by the caller.
 */
object GifEncoder {

    private class Box(val pixels: IntArray) {
        fun range(channel: Int): Int {
            var min = 255; var max = 0
            for (p in pixels) {
                val v = when (channel) {
                    0 -> (p shr 16) and 0xFF
                    1 -> (p shr 8) and 0xFF
                    else -> p and 0xFF
                }
                if (v < min) min = v
                if (v > max) max = v
            }
            return max - min
        }
        fun channelRange(): Pair<Int, Int> {
            val ranges = intArrayOf(range(0), range(1), range(2))
            var best = 0
            for (i in 1..2) if (ranges[i] > ranges[best]) best = i
            return best to ranges[best]
        }
        fun average(): Int {
            if (pixels.isEmpty()) return 0
            var r = 0L; var g = 0L; var b = 0L
            for (p in pixels) {
                r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
            }
            val n = pixels.size
            return ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
        }
    }

    private fun buildPalette(frames: List<Bitmap>, maxColors: Int = 256): IntArray {
        val samples = mutableListOf<Int>()
        for (f in frames) {
            val w = f.width; val h = f.height
            val px = IntArray(w * h)
            f.getPixels(px, 0, w, 0, 0, w, h)
            val step = maxOf(1, (w * h) / 20000)
            var i = 0
            while (i < px.size) {
                samples += px[i] and 0xFFFFFF
                i += step
            }
        }
        if (samples.isEmpty()) return intArrayOf(0)
        var boxes = listOf(Box(samples.toIntArray()))
        while (boxes.size < maxColors) {
            val idx = boxes.indices.maxByOrNull { boxes[it].channelRange().second } ?: break
            val box = boxes[idx]
            val (channel, range) = box.channelRange()
            if (range == 0 || box.pixels.size < 2) break
            val sorted = box.pixels.sortedBy { p ->
                when (channel) {
                    0 -> (p shr 16) and 0xFF
                    1 -> (p shr 8) and 0xFF
                    else -> p and 0xFF
                }
            }.toIntArray()
            val mid = sorted.size / 2
            if (mid <= 0 || mid >= sorted.size) break
            val a = Box(sorted.copyOfRange(0, mid))
            val b = Box(sorted.copyOfRange(mid, sorted.size))
            boxes = boxes.toMutableList().apply {
                removeAt(idx); add(a); add(b)
            }
        }
        val palette = boxes.map { it.average() }.toIntArray()
        return if (palette.size < 256) palette + IntArray(256 - palette.size) { 0 } else palette
    }

    private fun nearestIndex(palette: IntArray, rgb: Int, cache: MutableMap<Int, Int>): Int {
        val key = rgb and 0xFFFFFF
        cache[key]?.let { return it }
        val r = (rgb shr 16) and 0xFF; val g = (rgb shr 8) and 0xFF; val b = rgb and 0xFF
        var best = 0; var bestDist = Int.MAX_VALUE
        for (i in palette.indices) {
            val p = palette[i]
            val dr = r - ((p shr 16) and 0xFF); val dg = g - ((p shr 8) and 0xFF); val db = b - (p and 0xFF)
            val d = dr * dr * 3 + dg * dg * 4 + db * db * 2
            if (d < bestDist) { bestDist = d; best = i; if (d == 0) break }
        }
        cache[key] = best
        return best
    }

    private class BitWriter(private val out: ByteArrayOutputStream) {
        private var buffer = 0
        private var bits = 0
        fun write(code: Int, size: Int) {
            buffer = buffer or (code shl bits)
            bits += size
            while (bits >= 8) {
                out.write(buffer and 0xFF)
                buffer = buffer ushr 8
                bits -= 8
            }
        }
        fun flush() {
            if (bits > 0) {
                out.write(buffer and 0xFF)
                buffer = 0; bits = 0
            }
        }
    }

    private fun lzwEncode(indices: IntArray, minCodeSize: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val writer = BitWriter(out)
        val clearCode = 1 shl minCodeSize
        val eoiCode = clearCode + 1
        var nextCode: Int = eoiCode + 1
        var codeSize: Int = minCodeSize + 1
        var dict: MutableMap<Int, Int> = HashMap()
        fun reset() {
            dict = HashMap()
            nextCode = eoiCode + 1
            codeSize = minCodeSize + 1
        }
        reset()
        writer.write(clearCode, codeSize)
        if (indices.isEmpty()) {
            writer.write(eoiCode, codeSize)
            writer.flush()
            return out.toByteArray()
        }
        var prefix = indices[0]
        for (i in 1 until indices.size) {
            val k = indices[i]
            val key = (prefix shl 8) or k
            val existing = dict[key]
            if (existing != null) {
                prefix = existing
                continue
            }
            writer.write(prefix, codeSize)
            dict[key] = nextCode
            nextCode++
            if (nextCode - 1 >= (1 shl codeSize) && codeSize < 12) codeSize++
            if (nextCode > 4094) {
                writer.write(clearCode, codeSize)
                reset()
            }
            prefix = k
        }
        writer.write(prefix, codeSize)
        writer.write(eoiCode, codeSize)
        writer.flush()
        return out.toByteArray()
    }

    fun encode(frames: List<Bitmap>, fps: Int = 8): ByteArray? {
        if (frames.isEmpty()) return null
        val w = frames[0].width; val h = frames[0].height
        if (w <= 0 || h <= 0) return null
        val palette = buildPalette(frames)
        val delayHundredths = (100 / maxOf(1, fps)).coerceIn(2, 100)
        val out = ByteArrayOutputStream()
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        // logical screen descriptor
        out.write(w and 0xFF); out.write((w shr 8) and 0xFF)
        out.write(h and 0xFF); out.write((h shr 8) and 0xFF)
        out.write(0xF7) // GCT present, 256 colors
        out.write(0)    // background color index
        out.write(0)    // pixel aspect
        for (c in palette) {
            out.write((c shr 16) and 0xFF); out.write((c shr 8) and 0xFF); out.write(c and 0xFF)
        }
        // NETSCAPE2.0 loop extension (infinite)
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 0x0B))
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(3, 1, 0, 0, 0))
        val cache = HashMap<Int, Int>()
        for (f in frames) {
            val fw = f.width; val fh = f.height
            val px = IntArray(fw * fh)
            f.getPixels(px, 0, fw, 0, 0, fw, fh)
            val indices = IntArray(fw * fh) { nearestIndex(palette, px[it], cache) }
            // graphic control extension
            out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0,
                (delayHundredths and 0xFF).toByte(), ((delayHundredths shr 8) and 0xFF).toByte(), 0, 0))
            // image descriptor
            out.write(0x2C)
            out.write(byteArrayOf(0, 0, 0, 0,
                (fw and 0xFF).toByte(), ((fw shr 8) and 0xFF).toByte(),
                (fh and 0xFF).toByte(), ((fh shr 8) and 0xFF).toByte(), 0))
            val minCodeSize = 8
            out.write(minCodeSize)
            val compressed = lzwEncode(indices, minCodeSize)
            var offset = 0
            while (offset < compressed.size) {
                val chunk = minOf(255, compressed.size - offset)
                out.write(chunk)
                out.write(compressed, offset, chunk)
                offset += chunk
            }
            out.write(0)
        }
        out.write(0x3B)
        return out.toByteArray()
    }

    fun saveGif(ctx: Context, frames: List<Bitmap>, fps: Int = 8, baseName: String = "anim"): Uri? {
        val scaled = frames.map { f ->
            if (f.width > 640) {
                val s = 640f / f.width
                Bitmap.createScaledBitmap(f, 640, (f.height * s).toInt().coerceAtLeast(1), true)
            } else f
        }
        val bytes = encode(scaled, fps) ?: return null
        val name = baseName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "anim" } + ".gif"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/gif")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/GaneshGallery")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.IS_PENDING, 1)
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
        if (Build.VERSION.SDK_INT >= 29) {
            values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
            ctx.contentResolver.update(uri, values, null, null)
        }
        return uri
    }
}
