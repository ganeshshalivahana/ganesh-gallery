package com.ganesh.gallery

import android.content.ContentValues
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.provider.MediaStore
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ColorMatrix as ComposeColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Locale

/** Trim/remux a video (video + audio tracks copied) into Movies/GaneshGallery. */
fun trimVideoRemux(ctx: Context, item: MediaItem, startUs: Long, endUs: Long, speedFactor: Float = 1f): Uri? {
    val extractor = MediaExtractor()
    var muxer: MediaMuxer? = null
    var tmpFile: File? = null
    var pfd: android.os.ParcelFileDescriptor? = null
    var destUri: Uri? = null
    var completed = false
    try {
        pfd = ctx.contentResolver.openFileDescriptor(item.uri, "r") ?: return null
        extractor.setDataSource(pfd.fileDescriptor)
        val trackCount = extractor.trackCount
        val indexMap = mutableMapOf<Int, Int>()
        tmpFile = File(ctx.cacheDir, "trim_" + System.currentTimeMillis() + ".mp4")
        muxer = MediaMuxer(tmpFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        for (i in 0 until trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                indexMap[i] = muxer.addTrack(format)
            }
        }
        if (indexMap.isEmpty()) return null
        muxer.start()
        for (i in indexMap.keys) extractor.selectTrack(i)
        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val maxSample = 8 * 1024 * 1024
        var buffer = ByteBuffer.allocate(maxSample)
        val info = android.media.MediaCodec.BufferInfo()
        while (true) {
            val trackIdx = extractor.sampleTrackIndex
            if (trackIdx < 0) break
            val sampleSize = extractor.sampleSize
            val time = extractor.sampleTime
            if (time < startUs) { extractor.advance(); continue }
            if (time > endUs) break
            val outTrack = indexMap[trackIdx]
            if (outTrack != null && sampleSize > 0) {
                if (sampleSize > buffer.capacity()) buffer = ByteBuffer.allocate((sampleSize * 2).toInt())
                buffer.clear()
                val read = extractor.readSampleData(buffer, 0)
                if (read < 0) break
                info.offset = 0
                info.size = read
                info.presentationTimeUs = ((time - startUs).toDouble() * speedFactor).toLong().coerceAtLeast(0)
                // muxer BufferInfo flags are MediaCodec constants, not extractor ones:
                // translate SAMPLE_FLAG_SYNC -> BUFFER_FLAG_KEY_FRAME (values differ)
                info.flags = if ((extractor.sampleFlags and android.media.MediaExtractor.SAMPLE_FLAG_SYNC) != 0)
                    android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                muxer.writeSampleData(outTrack, buffer, info)
            }
            extractor.advance()
        }
        muxer.stop()
        muxer.release(); muxer = null
        extractor.release()
        // copy temp file into MediaStore
        val name = "VID_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(java.util.Date()) + "_trimmed.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/GaneshGallery")
            if (android.os.Build.VERSION.SDK_INT >= 29) put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        destUri = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        val dest = destUri ?: return null
        var copied = false
        ctx.contentResolver.openOutputStream(dest)?.use { out ->
            tmpFile.inputStream().use { it.copyTo(out); copied = true }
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
        if (!completed && destUri != null) {
            // don't leave an (empty, still-pending) row in Movies/GaneshGallery
            try { ctx.contentResolver.delete(destUri!!, null, null) } catch (_: Exception) {}
        }
        try { muxer?.release() } catch (_: Exception) {}
        try { extractor.release() } catch (_: Exception) {}
        try { pfd?.close() } catch (_: Exception) {}
        try { tmpFile?.delete() } catch (_: Exception) {}
    }
}

@Composable
fun VideoEditScreen(ctrl: GalleryController, item: MediaItem) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val durationSec = remember(item.key) { (item.durationMs / 1000f).coerceAtLeast(1f) }
    var startSec by remember(item.key) { mutableFloatStateOf(0f) }
    var endSec by remember(item.key) { mutableFloatStateOf(durationSec) }
    var saving by remember { mutableStateOf(false) }
    var speedFactor by remember { mutableFloatStateOf(1f) }
    var filterName by remember(item.key) { mutableStateOf("Original") }
    var musicUri by remember(item.key) { mutableStateOf<Uri?>(null) }
    var musicLabel by remember(item.key) { mutableStateOf<String?>(null) }
    var showMusicPicker by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(-1f) }
    val posterBmp by produceState<android.graphics.Bitmap?>(null, item.key) {
        value = withContext(Dispatchers.IO) { PhotoRepository.loadBitmap(ctx, item, 512) }
    }
    val songList by produceState<List<Triple<String, String, Uri>>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            val out = mutableListOf<Triple<String, String, Uri>>()
            try {
                ctx.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST),
                    null, null, MediaStore.Audio.Media.DATE_ADDED + " DESC"
                )?.use { c ->
                    val idI = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val tI = c.getColumnIndex(MediaStore.Audio.Media.TITLE)
                    val aI = c.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                    while (c.moveToNext() && out.size < 30) {
                        out += Triple(
                            if (tI >= 0) c.getString(tI) ?: "Unknown" else "Unknown",
                            if (aI >= 0) c.getString(aI) ?: "" else "",
                            android.content.ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(idI))
                        )
                    }
                }
            } catch (_: Exception) {}
            out
        }
    }
    var videoView by remember(item.key) { mutableStateOf<VideoView?>(null) }
    var rotationDeg by remember(item.key) { mutableIntStateOf(0) }
    LaunchedEffect(item.key) {
        rotationDeg = withContext(Dispatchers.IO) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, item.uri)
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            } catch (_: Exception) { 0 } finally {
                try { r.release() } catch (_: Exception) {}
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Cancel", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(6.dp).androidxClickable { ctrl.videoEditItem = null }
            )
            Spacer(Modifier.weight(1f))
            Text("TRIM VIDEO", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.clipRounded50().background(Color(0xFFFFD60A)).androidxClickable {
                    if (saving) return@androidxClickable
                    saving = true
                    scope.launch {
                        val useRender = filterName != "Original" || musicUri != null || speedFactor < 0f
                        val saved = withContext(Dispatchers.IO) {
                            if (useRender) {
                                VideoRender.renderFilteredVideo(
                                    ctx, item, (startSec * 1_000_000).toLong(), (endSec * 1_000_000).toLong(),
                                    speedFactor, filterName, musicUri,
                                    onProgress = { p -> exportProgress = p }
                                )
                            } else {
                                trimVideoRemux(ctx, item, (startSec * 1_000_000).toLong(), (endSec * 1_000_000).toLong(), speedFactor)
                            }
                        }
                        saving = false
                        exportProgress = -1f
                        if (saved != null) {
                            toast(ctx, "Video saved to Movies/GaneshGallery")
                            ctrl.videoEditItem = null
                            ctrl.reload(force = true)
                            kotlinx.coroutines.delay(900)
                            val found = ctrl.allItems.firstOrNull { it.uri == saved }
                            if (found != null) ctrl.openViewer(listOf(found), 0)
                        } else toast(ctx, "Couldn't save this video (unsupported format)")
                    }
                }.padding(horizontal = 26.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                if (saving) androidx.compose.material3.CircularProgressIndicator(color = Color.Black, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text("Done", color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = { c ->
                    VideoView(c).apply {
                        setVideoURI(item.uri)
                        setOnPreparedListener { it.isLooping = true; start() }
                    }.also { videoView = it }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        Column(Modifier.fillMaxWidth().background(Color(0xFF17171A)).padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text("Start  ${fmtDuration((startSec * 1000).toLong())}", color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Text("End  ${fmtDuration((endSec * 1000).toLong())}", color = Color.White, fontSize = 14.sp)
            }
            Spacer(Modifier.height(10.dp))
            androidx.compose.material3.RangeSlider(
                value = startSec..endSec,
                onValueChange = { range ->
                    startSec = range.start.coerceIn(0f, durationSec - 0.5f)
                    endSec = range.endInclusive.coerceIn(startSec + 0.5f, durationSec)
                },
                onValueChangeFinished = {
                    videoView?.seekTo((startSec * 1000).toInt())
                    videoView?.start()
                },
                valueRange = 0f..durationSec,
                colors = androidx.compose.material3.SliderDefaults.colors(
                    thumbColor = Color.White, activeTrackColor = Color(0xFFFFD60A),
                    inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                )
            )
            Row(Modifier.fillMaxWidth()) {
                Text("Duration ${fmtDuration(item.durationMs)}", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.weight(1f))
                if (rotationDeg != 0) Text("Rotation ${rotationDeg}° (metadata kept on export is not applied)", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
            }
            Spacer(Modifier.height(8.dp))
            // Filters (rendered frame-by-frame on export) + music replacement
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EditFilters.forEach { f ->
                    val sel = f == filterName
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(58.dp).clipRounded50().androidxClickable { filterName = f }) {
                        Box(
                            Modifier.size(50.dp).clip(CircleShape)
                                .border(if (sel) 2.5.dp else 0.dp, Color(0xFFFFD60A), CircleShape)
                        ) {
                            val pb = posterBmp
                            if (pb != null) {
                                Image(
                                    pb.asImageBitmap(), contentDescription = f,
                                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                                    colorFilter = ColorFilter.colorMatrix(ComposeColorMatrix(filterMatrix(f)))
                                )
                            } else {
                                Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.15f)))
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(f, color = if (sel) Color(0xFFFFD60A) else Color.White, fontSize = 10.sp, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Music: ${musicLabel ?: "Source audio"}", color = Color.White, fontSize = 13.sp,
                    modifier = Modifier.weight(1f).clipRounded50().androidxClickable { showMusicPicker = true }.padding(vertical = 6.dp)
                )
                if (musicLabel != null) {
                    Text(
                        "Clear", color = Color(0xFFFFD60A), fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        modifier = Modifier.clipRounded50().androidxClickable { musicUri = null; musicLabel = null }.padding(6.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // factor multiplies presentation timestamps: >1 stretches time (slower), <1 compresses (faster); -1 = speed ramp (rendered)
                listOf("0.25x Slo-mo" to 4f, "1x" to 1f, "2x" to 0.5f, "4x Timelapse" to 0.25f, "Ramp" to -1f).forEach { (label, factor) ->
                    val sel = speedFactor == factor
                    Box(
                        Modifier.clipRounded50()
                            .background(if (sel) Color(0xFFFFD60A) else Color.White.copy(alpha = 0.12f))
                            .androidxClickable { speedFactor = factor }
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Text(label, color = if (sel) Color.Black else Color.White, fontSize = 13.sp, fontWeight = if (sel) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Plain trims copy video + audio between the handles (fast). Filters, music replacement and Ramp are rendered frame-by-frame and take longer. Trimming starts at the nearest keyframe.",
                color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp
            )
            Spacer(Modifier.height(10.dp))
        }
    }
    if (showMusicPicker) {
        GlassSheet(onDismiss = { showMusicPicker = false }) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Music", color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth().clipRounded50().androidxClickable {
                        musicUri = null; musicLabel = null; showMusicPicker = false
                    }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("No music — keep source audio", color = palette.textPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    if (musicUri == null) Text("✓", color = palette.blue, fontSize = 16.sp)
                }
                songList.forEach { (songTitle, artist, uri) ->
                    Row(
                        Modifier.fillMaxWidth().clipRounded50().androidxClickable {
                            musicUri = uri; musicLabel = songTitle; showMusicPicker = false
                        }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(songTitle, color = palette.textPrimary, fontSize = 15.sp, maxLines = 1)
                            if (artist.isNotBlank()) Text(artist, color = palette.textSecondary, fontSize = 12.sp, maxLines = 1)
                        }
                        if (musicUri == uri) Text("✓", color = palette.blue, fontSize = 16.sp)
                    }
                }
                if (songList.isEmpty()) {
                    Text("No music found on this device", color = palette.textSecondary, fontSize = 14.sp)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
    if (exportProgress >= 0f) {
        GlassDialog(onDismiss = { /* rendering continues in background; Done is locked while saving */ }) {
            Text("Rendering video…", color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            androidx.compose.material3.LinearProgressIndicator(
                progress = { exportProgress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Text("${(exportProgress.coerceIn(0f, 1f) * 100).toInt()}%", color = palette.textSecondary, fontSize = 13.sp)
        }
    }
}

private fun Modifier.clipRounded50(): Modifier = this.clip(RoundedCornerShape(50))

private fun Modifier.androidxClickable(onClick: () -> Unit): Modifier = this.clickable { onClick() }
