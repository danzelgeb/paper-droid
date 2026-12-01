package dev.danzel.paperdroid.ui.asn

import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.describe
import dev.danzel.paperdroid.model.AsnBarcode
import dev.danzel.paperdroid.model.Document
import dev.danzel.paperdroid.ui.common.Thumbnails
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

private sealed interface Hit {
    val key: String
    data class NoAsn(val text: String) : Hit { override val key = "raw:$text" }
    data class Loading(val asn: Int) : Hit { override val key = "asn:$asn" }
    data class Found(val asn: Int, val doc: Document) : Hit { override val key = "asn:$asn" }
    data class Missing(val asn: Int) : Hit { override val key = "asn:$asn" }
    data class Failed(val asn: Int, val message: String) : Hit { override val key = "asn:$asn" }
}

/** Live ASN barcode scanner (spec 05 §6). Camera stops automatically when a document is opened on top. */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AsnScannerScreen(session: ServerSession, onBack: () -> Unit, onOpenDocument: (Int) -> Unit) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }

    val config by session.serverConfig.collectAsStateWithLifecycle(null)
    val hits = remember { mutableStateListOf<Hit>() }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    fun onCode(text: String) {
        val asn = AsnBarcode.parse(text, config?.barcodeAsnPrefix, session.connection.url.host)
        val hit: Hit = if (asn == null) Hit.NoAsn(text) else Hit.Loading(asn)
        if (hits.any { it.key == hit.key }) return
        hits.add(0, hit)
        if (hits.size > 10) hits.removeAt(hits.lastIndex)
        if (asn == null) return
        scope.launch {
            val result = try {
                session.documentByAsn(asn)?.let { Hit.Found(asn, it) } ?: Hit.Missing(asn)
            } catch (e: Exception) {
                Hit.Failed(asn, describe(e))
            }
            if (result is Hit.Found) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            val i = hits.indexOfFirst { it.key == hit.key }
            if (i >= 0) hits[i] = result
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.asn_scan)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
        )
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (granted) CameraPreview(::onCode)
            else Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.asn_camera_needed))
                Button(onClick = { permission.launch(Manifest.permission.CAMERA) }, Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.asn_allow_camera)) }
            }
            LazyColumn(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                reverseLayout = true,
            ) {
                items(hits, key = { it.key }) { HitCard(session, it, onOpenDocument) }
            }
        }
    }
}

@Composable
private fun HitCard(session: ServerSession, hit: Hit, onOpen: (Int) -> Unit) {
    val ctx = LocalContext.current
    Card(Modifier.fillMaxWidth().let { m -> if (hit is Hit.Found) m.clickable { onOpen(hit.doc.id) } else m }) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            when (hit) {
                is Hit.Found -> AsyncImage(
                    model = session.api.thumbnailUrl(hit.doc).toString(),
                    imageLoader = Thumbnails.loader(ctx, session),
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                )
                is Hit.Loading -> CircularProgressIndicator(Modifier.size(24.dp))
                is Hit.Failed -> Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                else -> Icon(Icons.Default.SearchOff, null)
            }
            Column(Modifier.weight(1f)) {
                val (title, sub) = when (hit) {
                    is Hit.Found -> hit.doc.title to "ASN ${hit.asn}"
                    is Hit.Loading -> "ASN ${hit.asn}" to stringResource(R.string.asn_searching)
                    is Hit.Missing -> "ASN ${hit.asn}" to stringResource(R.string.asn_missing)
                    is Hit.Failed -> "ASN ${hit.asn}" to hit.message
                    is Hit.NoAsn -> stringResource(R.string.asn_none) to hit.text
                }
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraPreview(onCode: (String) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(ctx) }
    val latest by androidx.compose.runtime.rememberUpdatedState(onCode)

    DisposableEffect(owner) {
        val executor = Executors.newSingleThreadExecutor()
        val scanner = BarcodeScanning.getClient()
        val main = ContextCompat.getMainExecutor(ctx)
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(executor) { proxy ->
                val media = proxy.image
                if (media == null) { proxy.close(); return@setAnalyzer }
                scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                    .addOnSuccessListener(main) { codes -> codes.mapNotNull { it.rawValue }.forEach { latest(it) } }
                    .addOnCompleteListener { proxy.close() }
            }
            provider.unbindAll()
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, main)
        onDispose {
            if (future.isDone) future.get().unbindAll()
            scanner.close()
            executor.shutdown()
        }
    }
    AndroidView({ previewView }, Modifier.fillMaxSize())
}
