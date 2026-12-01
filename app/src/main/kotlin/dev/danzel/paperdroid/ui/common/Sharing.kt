package dev.danzel.paperdroid.ui.common

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

object Sharing {
    /** Copy into the shareable cache dir under [name] and return a content URI. */
    fun shareableUri(ctx: Context, file: File, name: String): android.net.Uri {
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000 }?.forEach { it.delete() }
        val out = File(dir, name)
        file.copyTo(out, overwrite = true)
        return FileProvider.getUriForFile(ctx, ctx.packageName + ".files", out)
    }

    fun shareFile(ctx: Context, file: File, name: String, mime: String?) {
        val uri = shareableUri(ctx, file, name)
        val send = Intent(Intent.ACTION_SEND).setType(mime ?: "application/octet-stream")
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, name))
    }

    fun openWith(ctx: Context, file: File, name: String, mime: String?) {
        val uri = shareableUri(ctx, file, name)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime ?: "application/octet-stream")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(view, name))
    }

    fun shareText(ctx: Context, text: String) {
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    fun copy(ctx: Context, label: String, text: String) {
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
    }
}
