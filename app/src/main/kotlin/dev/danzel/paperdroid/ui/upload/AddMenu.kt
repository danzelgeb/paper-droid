package dev.danzel.paperdroid.ui.upload

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.container
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Launchers for all upload sources; results land in [AppContainer.pendingUploads]. */
class UploadLaunchers(val scan: () -> Unit, val files: () -> Unit, val photos: () -> Unit)

@Composable
fun rememberUploadLaunchers(): UploadLaunchers {
    val ctx = LocalContext.current
    val c = ctx.container
    fun enqueue(items: List<UploadItem>) { if (items.isNotEmpty()) c.pendingUploads.value = items }

    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        enqueue(uris.map { UploadItem.from(ctx, it) })
    }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        enqueue(uris.map { UploadItem.from(ctx, it, "photo") })
    }
    val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        val result = GmsDocumentScanningResult.fromActivityResultIntent(res.data) ?: return@rememberLauncherForActivityResult
        result.pdf?.let { pdf ->
            val name = "Scan " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss")) + ".pdf"
            enqueue(listOf(UploadItem.from(ctx, pdf.uri).copy(name = name, mime = "application/pdf")))
        }
    }
    return remember {
        UploadLaunchers(
            scan = {
                val opts = GmsDocumentScannerOptions.Builder()
                    .setGalleryImportAllowed(true)
                    .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
                    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                    .build()
                val act = ctx.findActivity() ?: return@UploadLaunchers
                GmsDocumentScanning.getClient(opts).getStartScanIntent(act)
                    .addOnSuccessListener { scanner.launch(IntentSenderRequest.Builder(it).build()) }
                    .addOnFailureListener { c.messages.show(dev.danzel.paperdroid.str(R.string.add_scanner_unavailable, it.message ?: "")) }
            },
            files = { files.launch(arrayOf("*/*")) },
            photos = { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        )
    }
}

@Composable
fun AddMenu(canAdd: Boolean, onNetworkScanner: (() -> Unit)?, scanRequested: Boolean = false, onScanConsumed: () -> Unit = {}) {
    val launchers = rememberUploadLaunchers()
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(scanRequested) { if (scanRequested) { onScanConsumed(); launchers.scan() } }
    if (!canAdd) return
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.Add, stringResource(R.string.add_document)) }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.add_scan)) }, { open = false; launchers.scan() }, leadingIcon = { Icon(Icons.Default.DocumentScanner, null) })
            onNetworkScanner?.let { DropdownMenuItem({ Text(stringResource(R.string.scanner_title)) }, { open = false; it() }, leadingIcon = { Icon(Icons.Default.Print, null) }) }
            DropdownMenuItem({ Text(stringResource(R.string.add_import_file)) }, { open = false; launchers.files() }, leadingIcon = { Icon(Icons.Default.FileOpen, null) })
            DropdownMenuItem({ Text(stringResource(R.string.add_import_photos)) }, { open = false; launchers.photos() }, leadingIcon = { Icon(Icons.Default.Photo, null) })
        }
    }
}
