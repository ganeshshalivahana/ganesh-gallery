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
