package dev.otmgram.data

import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import android.provider.MediaStore.MediaColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class GalleryAsset(val uri: Uri, val added: Long, val id: Long, val duration: Int?, val gif: Boolean)
internal data class GalleryFolder(val id: String, val name: String)

/** Read only the visual media Android currently makes available to this app. */
internal class DeviceGallery(private val resolver: ContentResolver) {
    private val source = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
    private val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    private val videos = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    private val visual = "${FileColumns.MEDIA_TYPE} IN (${FileColumns.MEDIA_TYPE_IMAGE}, ${FileColumns.MEDIA_TYPE_VIDEO}) AND ${MediaColumns.IS_PENDING}=0"

    /** A pair of sort keys avoids duplicates as new photos arrive between requests. */
    suspend fun page(folder: String?, after: GalleryAsset?, limit: Int): List<GalleryAsset> = withContext(Dispatchers.IO) {
        val args = mutableListOf<String>()
        val added = MediaColumns.DATE_ADDED
        val id = MediaColumns._ID
        val selection = buildString {
            append(visual)
            if (folder != null) {
                append(" AND ${MediaColumns.BUCKET_ID}=?")
                args += folder
            }
            if (after != null) {
                append(" AND ($added<? OR ($added=? AND $id<?))")
                args += listOf(after.added.toString(), after.added.toString(), after.id.toString())
            }
        }
        val query = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args.toTypedArray())
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "$added DESC, $id DESC")
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        val columns = arrayOf(id, added, FileColumns.MEDIA_TYPE, MediaColumns.DURATION, MediaColumns.MIME_TYPE)
        val results = ArrayList<GalleryAsset>()
        checkNotNull(resolver.query(source, columns, query, null)).use { rows ->
            while (results.size < limit && rows.moveToNext()) {
                ensureActive()
                val isVideo = rows.getInt(2) == FileColumns.MEDIA_TYPE_VIDEO
                val key = rows.getLong(0)
                val uri = ContentUris.withAppendedId(if (isVideo) videos else images, key)
                val seconds = if (isVideo) (rows.getLong(3) / 1000).toInt() else null
                results += GalleryAsset(uri, rows.getLong(1), key, seconds, rows.getString(4) == "image/gif")
            }
        }
        results
    }

    /** Only walk the folder names when the user actually opens the album chooser. */
    suspend fun folders(): List<GalleryFolder> = withContext(Dispatchers.IO) {
        val columns = arrayOf(MediaColumns.BUCKET_ID, MediaColumns.BUCKET_DISPLAY_NAME)
        val folders = mutableMapOf<String, GalleryFolder>()
        resolver.query(source, columns, visual, null, null)?.use { rows ->
            while (rows.moveToNext()) {
                ensureActive()
                val id = rows.getString(0) ?: continue
                val name = rows.getString(1)?.takeIf(String::isNotBlank) ?: continue
                folders.getOrPut(id) { GalleryFolder(id, name) }
            }
        }
        folders.values.sortedBy { it.name.lowercase() }
    }
}
