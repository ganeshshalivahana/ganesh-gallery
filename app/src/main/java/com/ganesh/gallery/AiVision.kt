package com.ganesh.gallery

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * On-device ML Kit wrappers (via Google Play services):
 * OCR text extraction + image labeling for Ask Photos / Visual Look Up.
 * Every call fails soft to null/empty when Play services or the model is unavailable.
 */
object AiVision {

    // Shared clients: creating a client per photo was making indexing crawl.
    private val textClient by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val labelClient by lazy { ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS) }

    suspend fun recognizeText(ctx: Context, item: MediaItem): String? {
        val bmp = PhotoRepository.loadBitmap(ctx, item, 900) ?: return null
        return recognizeTextBitmap(bmp)
    }

    suspend fun recognizeTextBitmap(bmp: Bitmap): String? = try {
        val image = InputImage.fromBitmap(bmp, 0)
        val result = withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine { cont ->
                textClient.process(image)
                    .addOnSuccessListener { text -> if (cont.isActive) cont.resume(text.text) }
                    .addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
            }
        }
        result?.trim()?.take(600)?.ifBlank { null }
    } catch (_: Exception) { null }

    suspend fun labelsFor(ctx: Context, item: MediaItem): List<String> {
        val bmp = PhotoRepository.loadBitmap(ctx, item, 480) ?: return emptyList()
        return labelsForBitmap(bmp)
    }

    suspend fun labelsForBitmap(bmp: Bitmap): List<String> = try {
        val image = InputImage.fromBitmap(bmp, 0)
        val labels = withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine<List<com.google.mlkit.vision.label.ImageLabel>> { cont ->
                labelClient.process(image)
                    .addOnSuccessListener { result -> if (cont.isActive) cont.resume(result) }
                    .addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
            }
        } ?: return emptyList()
        labels.filter { it.confidence >= 0.55f }.map { it.text.lowercase() }.distinct()
    } catch (_: Exception) { emptyList() }

    /** One-shot Visual Look Up for the Info sheet: labels for a single bitmap. */
    suspend fun lookUp(ctx: Context, item: MediaItem): List<String> = labelsFor(ctx, item)

    data class FaceInfo(
        val left: Float, val top: Float, val right: Float, val bottom: Float,
        val smiling: Float, val leftEyeOpen: Float, val rightEyeOpen: Float
    ) {
        val quality: Float get() = ((leftEyeOpen + rightEyeOpen) / 2f) * 0.7f + smiling * 0.3f
    }

    /** ML Kit face detection with classification; empty when Play services/model unavailable. */
    suspend fun facesForBitmap(bmp: Bitmap): List<FaceInfo> {
        val client = try {
            com.google.mlkit.vision.face.FaceDetection.getClient(
                com.google.mlkit.vision.face.FaceDetectorOptions.Builder()
                    .setPerformanceMode(com.google.mlkit.vision.face.FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                    .setClassificationMode(com.google.mlkit.vision.face.FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                    .setMinFaceSize(0.12f)
                    .build()
            )
        } catch (_: Exception) { return emptyList() }
        return try {
            val image = InputImage.fromBitmap(bmp, 0)
            val faces = withTimeoutOrNull(10_000) {
                suspendCancellableCoroutine<List<com.google.mlkit.vision.face.Face>> { cont ->
                    client.process(image)
                        .addOnSuccessListener { r -> if (cont.isActive) cont.resume(r) }
                        .addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
                }
            } ?: return emptyList()
            faces.mapNotNull { f ->
                val b = f.boundingBox ?: return@mapNotNull null
                FaceInfo(
                    left = (b.left.toFloat() / bmp.width).coerceIn(0f, 1f),
                    top = (b.top.toFloat() / bmp.height).coerceIn(0f, 1f),
                    right = (b.right.toFloat() / bmp.width).coerceIn(0f, 1f),
                    bottom = (b.bottom.toFloat() / bmp.height).coerceIn(0f, 1f),
                    smiling = f.smilingProbability ?: 0.5f,
                    leftEyeOpen = f.leftEyeOpenProbability ?: 0.5f,
                    rightEyeOpen = f.rightEyeOpenProbability ?: 0.5f
                )
            }
        } catch (_: Exception) { emptyList() } finally {
            try { client.close() } catch (_: Exception) {}
        }
    }

    suspend fun facesFor(ctx: Context, item: MediaItem): List<FaceInfo> {
        val bmp = PhotoRepository.loadBitmap(ctx, item, 900) ?: return emptyList()
        return facesForBitmap(bmp)
    }

    /** Privacy share: heavily pixelate every detected face region. Returns src unchanged if none found. */
    suspend fun blurFacesBitmap(src: Bitmap): Bitmap {
        val faces = facesForBitmap(src)
        if (faces.isEmpty()) return src
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = android.graphics.Canvas(out)
        val paint = android.graphics.Paint().apply { isFilterBitmap = true }
        for (f in faces) {
            val padX = (f.right - f.left) * 0.12f; val padY = (f.bottom - f.top) * 0.12f
            val l = ((f.left - padX) * src.width).toInt().coerceIn(0, src.width - 1)
            val t = ((f.top - padY) * src.height).toInt().coerceIn(0, src.height - 1)
            val r = ((f.right + padX) * src.width).toInt().coerceIn(l + 1, src.width)
            val tp = ((f.bottom + padY) * src.height).toInt().coerceIn(t + 1, src.height)
            val w = r - l; val h = tp - t
            if (w < 8 || h < 8) continue
            try {
                val crop = Bitmap.createBitmap(src, l, t, w, h)
                val tw = maxOf(1, w / 14); val th = maxOf(1, h / 14)
                val tiny = Bitmap.createScaledBitmap(crop, tw, th, true)
                val back = Bitmap.createScaledBitmap(tiny, w, h, false)
                canvas.drawBitmap(back, l.toFloat(), t.toFloat(), paint)
            } catch (_: Exception) {}
        }
        return out
    }

   data class Detected(val label: String, val confidence: Float, val left: Float, val top: Float, val right: Float, val bottom: Float)

    /** Object detection with bounding boxes (normalized 0..1), for Visual Look Up. */
    suspend fun detectObjects(ctx: Context, item: MediaItem): List<Detected> {
        val bmp = PhotoRepository.loadBitmap(ctx, item, 640) ?: return emptyList()
        return try {
            val options = com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions.Builder()
                .setDetectorMode(com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions.STREAM_MODE)
                .enableMultipleObjects()
                .build()
            val client = com.google.mlkit.vision.objects.ObjectDetection.getClient(options)
            val image = InputImage.fromBitmap(bmp, 0)
            try {
            val result = withTimeoutOrNull(12_000) {
                suspendCancellableCoroutine { cont ->
                    client.process(image)
                        .addOnSuccessListener { r -> if (cont.isActive) cont.resume(r) }
                        .addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
                }
            }
            result?.mapNotNull { obj ->
                val topLabel = obj.labels.maxByOrNull { it.confidence } ?: return@mapNotNull null
                if (topLabel.confidence < 0.5f) return@mapNotNull null
                val box = obj.boundingBox
                Detected(
                    topLabel.text.lowercase(), topLabel.confidence,
                    (box.left.toFloat() / bmp.width).coerceIn(0f, 1f),
                    (box.top.toFloat() / bmp.height).coerceIn(0f, 1f),
                    (box.right.toFloat() / bmp.width).coerceIn(0f, 1f),
                    (box.bottom.toFloat() / bmp.height).coerceIn(0f, 1f)
                )
            } ?: emptyList()
            } finally {
                try { client.close() } catch (_: Exception) {}
            }
        } catch (_: Exception) { emptyList() }
    }

    /** ML subject cutout: returns the photo with background made transparent. */
    data class OcrWord(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)
    data class OcrLine(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float, val words: List<OcrWord>)

    /** OCR with element-level boxes (normalized 0..1) for tap-to-copy and translation overlay. */
    suspend fun ocrLines(bmp: Bitmap): List<OcrLine> {
        val image = InputImage.fromBitmap(bmp, 0)
        val result = try {
            withTimeoutOrNull(15_000) {
                suspendCancellableCoroutine<com.google.mlkit.vision.text.Text> { cont ->
                    textClient.process(image)
                        .addOnSuccessListener { r -> if (cont.isActive) cont.resume(r) }
                        .addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
                }
            }
        } catch (_: Exception) { null } ?: return emptyList()
        return result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            val lb = line.boundingBox ?: return@mapNotNull null
            val words = line.elements.mapNotNull { el ->
                val b = el.boundingBox ?: return@mapNotNull null
                OcrWord(
                    el.text,
                    (b.left.toFloat() / bmp.width).coerceIn(0f, 1f),
                    (b.top.toFloat() / bmp.height).coerceIn(0f, 1f),
                    (b.right.toFloat() / bmp.width).coerceIn(0f, 1f),
                    (b.bottom.toFloat() / bmp.height).coerceIn(0f, 1f)
                )
            }
            OcrLine(
                line.text,
                (lb.left.toFloat() / bmp.width).coerceIn(0f, 1f),
                (lb.top.toFloat() / bmp.height).coerceIn(0f, 1f),
                (lb.right.toFloat() / bmp.width).coerceIn(0f, 1f),
                (lb.bottom.toFloat() / bmp.height).coerceIn(0f, 1f),
                words
            )
        }
    }

    suspend fun identifyLanguageCode(text: String): String? {
        if (text.isBlank()) return null
        return try {
            val client = com.google.mlkit.nl.languageid.LanguageIdentification.getClient()
            try {
                withTimeoutOrNull(10_000) {
                    suspendCancellableCoroutine { cont ->
                        client.identifyLanguage(text)
                            .addOnSuccessListener { r -> if (cont.isActive) cont.resume(r) }
                            .addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
                    }
                }
            } finally {
                try { client.close() } catch (_: Exception) {}
            }
        } catch (_: Exception) { null }
    }

    suspend fun translateText(text: String, sourceCode: String, targetCode: String): String? {
        if (text.isBlank() || sourceCode == targetCode) return text
        val options = com.google.mlkit.nl.translate.TranslatorOptions.Builder()
            .setSourceLanguage(sourceCode)
            .setTargetLanguage(targetCode)
            .build()
        return try {
            val client = com.google.mlkit.nl.translate.Translation.getClient(options)
            try {
                withTimeoutOrNull(20_000) {
                    suspendCancellableCoroutine { cont ->
                        client.translate(text)
                            .addOnSuccessListener { r -> if (cont.isActive) cont.resume(r) }
                            .addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
                    }
                }
            } finally {
                try { client.close() } catch (_: Exception) {}
            }
        } catch (_: Exception) { null }
    }

    suspend fun segmentSubject(ctx: Context, item: MediaItem): Bitmap? {
        val bmp = PhotoRepository.loadBitmap(ctx, item, 1200) ?: return null
        return try {
            val options = com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions.Builder()
                .enableForegroundBitmap()
                .build()
            val client = com.google.mlkit.vision.segmentation.subject.SubjectSegmentation.getClient(options)
            val image = InputImage.fromBitmap(bmp, 0)
            try {
                val result = withTimeoutOrNull(20_000) {
                    suspendCancellableCoroutine { cont ->
                        client.process(image)
                            .addOnSuccessListener { r -> if (cont.isActive) cont.resume(r) }
                            .addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
                    }
                }
                val fg = result?.foregroundBitmap ?: return null
                if (fg.width == bmp.width && fg.height == bmp.height) fg else Bitmap.createScaledBitmap(fg, bmp.width, bmp.height, true)
            } finally {
                try { client.close() } catch (_: Exception) {}
            }
        } catch (_: Exception) { null }
    }
}
