package app.twincam.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import app.twincam.core.Tag
import app.twincam.core.logW
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Penyimpanan via MediaStore di DCIM/TwinCam (D-07, F-12). IS_PENDING=1 selama menulis. */
class MediaStoreWriter(private val context: Context) {
    private val resolver: ContentResolver get() = context.contentResolver

    class Entry(val uri: Uri, val pfd: ParcelFileDescriptor, val displayName: String)

    fun timestamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun videoName(ts: String, suffix: String = "", log: Boolean = false) =
        "TWC_$ts$suffix${if (log) "_LOG" else ""}.mp4"

    fun openVideo(displayName: String): Entry = open(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, displayName, "video/mp4", "DCIM/TwinCam")

    fun openImage(displayName: String, mime: String): Entry =
        open(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, displayName, mime, "DCIM/TwinCam")

    private fun open(collection: Uri, name: String, mime: String, relPath: String): Entry {
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, v) ?: error("MediaStore.insert gagal untuk $name")
        val pfd = resolver.openFileDescriptor(uri, "w") ?: error("openFileDescriptor gagal untuk $name")
        return Entry(uri, pfd, name)
    }

    fun commit(e: Entry) {
        try { e.pfd.close() } catch (t: Exception) { logW(Tag.MUX, "close pfd gagal", t) }
        val v = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        resolver.update(e.uri, v, null, null)
    }

    /** File rusak/kosong: hapus entri agar tidak tersisa sampah di galeri. */
    fun discard(e: Entry) {
        try { e.pfd.close() } catch (t: Exception) { logW(Tag.MUX, "close pfd gagal", t) }
        resolver.delete(e.uri, null, null)
    }

    /** Thumbnail galeri: URI video/foto terbaru milik TwinCam. */
    fun latestUri(): Uri? {
        val proj = arrayOf(MediaStore.MediaColumns._ID)
        val sel = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        val args = arrayOf("DCIM/TwinCam%")
        for (col in listOf(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)) {
            resolver.query(col, proj, sel, args, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                if (c.moveToFirst()) return android.content.ContentUris.withAppendedId(col, c.getLong(0))
            }
        }
        return null
    }
}
