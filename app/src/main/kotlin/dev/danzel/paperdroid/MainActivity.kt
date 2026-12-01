package dev.danzel.paperdroid

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.danzel.paperdroid.ui.PaperDroidTheme
import dev.danzel.paperdroid.ui.Root
import dev.danzel.paperdroid.ui.upload.UploadItem
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent { PaperDroidTheme { Root(container) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    @Suppress("DEPRECATION")
    private fun <T> Intent.extra(name: String, cls: Class<T>): T? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(name, cls) else getParcelableExtra(name) as? T

    @Suppress("DEPRECATION")
    private fun Intent.extraList(name: String): List<Uri> =
        (if (Build.VERSION.SDK_INT >= 33) getParcelableArrayListExtra(name, Uri::class.java) else getParcelableArrayListExtra(name)).orEmpty()

    /** Share intents → upload queue (Android share-extension equivalent); x-paperless:// → router. */
    private fun handle(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_SEND -> {
                val uri = intent.extra(Intent.EXTRA_STREAM, Uri::class.java)
                val items = when {
                    uri != null -> listOf(UploadItem.from(this, uri))
                    intent.getStringExtra(Intent.EXTRA_TEXT) != null -> {
                        // plain text share → upload as .txt
                        val f = File(cacheDir, "shared-${System.currentTimeMillis()}.txt").apply { writeText(intent.getStringExtra(Intent.EXTRA_TEXT)!!) }
                        listOf(UploadItem(Uri.fromFile(f), intent.getStringExtra(Intent.EXTRA_SUBJECT)?.let { "$it.txt" } ?: f.name, "text/plain", f.length()))
                    }
                    else -> emptyList()
                }
                if (items.isNotEmpty()) container.pendingUploads.value = items
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val items = intent.extraList(Intent.EXTRA_STREAM).map { UploadItem.from(this, it) }
                if (items.isNotEmpty()) container.pendingUploads.value = items
            }
            Intent.ACTION_VIEW -> intent.data?.takeIf { it.scheme == "x-paperless" }?.let {
                if (it.host == "oidc-callback") container.oidcCallback.value = it.toString()
                else container.pendingRoute.value = it.toString()
            }
        }
    }
}
