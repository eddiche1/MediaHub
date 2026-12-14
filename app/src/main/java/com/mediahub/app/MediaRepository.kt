package com.mediahub.app

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.security.MessageDigest

/** Reads photos/videos from MediaStore and builds the system trash/delete requests. */
class MediaRepository(context: Context) {

    private val resolver: ContentResolver = context.applicationContext.contentResolver

    /** trashed = false -> normal items, true -> items currently in the system trash. */
    fun query(trashed: Boolean): List<MediaFile> =
        queryCollection(video = false, trashed = trashed) +
            queryCollection(video = true, trashed = trashed)

    private fun queryCollection(video: Boolean, trashed: Boolean): List<MediaFile> {
        val base: Uri = if (video) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        }
        val cols = mutableListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.RELATIVE_PATH,
        )
        if (video) cols.add(MediaStore.Video.VideoColumns.DURATION)

        // MATCH_ONLY = only trashed items, MATCH_EXCLUDE = only normal items
        val args = Bundle().apply {
            putInt(
                MediaStore.QUERY_ARG_MATCH_TRASHED,
                if (trashed) MediaStore.MATCH_ONLY else MediaStore.MATCH_EXCLUDE,
            )
        }

        val out = ArrayList<MediaFile>()
        try {
            resolver.query(base, cols.toTypedArray(), args, null)?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val iName = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val iSize = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val iTaken = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
                val iAdded = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                val iPath = c.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
                val iDur = if (video) {
                    c.getColumnIndexOrThrow(MediaStore.Video.VideoColumns.DURATION)
                } else {
                    -1
                }
                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    val taken = c.getLong(iTaken)
                    val added = c.getLong(iAdded) * 1000L
                    out.add(
                        MediaFile(
                            uri = ContentUris.withAppendedId(base, id),
                            name = c.getString(iName) ?: "",
                            isVideo = video,
                            size = c.getLong(iSize),
                            // DATE_TAKEN = when it was shot; fall back to when it was added/downloaded
                            dateMillis = if (taken > 0) taken else added,
                            folder = c.getString(iPath) ?: "",
                            durationMs = if (iDur >= 0) c.getLong(iDur) else 0L,
                        ),
                    )
                }
            }
        } catch (e: SecurityException) {
            // No permission yet -> empty list
        } catch (e: IllegalArgumentException) {
            // Unexpected column problem -> empty list instead of crashing
        }
        return out
    }

    /** System dialog that moves files to / out of the trash (one prompt for the whole batch). */
    fun trashSender(items: List<MediaFile>, trash: Boolean): IntentSender =
        MediaStore.createTrashRequest(resolver, items.map { it.uri }, trash).intentSender

    /** System dialog that deletes files permanently. */
    fun deleteSender(items: List<MediaFile>): IntentSender =
        MediaStore.createDeleteRequest(resolver, items.map { it.uri }).intentSender

    /**
     * Exact duplicates: group by file size first (cheap), then confirm with SHA-256.
     * Groups are returned with the oldest file first.
     */
    suspend fun findDuplicates(onProgress: (done: Int, total: Int) -> Unit): List<List<MediaFile>> =
        withContext(Dispatchers.IO) {
            val all = query(trashed = false)
            val bySize = all.filter { it.size > 0 }
                .groupBy { it.size }
                .filter { it.value.size > 1 }
            val total = bySize.values.sumOf { it.size }
            var done = 0
            onProgress(0, total)

            val groups = ArrayList<List<MediaFile>>()
            for (sameSize in bySize.values) {
                ensureActive()
                val byHash = HashMap<String, MutableList<MediaFile>>()
                for (f in sameSize) {
                    ensureActive()
                    val h = sha256(f.uri)
                    if (h != null) byHash.getOrPut(h) { mutableListOf() }.add(f)
                    done++
                    onProgress(done, total)
                }
                for (g in byHash.values) {
                    if (g.size > 1) groups.add(g.sortedBy { it.dateMillis })
                }
            }
            // Biggest wasted space first
            groups.sortedByDescending { (it.size - 1) * it.first().size }
        }

    private fun sha256(uri: Uri): String? {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            val input = resolver.openInputStream(uri) ?: return null
            input.use { ins ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            null
        }
    }
}
