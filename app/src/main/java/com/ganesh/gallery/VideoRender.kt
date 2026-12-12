package com.ganesh.gallery

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Frame-by-frame H.264 rendering pipeline shared by:
 *  - Memories auto-movie export (Ken Burns slideshow -> .mp4)
 *  - Pro video export (trim + filter + speed/ramp + optional music)
 *
 * Frames are supplied as [Bitmap]s at the encoder size; audio (when requested)
 * is copied sample-by-sample from a MediaExtractor and interleaved by PTS.
 */
object VideoRender {

    private fun align16(v: Int): Int = (v + 15) / 16 * 16

    /** NV12 (semi-planar packed UV) conversion — what most hardware encoders actually negotiate. */
    fun bitmapToNv12(src: Bitmap, stride: Int, sliceHeight: Int): ByteArray {
        val w = src.width; val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val ySize = stride * sliceHeight
        val uvSize = stride * (sliceHeight / 2)
        val out = ByteArray(ySize + uvSize)
        fun clamp(v: Int) = v.coerceIn(0, 255)
        for (y in 0 until h) {
            val rowOff = y * w
            val yOff = y * stride
            for (x in 0 until w) {
                val c = pixels[rowOff + x]
                val r = android.graphics.Color.red(c); val g = android.graphics.Color.green(c); val b = android.graphics.Color.blue(c)
                out[yOff + x] = clamp(((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte()
            }
        }
        val uvW = w / 2; val uvH = h / 2; val uvBase = ySize
        for (y in 0 until uvH) {
            for (x in 0 until uvW) {
                val c = pixels[(y * 2) * w + x * 2]
                val r = android.graphics.Color.red(c); val g = android.graphics.Color.green(c); val b = android.graphics.Color.blue(c)
                val u = clamp(((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128)
                val v = clamp(((112 * r - 94 * g - 18 * b + 128) shr 8) + 128)
                val idx = uvBase + y * stride + x * 2
                out[idx] = u.toByte()
                out[idx + 1] = v.toByte()
            }
        }
        return out
    }

    /** Convert a bitmap to packed YUV420 planar (with stride/slice padding) for the encoder. */
    fun bitmapToYuv420(src: Bitmap, stride: Int, sliceHeight: Int): ByteArray {
        val w = src.width; val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val ySize = stride * sliceHeight
        val uvSize = stride * (sliceHeight / 2)
        val out = ByteArray(ySize + uvSize * 2)
        fun clamp(v: Int) = v.coerceIn(0, 255)
        for (y in 0 until h) {
            val rowOff = y * w
            val yOff = y * stride
            for (x in 0 until w) {
                val c = pixels[rowOff + x]
                val r = android.graphics.Color.red(c); val g = android.graphics.Color.green(c); val b = android.graphics.Color.blue(c)
                out[yOff + x] = clamp(((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte()
            }
        }
        val uvW = w / 2; val uvH = h / 2; val uBase = ySize; val vBase = ySize + uvSize
        for (y in 0 until uvH) {
            for (x in 0 until uvW) {
                val c = pixels[(y * 2) * w + x * 2]
                val r = android.graphics.Color.red(c); val g = android.graphics.Color.green(c); val b = android.graphics.Color.blue(c)
                val u = clamp(((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128)
                val v = clamp(((112 * r - 94 * g - 18 * b + 128) shr 8) + 128)
                val idx = y * stride + x
                out[uBase + idx] = u.toByte()
                out[vBase + idx] = v.toByte()
            }
        }
        return out
    }

    fun copyFileToMovies(ctx: Context, tmp: File, displayName: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/GaneshGallery")
            if (android.os.Build.VERSION.SDK_INT >= 29) put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        var dest: Uri? = null
        var completed = false
        try {
            dest = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            var copied = false
            ctx.contentResolver.openOutputStream(dest)?.use { out ->
                tmp.inputStream().use { it.copyTo(out); copied = true }
            }
            if (!copied) return null
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
                ctx.contentResolver.update(dest, values, null, null)
            }
            completed = true
            return dest
        } catch (_: Exception) {
            return null
        } finally {
            if (!completed && dest != null) {
                try { ctx.contentResolver.delete(dest, null, null) } catch (_: Exception) {}
            }
        }
    }

    class FrameEncoder(
        private val ctx: Context,
        private val width: Int,
        private val height: Int,
        private val fps: Int,
        private val bitRate: Int = 6_000_000,
        private val audioUri: Uri? = null,
        private val audioTrimStartUs: Long = 0L,
        private val audioOutDurationUs: Long = Long.MAX_VALUE,
        private val audioScale: Float = 1f
    ) {
        private val stride = align16(width)
        private val sliceHeight = align16(height)

        fun encode(
            totalFrames: Int,
            frameAt: (Int) -> Bitmap?,
            onProgress: (Float) -> Unit = {},
            isCancelled: () -> Boolean = { false }
        ): Uri? {
            if (totalFrames <= 0) return null
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            // Probe what the encoder actually supports: many hardware encoders ignore a
            // Planar request and negotiate semi-planar, making planar input render green.
            val supportedFormats = try {
                codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).colorFormats.toList()
            } catch (_: Exception) { emptyList() }
            val useNv12 = supportedFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedSemiPlanar)
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    if (useNv12) MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedSemiPlanar
                    else MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
                )
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                setInteger(MediaFormat.KEY_STRIDE, stride)
                setInteger(MediaFormat.KEY_SLICE_HEIGHT, sliceHeight)
            }
            var muxer: MediaMuxer? = null
            var extractor: MediaExtractor? = null
            var tmpFile: File? = null
            var codecStarted = false
            var muxerStarted = false
            var videoTrack = -1
            var audioTrack = -1
            val pending = mutableListOf<Pair<ByteArray, MediaCodec.BufferInfo>>()
            try {
                tmpFile = File(ctx.cacheDir, "render_" + System.currentTimeMillis() + ".mp4")
                muxer = MediaMuxer(tmpFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                var audioFormat: MediaFormat? = null
                if (audioUri != null && audioScale > 0f) {
                    val ex = MediaExtractor()
                    ex.setDataSource(ctx, audioUri, null)
                    for (i in 0 until ex.trackCount) {
                        val f = ex.getTrackFormat(i)
                        if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
                            ex.selectTrack(i)
                            audioFormat = f
                            break
                        }
                    }
                    if (audioFormat != null) {
                        extractor = ex
                        ex.seekTo(audioTrimStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    } else {
                        ex.release()
                    }
                }
                val info = MediaCodec.BufferInfo()
                var eosSeen = false
                fun drainOnce(timeoutUs: Long): Int {
                    // 0 = ok/nothing, 1 = format changed (muxer now started), 2 = EOS buffer seen
                    val idx = codec.dequeueOutputBuffer(info, timeoutUs)
                    when {
                        idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            videoTrack = muxer!!.addTrack(codec.outputFormat)
                            if (audioFormat != null && extractor != null) {
                                audioTrack = muxer!!.addTrack(audioFormat)
                            }
                            muxer!!.start(); muxerStarted = true
                            pending.forEach { (bytes, bi) ->
                                val bb = ByteBuffer.wrap(bytes)
                                muxer!!.writeSampleData(videoTrack, bb, bi)
                            }
                            pending.clear()
                            return 1
                        }
                        idx >= 0 -> {
                            val buf = codec.getOutputBuffer(idx)
                            if (buf != null && info.size > 0) {
                                val copy = ByteArray(info.size)
                                buf.position(info.offset); buf.get(copy, 0, info.size)
                                val bi = MediaCodec.BufferInfo().apply {
                                    offset = 0; size = info.size
                                    presentationTimeUs = info.presentationTimeUs; flags = info.flags
                                }
                                if (muxerStarted) {
                                    val bb = ByteBuffer.wrap(copy)
                                    muxer!!.writeSampleData(videoTrack, bb, bi)
                                } else {
                                    pending.add(copy to bi)
                                }
                            }
                            val isEos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            codec.releaseOutputBuffer(idx, false)
                            if (isEos) { eosSeen = true; return 2 }
                            return 0
                        }
                        else -> return 0
                    }
                }
                fun drainAvailable() {
                    var guard = 0
                    while (guard++ < 64) {
                        val before = eosSeen
                        val r = drainOnce(0)
                        if (r == 2) break
                        if (r == 0 && guard > 2) {
                            // one more zero-timeout check then stop spinning
                            drainOnce(0)
                            break
                        }
                        if (before && r == 0) break
                    }
                }

                var audioBuffer = ByteBuffer.allocate(512 * 1024)
                var lastAudioPts = -1L
                fun writeAudioUpTo(outLimitUs: Long) {
                    val ex = extractor ?: return
                    if (audioTrack < 0 || !muxerStarted) return
                    val aInfo = MediaCodec.BufferInfo()
                    while (true) {
                        val t = ex.sampleTime
                        if (t < 0) break
                        if (t < audioTrimStartUs) { ex.advance(); continue }
                        val outPts = ((t - audioTrimStartUs) * audioScale).toLong()
                        if (outPts > outLimitUs || outPts > audioOutDurationUs) break
                        val sz = ex.sampleSize
                        if (sz <= 0) { ex.advance(); continue }
                        if (sz > audioBuffer.capacity()) audioBuffer = ByteBuffer.allocate((sz * 2).toInt().coerceAtMost(64 * 1024 * 1024))
                        audioBuffer.clear()
                        val read = ex.readSampleData(audioBuffer, 0)
                        if (read < 0) break
                        val pts = maxOf(outPts, lastAudioPts + 1)
                        lastAudioPts = pts
                        aInfo.offset = 0; aInfo.size = read; aInfo.presentationTimeUs = pts
                        aInfo.flags = if ((ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0)
                            MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                        try { muxer!!.writeSampleData(audioTrack, audioBuffer, aInfo) } catch (_: Exception) {}
                        ex.advance()
                    }
                }

                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start(); codecStarted = true
                var lastGood: Bitmap? = null
                val totalUs = totalFrames * 1_000_000L / fps
                for (i in 0 until totalFrames) {
                    if (isCancelled()) return null
                    val bmp = frameAt(i) ?: lastGood ?: continue
                    lastGood = bmp
                    val yuv = if (useNv12) bitmapToNv12(bmp, stride, sliceHeight) else bitmapToYuv420(bmp, stride, sliceHeight)
                    var inputIdx = codec.dequeueInputBuffer(10_000)
                    var attempts = 0
                    while (inputIdx < 0 && attempts++ < 50) {
                        drainAvailable()
                        if (isCancelled()) return null
                        inputIdx = codec.dequeueInputBuffer(10_000)
                    }
                    if (inputIdx < 0) continue
                    val inBuf = codec.getInputBuffer(inputIdx) ?: continue
                    inBuf.clear()
                    if (yuv.size <= inBuf.capacity()) inBuf.put(yuv) else inBuf.put(yuv, 0, inBuf.capacity())
                    val pts = i * 1_000_000L / fps
                    codec.queueInputBuffer(inputIdx, 0, min(yuv.size, inBuf.capacity()), pts, 0)
                    writeAudioUpTo(pts)
                    drainAvailable()
                    onProgress(i.toFloat() / totalFrames)
                }
                // EOS
                var inIdx = codec.dequeueInputBuffer(10_000)
                var tries = 0
                while (inIdx < 0 && tries++ < 50 && !eosSeen) {
                    drainOnce(10_000)
                    inIdx = codec.dequeueInputBuffer(10_000)
                }
                if (inIdx >= 0) codec.queueInputBuffer(inIdx, 0, 0, totalUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                var guard = 0
                while (!eosSeen && guard++ < 400) {
                    if (drainOnce(50_000) == 2) break
                }
                writeAudioUpTo(totalUs)
                onProgress(1f)
                if (!muxerStarted) return null
                try { muxer!!.stop() } catch (_: Exception) {}
                val name = "VID_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + "_movie.mp4"
                return copyFileToMovies(ctx, tmpFile, name)
            } catch (_: Exception) {
                return null
            } finally {
                try { extractor?.release() } catch (_: Exception) {}
                try { if (codecStarted) codec.stop() } catch (_: Exception) {}
                try { codec.release() } catch (_: Exception) {}
                try { muxer?.release() } catch (_: Exception) {}
                try { tmpFile?.delete() } catch (_: Exception) {}
            }
        }
    }

    /** Ken Burns position for a source bitmap drawn cover-fit into [w]x[h] with [zoom]. */
    private fun drawCover(canvas: Canvas, src: Bitmap, w: Int, h: Int, zoom: Float, alpha: Int = 255) {
        val scale = max(w.toFloat() / src.width, h.toFloat() / src.height) * zoom
        val dw = src.width * scale; val dh = src.height * scale
        val left = (w - dw) / 2f; val top = (h - dh) / 2f
        val paint = Paint().apply { isFilterBitmap = true; this.alpha = alpha }
        val m = android.graphics.Matrix().apply {
            setScale(scale, scale)
            postTranslate(left, top)
        }
        canvas.drawBitmap(src, m, paint)
    }

    fun renderMemoriesMovie(
        ctx: Context, items: List<MediaItem>, title: String, musicUri: Uri?,
        onProgress: (Float) -> Unit = {}, isCancelled: () -> Boolean = { false }
    ): Uri? {
        val photos = items.filter { !it.isVideo && !it.isDemo }.take(12)
        if (photos.isEmpty() && items.none { !it.isDemo }) return null
        val bitmaps = photos.mapNotNull { PhotoRepository.loadBitmap(ctx, it, 1280) }
        if (bitmaps.isEmpty()) return null
        val w = 1280; val h = 720; val fps = 20; val perPhoto = 50
        val total = bitmaps.size * perPhoto
        val encoder = FrameEncoder(
            ctx, w, h, fps,
            audioUri = musicUri,
            audioOutDurationUs = total * 1_000_000L / fps
        )
        return encoder.encode(total, frameAt = { idx ->
            val pIdx = idx / perPhoto
            val local = idx % perPhoto
            val u = local / (perPhoto - 1).toFloat()
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(android.graphics.Color.BLACK)
            drawCover(canvas, bitmaps[pIdx], w, h, 1f + 0.12f * u)
            // crossfade into next photo over the last 10 frames
            if (local >= perPhoto - 10 && pIdx < bitmaps.lastIndex) {
                val a = ((local - (perPhoto - 10)) / 10f * 255).toInt().coerceIn(0, 255)
                drawCover(canvas, bitmaps[pIdx + 1], w, h, 1f, a)
            }
            if (pIdx == 0 && local < 28 && title.isNotBlank()) {
                val tp = Paint().apply {
                    isAntiAlias = true; color = android.graphics.Color.WHITE
                    textSize = 44f; textAlign = Paint.Align.CENTER
                    setShadowLayer(8f, 0f, 2f, android.graphics.Color.BLACK)
                }
                canvas.drawText(title.take(48), w / 2f, h - 48f, tp)
            }
            out
        }, onProgress, isCancelled)
    }

    /** Time-warp used by the video speed-ramp: slow start → fast end. Pure, unit-tested. */
    fun warpRamp(u: Float): Float = u.coerceIn(0f, 1f).pow(2.2f)

    fun renderFilteredVideo(
        ctx: Context, item: MediaItem, startUs: Long, endUs: Long, speedFactor: Float,
        filterName: String, musicUri: Uri?,
        onProgress: (Float) -> Unit = {}, isCancelled: () -> Boolean = { false }
    ): Uri? {
        val retriever = MediaMetadataRetriever()
        var decoderFramesReleased = false
        try {
            retriever.setDataSource(ctx, item.uri)
            val probe = retriever.getFrameAtTime(startUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(startUs) ?: return null
            val maxDim = 1280
            val scaleF = min(maxDim.toFloat() / probe.width, maxDim.toFloat() / probe.height).coerceAtMost(1f)
            val w = ((probe.width * scaleF).toInt() / 2 * 2).coerceAtLeast(2)
            val h = ((probe.height * scaleF).toInt() / 2 * 2).coerceAtLeast(2)
            val ramp = speedFactor < 0f
            val durUs = (endUs - startUs).coerceAtLeast(1)
            val outDurUs = if (ramp) durUs else (durUs * speedFactor).toLong().coerceAtLeast(1)
            var fps = 24
            var total = (outDurUs / 1_000_000.0 * fps).toInt().coerceAtLeast(1)
            if (total > 2880) {
                fps = max(8, (2880.0 / (outDurUs / 1_000_000.0)).toInt())
                total = (outDurUs / 1_000_000.0 * fps).toInt().coerceAtLeast(1)
            }
            val useSourceAudio = musicUri == null && !ramp
            val encoder = FrameEncoder(
                ctx, w, h, fps,
                audioUri = musicUri ?: if (useSourceAudio) item.uri else null,
                audioTrimStartUs = if (useSourceAudio) startUs else 0L,
                audioOutDurationUs = outDurUs,
                audioScale = if (useSourceAudio) (if (ramp) 1f else speedFactor) else 1f
            )
            val filterPaint = if (filterName != "Original") Paint().apply {
                isFilterBitmap = true
                colorFilter = ColorMatrixColorFilter(filterMatrix(filterName))
            } else null
            val result = encoder.encode(total, frameAt = { idx ->
                val u = if (total <= 1) 0f else idx / (total - 1).toFloat()
                val srcUs = startUs + (if (ramp) warpRamp(u) * durUs else u * durUs).toLong()
                val frame = retriever.getFrameAtTime(srcUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(srcUs) ?: return@encode null
                val scaled = if (frame.width != w || frame.height != h) {
                    Bitmap.createScaledBitmap(frame, w, h, true)
                } else frame
                if (filterPaint != null) {
                    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    Canvas(out).drawBitmap(scaled, 0f, 0f, filterPaint)
                    out
                } else {
                    // encoder reads pixels; scaled is safe to hand over (owned by retriever otherwise)
                    if (scaled === frame) scaled.copy(Bitmap.Config.ARGB_8888, false) else scaled
                }
            }, onProgress, isCancelled)
            decoderFramesReleased = true
            return result
        } catch (_: Exception) {
            return null
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }
}
