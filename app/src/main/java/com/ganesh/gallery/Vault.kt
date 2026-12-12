package com.ganesh.gallery

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-GCM crypto on an AndroidKeyStore key. Used for the encrypted Hidden Vault
 * (files) and for sealing secrets at rest (e.g. the WebDAV password) in prefs.
 */
object Crypto {
    private const val ALIAS = "ganesh_crypto_v1"

    fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun encryptBytes(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        return cipher.iv + cipher.doFinal(plain)
    }

    fun decryptBytes(blob: ByteArray): ByteArray? {
        if (blob.size < 13) return null
        val iv = blob.copyOfRange(0, 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        // initialise with the KeyStore key object itself (encoded form may be
        // unavailable for hardware-backed keys)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return try { cipher.doFinal(blob, 12, blob.size - 12) } catch (_: Exception) { null }
    }

    fun encryptText(value: String): String =
        Base64.encodeToString(encryptBytes(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)

    fun decryptText(blob: String?): String? {
        if (blob.isNullOrBlank()) return null
        val raw = try { Base64.decode(blob, Base64.NO_WRAP) } catch (_: Exception) { return null }
        return decryptBytes(raw)?.let { String(it, Charsets.UTF_8) }
    }

    fun sha256Hex(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
}

data class VaultEntry(
    val key: String,
    val hash: String,
    val displayName: String,
    val bucket: String,
    val dateTakenMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val mimeType: String
)

/**
 * Encrypted Hidden Vault: photos are AES-GCM encrypted into app-private storage
 * and the original is removed from MediaStore, so they are invisible to every
 * other gallery/camera app. Items surface as MediaItems with a
 * `ganeshvault://photo/<hash>` URI; PhotoRepository special-cases that scheme.
 * Photos only (videos would blow up memory-based decryption).
 */
object Vault {
    fun vaultDir(ctx: Context): File = File(ctx.filesDir, "vault").apply { mkdirs() }
    fun fileFor(ctx: Context, hash: String): File = File(vaultDir(ctx), "$hash.enc")
    fun hashFor(key: String): String = Crypto.sha256Hex(key.toByteArray(Charsets.UTF_8))
    fun uriFor(hash: String): Uri = Uri.parse("ganeshvault://photo/$hash")

    fun mediaItemFor(e: VaultEntry): MediaItem = MediaItem(
        id = e.hash.hashCode().toLong(),
        uri = uriFor(e.hash),
        isVideo = false,
        dateTakenMs = e.dateTakenMs,
        bucket = e.bucket,
        displayName = e.displayName,
        width = e.width,
        height = e.height,
        sizeBytes = e.sizeBytes
    )

    fun entryForUri(ctx: Context, uri: Uri): VaultEntry? {
        val hash = uri.lastPathSegment ?: return null
        return GalleryStore.vaultEntries(ctx).firstOrNull { it.hash == hash }
    }

    /** Encrypt [item]'s bytes into the vault and delete the MediaStore original. */
    fun moveToVault(ctx: Context, item: MediaItem): Boolean {
        if (item.isVideo || item.isDemo || item.isVault) return false
        val hash = hashFor(item.key)
        val dest = fileFor(ctx, hash)
        val tmp = File(vaultDir(ctx), "$hash.tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, Crypto.secretKey())
            val input = ctx.contentResolver.openInputStream(item.uri) ?: return false
            BufferedOutputStream(FileOutputStream(tmp)).use { raw ->
                raw.write(cipher.iv)
                CipherOutputStream(raw, cipher).use { enc ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        enc.write(buf, 0, n)
                        digest.update(buf, 0, n)
                    }
                }
            }
            input.close()
            // verify round-trip before touching the original
            val plain = decryptFileToBytes(tmp) ?: run { tmp.delete(); return false }
            if (Crypto.sha256Hex(plain).uppercase() != digest.digest().joinToString("") { "%02x".format(it) }.uppercase()) {
                tmp.delete(); return false
            }
            if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
        } catch (_: Exception) {
            try { tmp.delete() } catch (_: Exception) {}
            return false
        }
        // only now remove the original from MediaStore (owned media deletes silently;
        // other apps' media fails here and we roll the vault copy back)
        val deleted = try {
            ctx.contentResolver.delete(item.uri, null, null)
        } catch (_: Exception) { 0 }
        if (deleted <= 0) {
            try { dest.delete() } catch (_: Exception) {}
            return false
        }
        val mime = ctx.contentResolver.getType(item.uri) ?: "image/jpeg"
        GalleryStore.addVaultEntry(
            ctx,
            VaultEntry(
                key = item.key, hash = hash, displayName = item.displayName, bucket = item.bucket,
                dateTakenMs = item.dateTakenMs, sizeBytes = item.sizeBytes,
                width = item.width, height = item.height, mimeType = mime
            )
        )
        GalleryStore.setHidden(ctx, item.key, false)
        return true
    }

    private fun decryptFileToBytes(file: File): ByteArray? {
        val blob = try { file.readBytes() } catch (_: Exception) { return null }
        return Crypto.decryptBytes(blob)
    }

    fun decryptBytes(ctx: Context, hash: String): ByteArray? {
        val f = fileFor(ctx, hash)
        if (!f.exists() || f.length() > 128L * 1024 * 1024) return null
        return decryptFileToBytes(f)
    }

    fun loadBitmap(ctx: Context, hash: String, maxDim: Int): Bitmap? {
        val bytes = decryptBytes(ctx, hash) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        var w = bounds.outWidth; var h = bounds.outHeight
        while (maxOf(w, h) / 2 >= maxDim && w > 0 && h > 0) { sample *= 2; w /= 2; h /= 2 }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    fun loadBitmapForUri(ctx: Context, uri: Uri, maxDim: Int): Bitmap? {
        val hash = uri.lastPathSegment ?: return null
        return loadBitmap(ctx, hash, maxDim)
    }

    fun exifBytes(ctx: Context, hash: String): ByteArrayInputStream? =
        decryptBytes(ctx, hash)?.let { ByteArrayInputStream(it) }

    /** Decrypt back into MediaStore and remove the vault copy. */
    fun restore(ctx: Context, entry: VaultEntry): Boolean {
        val bytes = decryptBytes(ctx, entry.hash) ?: return false
        val safeBucket = entry.bucket.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().trim('.', '/')
        val relPath = if (safeBucket.isBlank()) "Pictures/GaneshGallery" else "Pictures/$safeBucket"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, entry.displayName)
            put(MediaStore.Images.Media.MIME_TYPE, entry.mimeType.ifBlank { "image/jpeg" })
            put(MediaStore.Images.Media.RELATIVE_PATH, relPath)
            if (entry.dateTakenMs > 0) put(MediaStore.Images.Media.DATE_TAKEN, entry.dateTakenMs)
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val dest = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        var ok = false
        try {
            ctx.contentResolver.openOutputStream(dest)?.use { it.write(bytes); ok = true }
        } catch (_: Exception) { ok = false }
        if (!ok) {
            try { ctx.contentResolver.delete(dest, null, null) } catch (_: Exception) {}
            return false
        }
        if (Build.VERSION.SDK_INT >= 29) {
            values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
            ctx.contentResolver.update(dest, values, null, null)
        }
        deleteEntry(ctx, entry)
        return true
    }

    fun deleteEntry(ctx: Context, entry: VaultEntry) {
        try { fileFor(ctx, entry.hash).delete() } catch (_: Exception) {}
        GalleryStore.removeVaultEntry(ctx, entry.key)
    }
}
