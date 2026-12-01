package dev.danzel.paperdroid.ui.settings

import dev.danzel.paperdroid.str
import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.danzel.paperdroid.FilterChip
import dev.danzel.paperdroid.container
import dev.danzel.paperdroid.data.Connection
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.model.ApiVersions
import dev.danzel.paperdroid.model.Document
import dev.danzel.paperdroid.model.PermissionOp
import dev.danzel.paperdroid.model.PermissionResource
import dev.danzel.paperdroid.model.RemoteVersion
import dev.danzel.paperdroid.model.Version
import dev.danzel.paperdroid.ui.common.Lookup
import dev.danzel.paperdroid.ui.common.bytes
import dev.danzel.paperdroid.ui.common.lookup
import dev.danzel.paperdroid.ui.edit.EditSheet
import dev.danzel.paperdroid.ui.edit.TagsEditor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimpleScaffold(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable (Modifier) -> Unit) {
    Scaffold(topBar = {
        TopAppBar(title = { Text(title) }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } }, actions = { actions() })
    }) { pad -> content(Modifier.padding(pad).fillMaxSize()) }
}

// ------------------------------------------------------------------ connections (spec 01 §2, §8.3)

@Composable
fun ConnectionsScreen(onBack: () -> Unit, onAdd: () -> Unit, onOfflineSync: (String) -> Unit, onReauth: (String) -> Unit) {
    val c = LocalContext.current.container
    val list by c.connections.connections.collectAsStateWithLifecycle()
    val active by c.connections.active.collectAsStateWithLifecycle()
    var details by remember { mutableStateOf<Connection?>(null) }
    SimpleScaffold(stringResource(R.string.settings_connections), onBack, actions = { IconButton(onClick = onAdd) { Icon(Icons.Default.Add, stringResource(R.string.docs_add_server)) } }) { mod ->
        LazyColumn(mod) {
            items(list.orEmpty(), key = { it.id }) { conn ->
                ListItem(
                    leadingContent = { Icon(Icons.Default.Dns, null) },
                    headlineContent = { Text(conn.displayName) },
                    supportingContent = { Text(conn.label + if (conn.needsAuth) " · " + stringResource(R.string.conn_needs_auth) else "") },
                    trailingContent = { if (conn.id == active?.id) Icon(Icons.Default.Check, stringResource(R.string.conn_active)) },
                    modifier = Modifier.clickable { details = conn },
                )
                HorizontalDivider()
            }
        }
    }
    details?.let { conn -> ConnectionDetails(conn, conn.id == active?.id, onReauth, onOfflineSync, onDismiss = { details = null }) }
}

