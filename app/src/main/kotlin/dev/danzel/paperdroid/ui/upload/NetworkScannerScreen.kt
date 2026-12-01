package dev.danzel.paperdroid.ui.upload

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.container
import dev.danzel.paperdroid.data.AppLog
import dev.danzel.paperdroid.scanner.ColorMode
import dev.danzel.paperdroid.scanner.DiscoveredScanner
import dev.danzel.paperdroid.scanner.Escl
import dev.danzel.paperdroid.scanner.NetworkScanner
import dev.danzel.paperdroid.scanner.ScanSettings
import dev.danzel.paperdroid.scanner.ScanSource
import dev.danzel.paperdroid.scanner.ScannerCaps
import dev.danzel.paperdroid.str
import dev.danzel.paperdroid.ui.settings.ChoiceRow
import dev.danzel.paperdroid.ui.settings.SimpleScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Scan from an AirScan/eSCL network scanner into the upload form (spec 05 §5). */
@Composable
fun NetworkScannerScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.container
    val scanner = remember { NetworkScanner(ctx, c.baseHttp) }
    val found by remember { scanner.discover() }.collectAsStateWithLifecycle(emptyList())
    var selected by remember { mutableStateOf<DiscoveredScanner?>(null) }
    var caps by remember { mutableStateOf<Pair<HttpUrl, ScannerCaps>?>(null) }
    var settings by remember { mutableStateOf<ScanSettings?>(null) }
    var pages by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(selected) {
        val s = selected ?: return@LaunchedEffect
        caps = null
        val result = runCatching { scanner.capabilities(s) }.onFailure { c.messages.error(it, str(R.string.scanner_failed)) }.getOrNull()
        caps = result
        settings = result?.second?.let(Escl::defaults)
    }

    fun startScan(base: HttpUrl, set: ScanSettings, version: String) = scope.launch {
        pages = 0
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss"))
        val work = File(ctx.cacheDir, "escl").apply { deleteRecursively() }
        try {
            val files = scanner.scan(base, set, version, work) { n -> pages = n }
            val out = File(File(ctx.cacheDir, "share").apply { mkdirs() }, "Scan $stamp.pdf")
            withContext(Dispatchers.IO) { NetworkScanner.mergeToPdf(files, set.resolution, out) }
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", out)
            onBack()
            c.pendingUploads.value = listOf(UploadItem.from(ctx, uri).copy(name = out.name, mime = "application/pdf"))
        } catch (e: Exception) {
            AppLog.w("Scanner", "scan failed", e)
            c.messages.show(str(R.string.scanner_failed) + ": " + (e.message ?: e.javaClass.simpleName))
        } finally {
            pages = null
            work.deleteRecursively()
        }
    }

    SimpleScaffold(selected?.name ?: stringResource(R.string.scanner_title), onBack = { if (selected != null && pages == null) selected = null else onBack() }) { mod ->
        val sel = selected
        when {
            sel == null -> Column(mod) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.padding(2.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.scanner_searching), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LazyColumn {
                    items(found, key = { it.id }) { s ->
                        ListItem(
                            leadingContent = { Icon(Icons.Default.Print, null) },
                            headlineContent = { Text(s.name) },
                            supportingContent = { Text(listOfNotNull(s.model, s.location).joinToString(" · ").ifEmpty { s.endpoints.first().host }) },
                            modifier = Modifier.clickable { selected = s },
                        )
                        HorizontalDivider()
                    }
                }
                Text(stringResource(R.string.scanner_hint), Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            caps == null || settings == null -> Column(mod, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                CircularProgressIndicator()
            }
            else -> Column(mod) {
                val (base, cp) = caps!!
                val set = settings!!
                val src = cp.sources.firstOrNull { it.source == set.source } ?: cp.sources.first()
                ChoiceRow(stringResource(R.string.scanner_source), set.source, cp.sources.map { it.source to sourceLabel(it.source) }) { s ->
                    cp.sources.firstOrNull { it.source == s }?.let { settings = Escl.forSource(it, set.color, set.resolution) }
                }
                ChoiceRow(stringResource(R.string.scanner_color), set.color, src.colorModes.ifEmpty { ColorMode.entries }.map { it to colorLabel(it) }) { m ->
                    settings = set.copy(color = Escl.nearestColor(src, m))
                }
                ChoiceRow(stringResource(R.string.scanner_resolution), set.resolution, src.resolutions.ifEmpty { listOf(set.resolution) }.map { it to "$it dpi" }) { r ->
                    settings = set.copy(resolution = r)
                }
                val p = pages
                if (p != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
                    Text(stringResource(R.string.scanner_pages, p), Modifier.padding(horizontal = 16.dp))
                } else Button(onClick = { startScan(base, set, cp.version) }, Modifier.padding(16.dp)) { Text(stringResource(R.string.scanner_scan)) }
            }
        }
    }
}

@Composable
private fun sourceLabel(s: ScanSource) = stringResource(
    when (s) { ScanSource.PLATEN -> R.string.scanner_platen; ScanSource.ADF -> R.string.scanner_adf; ScanSource.ADF_DUPLEX -> R.string.scanner_adf_duplex }
)

@Composable
private fun colorLabel(m: ColorMode) = stringResource(
    when (m) { ColorMode.COLOR -> R.string.scanner_color_color; ColorMode.GRAYSCALE -> R.string.scanner_color_gray; ColorMode.BLACK_WHITE -> R.string.scanner_color_bw }
)
