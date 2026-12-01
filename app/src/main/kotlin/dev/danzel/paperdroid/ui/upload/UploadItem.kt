package dev.danzel.paperdroid.ui.upload

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source

/** A file queued for upload (from picker, scanner or share intent). */
data class UploadItem(val uri: Uri, val name: String, val mime: String, val size: Long?) {
    companion object {
        fun from(ctx: Context, uri: Uri, fallbackName: String = "document"): UploadItem {
            val cr = ctx.contentResolver
            var name: String? = null
            var size: Long? = null
            if (uri.scheme == ContentResolver.SCHEME_CONTENT) runCatching {
                cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        name = c.getString(0)
                        size = if (c.isNull(1)) null else c.getLong(1)
                    }
                }
            }
            val ext = name?.substringAfterLast('.', "")?.lowercase()
            val mime = cr.getType(uri) ?: ext?.let { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) } ?: "application/octet-stream"
            val finalName = name ?: (fallbackName + (MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.let { ".$it" } ?: ""))
            return UploadItem(uri, finalName, mime, size)
        }
    }

    val baseName get() = name.substringBeforeLast('.')
}

/** Streams a content URI without loading it into memory. */
class ContentUriBody(private val cr: ContentResolver, private val item: UploadItem) : RequestBody() {
    override fun contentType(): MediaType? = item.mime.toMediaTypeOrNull()
    override fun contentLength(): Long = item.size ?: -1
    override fun writeTo(sink: BufferedSink) {
        cr.openInputStream(item.uri)!!.source().use { sink.writeAll(it) }
    }
}