@Composable
private fun ConnectionDetails(conn: Connection, isActive: Boolean, onReauth: (String) -> Unit, onOfflineSync: (String) -> Unit, onDismiss: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val session = remember(conn) { c.sessions.get(conn) }
    val lookup by remember(session) { session.lookup() }.collectAsStateWithLifecycle(Lookup())
    val remote by produceState<RemoteVersion?>(null, conn.id) { value = runCatching { session.api.remoteVersion() }.getOrNull() }
    var confirm by remember { mutableStateOf(false) }
    var tagsOpen by remember { mutableStateOf(false) }
    EditSheet(conn.displayName, onDismiss, null) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            @Composable fun row(k: String, v: String?) = ListItem(overlineContent = { Text(k) }, headlineContent = { Text(v ?: "–") })
            row("URL", conn.url.toString())
            row(stringResource(R.string.conn_user), conn.user?.let { it.username + if (it.isSuperuser) " (Superuser)" else "" })
            row(stringResource(R.string.conn_paperless_version), conn.backendVersion?.toString() ?: stringResource(R.string.common_unknown))
            row(stringResource(R.string.conn_api_version), conn.apiVersion?.toString())
            if (conn.backendVersion?.let { it < Version(1, 14, 1) } == true || (conn.apiVersion ?: ApiVersions.MIN) < ApiVersions.MIN)
                Row(Modifier.padding(horizontal = 16.dp)) { Icon(Icons.Default.Warning, null); Text(stringResource(R.string.conn_version_unsupported), Modifier.padding(start = 6.dp)) }
            remote?.takeIf { it.updateAvailable }?.let { Text(stringResource(R.string.conn_update_available, it.cleanVersion ?: ""), Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.primary) }
            row(stringResource(R.string.conn_auth), conn.authMethod.name)
            if (conn.extraHeaders.isNotEmpty()) row(stringResource(R.string.conn_headers), conn.extraHeaders.joinToString { it.key })
            conn.identityName?.let { row(stringResource(R.string.conn_client_cert), dev.danzel.paperdroid.data.Identities.displayName(it)) }
            ListItem(
                overlineContent = { Text(stringResource(R.string.conn_default_upload_tags)) },
                headlineContent = { Text(conn.defaultUploadTags.mapNotNull { lookup.tagMap[it]?.name }.joinToString().ifEmpty { "–" }) },
                modifier = Modifier.clickable { tagsOpen = true },
            )
            ListItem(
                overlineContent = { Text(stringResource(R.string.offline_title)) },
                headlineContent = { Text(stringResource(if (conn.offlineMode == dev.danzel.paperdroid.data.OfflineMode.LIBRARY) R.string.offline_mode_library else R.string.offline_mode_recent)) },
                modifier = Modifier.clickable { onDismiss(); onOfflineSync(conn.id) },
            )
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isActive) Button(onClick = { c.connections.setActive(conn.id); onDismiss() }) { Text(stringResource(R.string.conn_activate)) }
                TextButton(onClick = { onDismiss(); onReauth(conn.id) }) { Text(stringResource(R.string.docs_sign_in_again)) }
                TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.conn_disconnect), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (tagsOpen) {
        var sel by remember { mutableStateOf(conn.defaultUploadTags) }
        EditSheet(stringResource(R.string.conn_default_upload_tags), { tagsOpen = false }, { c.connections.update(conn.id) { it.copy(defaultUploadTags = sel) }; true }) {
            TagsEditor(lookup, sel, emptyList(), { sel = it }, null)
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.conn_disconnect_title)) },
        text = { Text(stringResource(R.string.conn_disconnect_text, conn.displayName)) },
        confirmButton = { TextButton(onClick = { confirm = false; scope.launch { c.connections.remove(conn.id); c.sessions.drop(conn.id); onDismiss() } }) { Text(stringResource(R.string.conn_disconnect)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.action_cancel)) } },
    )
}

