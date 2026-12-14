package com.mediahub.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * Private files live in the app's own storage (filesDir/private).
 * File name format: "<originalDateMillis>__<originalName>" so the date survives a restore.
 * Uninstalling the app or clearing its data deletes them.
 */
class PrivateStore(context: Context) {

    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val dir = File(appContext.filesDir, "private").apply { mkdirs() }

    fun list(): List<MediaFile> {
        val files = dir.listFiles() ?: return emptyList()
        return files.filter { it.isFile }.map { f ->
            val parts = f.name.split("__", limit = 2)
            val date = if (parts.size == 2) parts[0].toLongOrNull() ?: f.lastModified() else f.lastModified()
            val name = if (parts.size == 2) parts[1] else f.name
            MediaFile(
                uri = Uri.fromFile(f),
                name = name,
                isVideo = isVideoName(name),
                size = f.length(),
                dateMillis = date,
                folder = "private",
            )
        }.sortedByDescending { it.dateMillis }
    }

    /** Copy a gallery file into private storage. Returns the new file, or null on failure. */
    fun copyIn(item: MediaFile): File? {
        var target = File(dir, "${item.dateMillis}__${item.name}")
        var n = 1
        while (target.exists()) {
            target = File(dir, "${item.dateMillis}__${n}_${item.name}")
            n++
        }
        return try {
            val input = resolver.openInputStream(item.uri) ?: return null
            input.use { ins -> target.outputStream().use { out -> ins.copyTo(out) } }
            // Sanity check so we never trash an original after a broken copy
            if (target.length() > 0 && (item.size <= 0 || target.length() == item.size)) {
                target
            } else {
                target.delete()
                null
            }
        } catch (e: Exception) {
            target.delete()
            null
        }
    }

    /** Copy a private file back into the public gallery (Pictures/Movies) and remove it from private. */
    fun restore(item: MediaFile): Boolean {
        val path = item.uri.path ?: return false
        val file = File(path)
        if (!file.exists()) return false

        val collection = if (item.isVideo) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, item.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(item.name, item.isVideo))
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                if (item.isVideo) "Movies/MediaHub" else "Pictures/MediaHub",
            )
            put(MediaStore.MediaColumns.DATE_TAKEN, item.dateMillis)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val newUri = resolver.insert(collection, values) ?: return false
        return try {
            val out = resolver.openOutputStream(newUri) ?: throw IOException("no output stream")
            out.use { o -> file.inputStream().use { it.copyTo(o) } }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(newUri, done, null, null)
            file.delete()
            true
        } catch (e: Exception) {
            resolver.delete(newUri, null, null)
            false
        }
    }

    fun deleteForever(item: MediaFile) {
        item.uri.path?.let { File(it).delete() }
    }

    private fun isVideoName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in setOf("mp4", "mkv", "3gp", "webm", "mov", "avi", "m4v", "ts")
    }

    private fun mimeOf(name: String, video: Boolean): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: if (video) "video/mp4" else "image/jpeg"
    }
}
