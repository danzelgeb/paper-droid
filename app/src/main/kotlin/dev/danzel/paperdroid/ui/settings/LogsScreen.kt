package dev.danzel.paperdroid.ui.settings

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.danzel.paperdroid.BuildConfig
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.data.AppLog
import java.io.File
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** View, filter and export app logs (spec 01 §8.7). */
@Composable
fun LogsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val entries by AppLog.entries.collectAsStateWithLifecycle()
    var minLevel by remember { mutableStateOf(AppLog.Level.INFO) }
    var query by remember { mutableStateOf("") }
    val time = remember { DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault()) }
    val shown = entries.asReversed().filter { it.level >= minLevel && (query.isBlank() || it.message.contains(query, true) || it.tag.contains(query, true)) }

    SimpleScaffold(stringResource(R.string.settings_logs), onBack, actions = {
        IconButton(onClick = {
            val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
            val f = File(dir, "paper-droid-log.txt")
            f.writeText("Paper Droid ${BuildConfig.VERSION_NAME}, Android ${android.os.Build.VERSION.RELEASE}\n\n" + AppLog.persisted())
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(Intent.createChooser(send, null))
        }) { Icon(Icons.Default.Share, stringResource(R.string.logs_export)) }
        IconButton(onClick = { AppLog.clear() }) { Icon(Icons.Default.Delete, stringResource(R.string.logs_clear)) }
    }) { mod ->
        Column(mod) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), singleLine = true,
                placeholder = { Text(stringResource(R.string.logs_filter)) })
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppLog.Level.entries.forEach { l -> FilterChip(minLevel == l, { minLevel = l }, { Text(l.name) }) }
            }
            if (shown.isEmpty()) Text(stringResource(R.string.logs_empty), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn {
                items(shown) { e ->
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text("${time.format(e.at)} ${e.level.name} · ${e.tag}", style = MaterialTheme.typography.labelSmall,
                            color = if (e.level >= AppLog.Level.WARN) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(e.message, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
