package dev.danzel.paperdroid.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.container
import dev.danzel.paperdroid.data.OfflineMode
import dev.danzel.paperdroid.data.sync.SyncPhase
import dev.danzel.paperdroid.data.sync.SyncTrigger
import dev.danzel.paperdroid.network.TransferCategory
import dev.danzel.paperdroid.ui.common.bytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Library size up to which "whole library" is recommended (spec 01 §8.2). */
private const val LIBRARY_RECOMMENDATION_MAX_DOCS = 2_000

@Composable
fun phaseLabel(p: SyncPhase) = stringResource(
    when (p) {
        SyncPhase.ELEMENTS -> R.string.sync_phase_elements
        SyncPhase.RECONCILE -> R.string.sync_phase_reconcile
        SyncPhase.SEED -> R.string.sync_phase_seed
        SyncPhase.FILL -> R.string.sync_phase_fill
        SyncPhase.FILES -> R.string.sync_phase_files
    }
)

/** Offline & Sync settings and status of one server (spec 01 §8.2). */
@Composable
fun OfflineSyncScreen(serverId: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.container
    val scope = rememberCoroutineScope()
    val conns by c.connections.connections.collectAsStateWithLifecycle()
    val conn = conns.orEmpty().firstOrNull { it.id == serverId } ?: return
    val session = remember(conn.id) { c.sessions.get(conn) }
    val progressMap by c.sync.progress.collectAsStateWithLifecycle()
    val progress = progressMap[serverId]
    val state by remember(serverId) { c.sync.observeState(serverId) }.collectAsStateWithLifecycle(null)
    val errors by remember(serverId) { c.sync.observeErrors(serverId) }.collectAsStateWithLifecycle(emptyList())
    val kept by session.keptIds.collectAsStateWithLifecycle(emptySet())
    val keptViews by session.keptViews.collectAsStateWithLifecycle(emptySet())
    val views by session.savedViews.collectAsStateWithLifecycle(emptyList())
    val fileCount by remember(serverId) { c.db.cache().observeFileCount(serverId) }.collectAsStateWithLifecycle(0)
    val fileBytes by remember(serverId) { c.db.cache().observeServerFileSize(serverId) }.collectAsStateWithLifecycle(0L)
    val transfer by c.transferStats.bytes.collectAsStateWithLifecycle()
    val docCount by produceState(0, serverId, state) { value = withContext(Dispatchers.IO) { c.db.cache().documentCount(serverId) } }
    val storage by produceState(0L to 0L, fileBytes) {
        value = withContext(Dispatchers.IO) {
            fun size(f: File): Long = if (f.isDirectory) f.listFiles()?.sumOf(::size) ?: 0 else f.length()
            ctx.getDatabasePath("paper-droid.sqlite").length() to size(File(ctx.cacheDir, "thumbs"))
        }
    }
    var confirmRecent by remember { mutableStateOf(false) }

    SimpleScaffold(stringResource(R.string.offline_title), onBack) { mod ->
        Column(mod.verticalScroll(rememberScrollState())) {
            SectionHeader(stringResource(R.string.offline_mode))
            @Composable fun modeRow(mode: OfflineMode, title: Int, sub: Int) = ListItem(
                headlineContent = { Text(stringResource(title)) },
                supportingContent = { Text(stringResource(sub)) },
                leadingContent = {
                    RadioButton(conn.offlineMode == mode, onClick = {
                        if (mode == conn.offlineMode) return@RadioButton
                        if (mode == OfflineMode.RECENT) confirmRecent = true
                        else scope.launch { c.sync.setOfflineMode(serverId, mode) }
                    })
                },
            )
            modeRow(OfflineMode.RECENT, R.string.offline_mode_recent, R.string.offline_mode_recent_sub)
            modeRow(OfflineMode.LIBRARY, R.string.offline_mode_library, R.string.offline_mode_library_sub)
            if (docCount > 0) Text(
                stringResource(
                    if (docCount <= LIBRARY_RECOMMENDATION_MAX_DOCS) R.string.offline_recommend_library else R.string.offline_recommend_recent,
                    docCount,
                ),
                Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SwitchRow(stringResource(R.string.offline_cellular), stringResource(R.string.offline_cellular_sub), conn.syncOverCellular) { v ->
                scope.launch { c.connections.update(serverId) { it.copy(syncOverCellular = v) } }
            }

            SectionHeader(stringResource(R.string.offline_status))
            val p = progress
            if (p?.running == true) {
                ListItem(
                    headlineContent = { Text(p.phase?.let { phaseLabel(it) } ?: stringResource(R.string.offline_syncing)) },
                    supportingContent = {
                        Column {
                            if (p.total > 0) {
                                Text(stringResource(R.string.offline_progress, p.done, p.total))
                                LinearProgressIndicator({ p.done.toFloat() / p.total }, Modifier.fillMaxWidth().padding(top = 4.dp))
                            } else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                        }
                    },
                    leadingContent = { Icon(Icons.Default.Sync, null) },
                )
            }
            val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
            ListItem(
                overlineContent = { Text(stringResource(R.string.offline_last_updated)) },
                headlineContent = { Text(state?.lastSuccessfulSyncAt?.let { fmt.format(Date(it)) } ?: stringResource(R.string.offline_never)) },
            )
            if (conn.offlineMode == OfflineMode.LIBRARY) ListItem(
                overlineContent = { Text(stringResource(R.string.offline_library_complete)) },
                headlineContent = { Text(state?.libraryCoverageAt?.let { fmt.format(Date(it)) } ?: stringResource(R.string.offline_never)) },
            )
            errors.forEach { e ->
                val scopeLabel = SyncPhase.entries.firstOrNull { it.name == e.scope }?.let { phaseLabel(it) } ?: stringResource(R.string.offline_list_failed)
                ListItem(
                    leadingContent = { Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error) },
                    headlineContent = { Text(scopeLabel) },
                    supportingContent = { Text(e.message) },
                )
            }
            ListItem(overlineContent = { Text(stringResource(R.string.offline_files_local)) }, headlineContent = { Text("$fileCount · ${bytes(fileBytes)}") })
            if (p?.running == true && p.phase == SyncPhase.FILES && p.total > 0)
                ListItem(overlineContent = { Text(stringResource(R.string.offline_files_downloading)) }, headlineContent = { Text("${p.total - p.done}") })
            ListItem(overlineContent = { Text(stringResource(R.string.offline_kept_count)) }, headlineContent = { Text("${kept.size}") })
            Button(
                onClick = { c.sync.request(SyncTrigger.SETTINGS, setOf(serverId), full = conn.offlineMode == OfflineMode.LIBRARY) },
                enabled = p?.running != true,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            ) { Text(stringResource(R.string.offline_sync_now)) }

            if (views.isNotEmpty()) {
                SectionHeader(stringResource(R.string.offline_kept_views))
                views.forEach { v ->
                    SwitchRow(v.name, null, v.id in keptViews) { on ->
                        scope.launch {
                            session.keepView(v.id, on)
                            if (on) c.sync.request(SyncTrigger.SETTINGS, setOf(serverId))
                        }
                    }
                }
            }

            SectionHeader(stringResource(R.string.offline_storage))
            ListItem(overlineContent = { Text(stringResource(R.string.storage_database)) }, headlineContent = { Text(bytes(storage.first)) })
            ListItem(overlineContent = { Text(stringResource(R.string.storage_documents_server)) }, headlineContent = { Text(bytes(fileBytes)) })
            ListItem(overlineContent = { Text(stringResource(R.string.storage_thumbnails)) }, headlineContent = { Text(bytes(storage.second)) })

            SectionHeader(stringResource(R.string.offline_transfer))
            TransferCategory.entries.forEach { cat ->
                ListItem(overlineContent = { Text(transferLabel(cat)) }, headlineContent = { Text(bytes(transfer[cat] ?: 0)) })
            }
            Text(
                stringResource(R.string.offline_transfer_since, DateFormat.getDateInstance().format(Date(c.transferStats.since))),
                Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { c.transferStats.reset() }, Modifier.padding(horizontal = 8.dp)) { Text(stringResource(R.string.offline_transfer_reset)) }
        }
    }

    if (confirmRecent) AlertDialog(
        onDismissRequest = { confirmRecent = false },
        title = { Text(stringResource(R.string.offline_confirm_recent_title)) },
        text = { Text(stringResource(R.string.offline_confirm_recent_text)) },
        confirmButton = {
            TextButton(onClick = { confirmRecent = false; scope.launch { c.sync.setOfflineMode(serverId, OfflineMode.RECENT) } }) {
                Text(stringResource(R.string.offline_confirm_recent_ok))
            }
        },
        dismissButton = { TextButton(onClick = { confirmRecent = false }) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun transferLabel(c: TransferCategory) = stringResource(
    when (c) {
        TransferCategory.API -> R.string.transfer_api
        TransferCategory.THUMBNAILS -> R.string.transfer_thumbnails
        TransferCategory.DOCUMENTS -> R.string.transfer_documents
        TransferCategory.BACKGROUND -> R.string.transfer_background
        TransferCategory.OTHER -> R.string.transfer_other
    }
)
