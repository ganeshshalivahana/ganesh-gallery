package com.ganesh.gallery

import android.content.Context
import android.util.Base64
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Bring-your-own-cloud backup over WebDAV (Nextcloud/NAS/custom server):
 * MKCOL the GaneshGallery folder, HEAD-skip files that already exist (resume),
 * PUT each photo/video by display name. No server of ours is involved; the
 * password is stored Crypto-encrypted in prefs (see GalleryStore.setWebDav).
 * All functions block — call from IO.
 */
object WebDavBackup {

    fun folderUrl(base: String): String = base.trim().trimEnd('/') + "/GaneshGallery"

    fun targetUrl(base: String, name: String): String {
        val cleanBase = base.trim().trimEnd('/')
        val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        return "$cleanBase/GaneshGallery/$encoded"
    }

    private fun authHeader(user: String, pass: String): String =
        "Basic " + Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    private fun open(url: String, method: String, user: String, pass: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 120_000
        conn.requestMethod = method
        conn.setRequestProperty("Authorization", authHeader(user, pass))
        return conn
    }

    private fun drain(conn: HttpURLConnection) {
        try { conn.inputStream?.close() } catch (_: Exception) {}
        try { conn.errorStream?.close() } catch (_: Exception) {}
    }

    fun ensureFolder(base: String, user: String, pass: String): Boolean {
        if (base.isBlank()) return false
        var conn: HttpURLConnection? = null
        return try {
            conn = open(folderUrl(base), "MKCOL", user, pass)
            val code = conn.responseCode
            drain(conn)
            code in 200..299 || code == 405 || code == 409
        } catch (_: Exception) {
            false
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    fun testConnection(base: String, user: String, pass: String): Boolean = ensureFolder(base, user, pass)

    private fun exists(url: String, user: String, pass: String): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = open(url, "HEAD", user, pass)
            conn.responseCode == 200
        } catch (_: Exception) {
            false
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    fun upload(ctx: Context, item: MediaItem, base: String, user: String, pass: String): Boolean {
        val url = targetUrl(base, item.displayName)
        if (exists(url, user, pass)) return true
        val input = try {
            if (item.isVault) {
                val bytes = Vault.decryptBytes(ctx, item.uri.lastPathSegment ?: return false) ?: return false
                ByteArrayInputStream(bytes)
            } else {
                ctx.contentResolver.openInputStream(item.uri) ?: return false
            }
        } catch (_: Exception) { return false }
        var conn: HttpURLConnection? = null
        return try {
            conn = open(url, "PUT", user, pass)
            conn.setChunkedStreamingMode(64 * 1024)
            conn.doOutput = true
            input.use { ins -> conn.outputStream.use { ins.copyTo(it) } }
            val code = conn.responseCode
            drain(conn)
            code in 200..299
        } catch (_: Exception) {
            false
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
            try { input.close() } catch (_: Exception) {}
        }
    }

    /** Returns the number uploaded (already-present files count as done), or -1 if the server/folder is unreachable. */
    fun backupAll(
        ctx: Context, items: List<MediaItem>, base: String, user: String, pass: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false }
    ): Int {
        if (!ensureFolder(base, user, pass)) return -1
        var done = 0
        for (item in items) {
            if (isCancelled()) break
            if (upload(ctx, item, base, user, pass)) done++
            onProgress(done, items.size)
        }
        return done
    }
}