// ------------------------------------------------------------------ trash (spec 01 §8.4)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(session: ServerSession, onBack: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    var docs by remember { mutableStateOf<List<Document>?>(null) }
    var loading by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<Int>() }
    var confirm by remember { mutableStateOf<Pair<String, List<Int>?>?>(null) }
    suspend fun load() { loading = true; docs = runCatching { session.api.trash() }.onFailure { c.messages.error(it, str(R.string.settings_trash)) }.getOrNull() ?: docs; loading = false }
    LaunchedEffect(Unit) { load() }
    fun act(action: String, ids: List<Int>?) = scope.launch {
        try { session.api.trashAction(action, ids); selected.clear(); load() } catch (e: Exception) { c.messages.error(e, str(R.string.settings_trash)) }
    }
    SimpleScaffold(stringResource(R.string.settings_trash), onBack, actions = {
        if (selected.isNotEmpty()) {
            IconButton(onClick = { act("restore", selected.toList()) }) { Icon(Icons.Default.Restore, stringResource(R.string.trash_restore)) }
            IconButton(onClick = { confirm = "empty" to selected.toList() }) { Icon(Icons.Default.DeleteForever, stringResource(R.string.trash_delete_forever)) }
        } else if (!docs.isNullOrEmpty()) TextButton(onClick = { confirm = "empty" to null }) { Text(stringResource(R.string.trash_empty_action)) }
    }) { mod ->
        PullToRefreshBox(loading, { scope.launch { load() } }, mod) {
            val list = docs
            if (list != null && list.isEmpty()) Box(Modifier.fillMaxSize()) { Text(stringResource(R.string.trash_empty), Modifier.align(Alignment.Center)) }
            LazyColumn(Modifier.fillMaxSize()) {
                items(list.orEmpty(), key = { it.id }) { d ->
                    val on = d.id in selected
                    ListItem(
                        leadingContent = { Checkbox(on, { if (on) selected.remove(d.id) else selected.add(d.id) }) },
                        headlineContent = { Text(d.title) },
                        trailingContent = {
                            Row {
                                IconButton(onClick = { act("restore", listOf(d.id)) }) { Icon(Icons.Default.Restore, stringResource(R.string.trash_restore)) }
                                IconButton(onClick = { confirm = "empty" to listOf(d.id) }) { Icon(Icons.Default.DeleteForever, stringResource(R.string.trash_delete_forever)) }
                            }
                        },
                        modifier = Modifier.clickable { if (on) selected.remove(d.id) else selected.add(d.id) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
    confirm?.let { (action, ids) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (ids == null) stringResource(R.string.trash_empty_title) else androidx.compose.ui.res.pluralStringResource(R.plurals.trash_delete_n, ids.size, ids.size)) },
            text = { Text(stringResource(R.string.trash_irreversible)) },
            confirmButton = { TextButton(onClick = { confirm = null; act(action, ids) }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

// ------------------------------------------------------------------ permissions matrix (spec 01 §8.5)

@Composable
fun PermissionsScreen(session: ServerSession, onBack: () -> Unit) {
    val lookup by remember(session) { session.lookup() }.collectAsStateWithLifecycle(Lookup())
    SimpleScaffold(stringResource(R.string.settings_permissions), onBack) { mod ->
        LazyColumn(mod) {
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(stringResource(R.string.perm_resource), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    listOf(stringResource(R.string.perm_view), stringResource(R.string.action_create), stringResource(R.string.perm_change), stringResource(R.string.action_delete)).forEach { Text(it, Modifier.width(56.dp), style = MaterialTheme.typography.labelSmall) }
                }
            }
            if (lookup.ui == null) item { Text(stringResource(R.string.perm_not_loaded), Modifier.padding(16.dp)) }
            items(PermissionResource.entries) { r ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(r.wire, Modifier.weight(1f))
                    PermissionOp.entries.forEach { op ->
                        Box(Modifier.width(56.dp)) {
                            if (lookup.permissions.test(op, r)) Icon(Icons.Default.Check, stringResource(R.string.cfq_yes), tint = MaterialTheme.colorScheme.primary)
                            else Icon(Icons.Default.Close, stringResource(R.string.cfq_no), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

// ------------------------------------------------------------------ mTLS identities (spec 01 §8.6)

@Composable
fun IdentitiesScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.container
    var names by remember { mutableStateOf(c.identities.names()) }
    var pending by remember { mutableStateOf<Uri?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pending = it }
    SimpleScaffold(stringResource(R.string.identities_title), onBack, actions = { IconButton(onClick = { pick.launch(arrayOf("application/x-pkcs12", "*/*")) }) { Icon(Icons.Default.Add, stringResource(R.string.action_import)) } }) { mod ->
        LazyColumn(mod) {
            item {
                Text(stringResource(R.string.identities_hint),
                    Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            }
            items(names) { n ->
                ListItem(headlineContent = { Text(n) }, trailingContent = {
                    IconButton(onClick = { c.identities.delete(n); names = c.identities.names() }) { Icon(Icons.Default.Delete, stringResource(R.string.action_delete)) }
                })
                HorizontalDivider()
            }
        }
    }
    pending?.let { uri ->
        ImportIdentityDialog(uri, onDismiss = { pending = null }) { names = c.identities.names(); pending = null }
    }
}

/** Asks for name + password and imports the picked PKCS#12 file; calls [onImported] with the stored name. */
@Composable
fun ImportIdentityDialog(uri: Uri, onDismiss: () -> Unit, onImported: (String) -> Unit) {
    val ctx = LocalContext.current
    var name by remember(uri) { mutableStateOf(uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "certificate") }
    var pw by remember(uri) { mutableStateOf("") }
    var err by remember(uri) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.identities_import_title)) },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.field_name)) }, singleLine = true)
                OutlinedTextField(pw, { pw = it }, label = { Text(stringResource(R.string.login_password)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                try {
                    val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    ctx.container.identities.import(name.trim(), bytes, pw)
                    onImported(name.trim())
                } catch (e: Exception) { err = str(R.string.identities_import_failed, e.message ?: "") }
            }) { Text(stringResource(R.string.action_import)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

// ------------------------------------------------------------------ filter bar config (spec 01 §3.4)

private fun FilterChip.label() = when (this) {
    FilterChip.TAGS -> str(R.string.kind_tags); FilterChip.CORRESPONDENT -> str(R.string.field_correspondent); FilterChip.DOCUMENT_TYPE -> str(R.string.field_document_type)
    FilterChip.STORAGE_PATH -> str(R.string.field_storage_path); FilterChip.OWNER -> str(R.string.field_owner); FilterChip.ASN -> "ASN"; FilterChip.DATE -> str(R.string.field_date)
    FilterChip.CUSTOM_FIELDS -> str(R.string.kind_custom_fields); FilterChip.DUPLICATES -> str(R.string.filter_duplicates); FilterChip.SORT -> str(R.string.field_sorting)
}

@Composable
fun FilterBarConfigScreen(onBack: () -> Unit) {
    val c = LocalContext.current.container
    val prefs by c.settings.prefs.collectAsStateWithLifecycle()
    val visible = prefs.filterChips
    val all = visible + FilterChip.entries.filterNot { it in visible }
    SimpleScaffold(stringResource(R.string.filterbar_title), onBack, actions = { TextButton(onClick = { c.settings.update { it.copy(filterChips = FilterChip.entries) } }) { Text(stringResource(R.string.filterbar_default)) } }) { mod ->
        LazyColumn(mod) {
            itemsIndexed(all) { i, chip ->
                val on = chip in visible
                ListItem(
                    leadingContent = { Icon(if (on) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank, null) },
                    headlineContent = { Text(chip.label()) },
                    trailingContent = {
                        if (on) Row {
                            IconButton(enabled = i > 0, onClick = { c.settings.update { p -> p.copy(filterChips = p.filterChips.toMutableList().also { it.add(i - 1, it.removeAt(i)) }) } }) { Icon(Icons.Default.ArrowUpward, stringResource(R.string.action_move_up)) }
                            IconButton(enabled = i < visible.lastIndex, onClick = { c.settings.update { p -> p.copy(filterChips = p.filterChips.toMutableList().also { it.add(i + 1, it.removeAt(i)) }) } }) { Icon(Icons.Default.ArrowDownward, stringResource(R.string.action_move_down)) }
                        }
                    },
                    modifier = Modifier.clickable { c.settings.update { p -> p.copy(filterChips = if (on) p.filterChips - chip else p.filterChips + chip) } },
                )
            }
        }
    }
}

// ------------------------------------------------------------------ storage (spec 01 §8.2 subset)

@Composable
fun StorageScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.container
    val scope = rememberCoroutineScope()
    var tick by remember { mutableStateOf(0) }
    fun size(f: File): Long = if (f.isDirectory) f.listFiles()?.sumOf(::size) ?: 0 else f.length()
    val stats by produceState(Triple(0L, 0L, 0L), tick) {
        value = withContext(Dispatchers.IO) {
            Triple(ctx.getDatabasePath("paper-droid.sqlite").length(), size(c.contentRoot), size(File(ctx.cacheDir, "thumbs")))
        }
    }
    SimpleScaffold(stringResource(R.string.settings_storage), onBack) { mod ->
        Column(mod) {
            ListItem(overlineContent = { Text(stringResource(R.string.storage_database)) }, headlineContent = { Text(bytes(stats.first)) })
            ListItem(overlineContent = { Text(stringResource(R.string.storage_documents)) }, headlineContent = { Text(bytes(stats.second)) })
            ListItem(overlineContent = { Text(stringResource(R.string.storage_thumbnails)) }, headlineContent = { Text(bytes(stats.third)) })
            Button(onClick = {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        c.contentRoot.deleteRecursively()
                        File(ctx.cacheDir, "thumbs").deleteRecursively()
                        // cache only — server connections stay untouched
                        c.db.cache().apply { clearAllOrder(); clearAllMeta(); clearAllDocuments(); clearAllFiles(); clearAllSyncState() }
                    }
                    tick++
                    c.messages.show(str(R.string.storage_cleared))
                }
            }, modifier = Modifier.padding(16.dp)) { Text(stringResource(R.string.storage_clear)) }
        }
    }
}

