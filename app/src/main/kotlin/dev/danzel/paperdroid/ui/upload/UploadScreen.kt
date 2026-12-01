package dev.danzel.paperdroid.ui.upload

import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.danzel.paperdroid.container
import dev.danzel.paperdroid.data.Connection
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.model.Owner
import dev.danzel.paperdroid.model.Permissions
import dev.danzel.paperdroid.ui.common.PickKind
import dev.danzel.paperdroid.ui.common.TagChip
import dev.danzel.paperdroid.ui.common.bytes
import dev.danzel.paperdroid.ui.common.display
import dev.danzel.paperdroid.ui.common.quickCreate
import dev.danzel.paperdroid.ui.common.quickCreateTag
import dev.danzel.paperdroid.ui.detail.searchDocuments
import dev.danzel.paperdroid.ui.edit.AsnEditor
import dev.danzel.paperdroid.ui.edit.CustomFieldsEditor
import dev.danzel.paperdroid.ui.edit.DateEditor
import dev.danzel.paperdroid.ui.edit.EditSheet
import dev.danzel.paperdroid.ui.edit.ElementPicker
import dev.danzel.paperdroid.ui.edit.PermissionsEditor
import dev.danzel.paperdroid.ui.edit.TagsEditor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class UField { CORRESPONDENT, DOCUMENT_TYPE, STORAGE_PATH, TAGS, CREATED, ASN, CUSTOM_FIELDS, OWNER, PERMISSIONS }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun UploadScreen(
    session: ServerSession,
    items: List<UploadItem>,
    servers: List<Connection> = emptyList(),
    onSelectServer: (String) -> Unit = {},
    onReauth: (String) -> Unit = {},
    onDone: () -> Unit,
) {
    val c = LocalContext.current.container
    val vm: UploadViewModel = viewModel(key = "upload-${session.id}-${items.hashCode()}") { UploadViewModel(c, session, items) }
    val conn = servers.firstOrNull { it.id == session.id } ?: session.connection
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<UField?>(null) }
    LaunchedEffect(vm.finished) { if (vm.finished) onDone() }
    val item = vm.current ?: return
    val f = vm.form

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (items.size > 1) stringResource(R.string.upload_title_n, vm.index + 1, items.size) else stringResource(R.string.upload_title)) },
            navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.Default.Close, stringResource(R.string.action_cancel)) } },
            actions = { if (items.size > 1) TextButton(onClick = vm::skip, enabled = !vm.busy) { Text(stringResource(R.string.action_skip)) } },
        )
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 96.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Preview(item)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(item.name, style = MaterialTheme.typography.titleSmall)
                        Text("${item.mime} · ${bytes(item.size)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (servers.size > 1) ServerSelector(servers, conn, onSelectServer)
                if (conn.needsAuth) ListItem(
                    headlineContent = { Text(stringResource(R.string.docs_login_expired)) },
                    supportingContent = { Text(stringResource(R.string.upload_reauth_hint, conn.displayName)) },
                    trailingContent = { TextButton(onClick = { onReauth(conn.id) }) { Text(stringResource(R.string.docs_sign_in_again)) } },
                    colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp)),
                )
                OutlinedTextField(
                    f.title, { vm.form = f.copy(title = it) }, label = { Text(stringResource(R.string.upload_title_optional)) },
                    placeholder = { Text(stringResource(R.string.upload_title_hint)) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.upload_filename_title), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(vm.useFileName, vm::toggleUseFileName)
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                @Composable fun row(label: String, value: String?, field: UField) =
                    ListItem(overlineContent = { Text(label) }, headlineContent = { Text(value ?: "–") }, modifier = Modifier.clickable { editing = field })
                row(stringResource(R.string.field_correspondent), f.correspondent?.let { lookup.correspondentMap[it]?.name }, UField.CORRESPONDENT)
                row(stringResource(R.string.field_document_type), f.documentType?.let { lookup.documentTypeMap[it]?.name }, UField.DOCUMENT_TYPE)
                row(stringResource(R.string.field_storage_path), f.storagePath?.let { lookup.storagePathMap[it]?.name }, UField.STORAGE_PATH)
                ListItem(
                    overlineContent = { Text(stringResource(R.string.kind_tags)) },
                    headlineContent = {
                        val tags = f.tags.mapNotNull { lookup.tagMap[it] }
                        if (tags.isEmpty()) Text("–") else FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { tags.forEach { TagChip(it) } }
                    },
                    modifier = Modifier.clickable { editing = UField.TAGS },
                )
                row(stringResource(R.string.field_created), f.created?.display(), UField.CREATED)
                row("ASN", f.asn?.toString(), UField.ASN)
                if (vm.features.customFieldsOnCreate && lookup.customFields.isNotEmpty())
                    row(stringResource(R.string.kind_custom_fields), f.customFields.takeIf { it.isNotEmpty() }?.joinToString { lookup.customFieldMap[it.field]?.name ?: "#${it.field}" }, UField.CUSTOM_FIELDS)
                row(stringResource(R.string.field_owner), when (val o = f.owner) { Owner.Unset -> stringResource(R.string.element_owner_default); Owner.None -> stringResource(R.string.element_owner_nobody); is Owner.User -> lookup.userName(o.id) }, UField.OWNER)
                vm.error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            }
            Button(onClick = vm::upload, enabled = !vm.busy && !conn.needsAuth, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp).height(52.dp)) {
                if (vm.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.upload_title))
            }
            AnimatedVisibility(vm.success, Modifier.align(Alignment.Center), enter = fadeIn(), exit = fadeOut()) {
                Column(
                    Modifier.clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Default.CheckCircle, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.upload_done), Modifier.padding(top = 8.dp))
                }
            }
        }
    }

    val close = { editing = null }
    when (editing) {
        UField.CORRESPONDENT -> EditSheet(stringResource(R.string.field_correspondent), close, null) {
            ElementPicker(lookup.correspondents.map { it.id to it.name }, f.correspondent, emptyList(), { vm.form = vm.form.copy(correspondent = it); close() },
                { runCatching { session.quickCreate(PickKind.CORRESPONDENT, it) }.getOrNull() })
        }
        UField.DOCUMENT_TYPE -> EditSheet(stringResource(R.string.field_document_type), close, null) {
            ElementPicker(lookup.documentTypes.map { it.id to it.name }, f.documentType, emptyList(), { vm.form = vm.form.copy(documentType = it); close() },
                { runCatching { session.quickCreate(PickKind.DOCUMENT_TYPE, it) }.getOrNull() })
        }
        UField.STORAGE_PATH -> EditSheet(stringResource(R.string.field_storage_path), close, null) {
            ElementPicker(lookup.storagePaths.map { it.id to it.name }, f.storagePath, emptyList(), { vm.form = vm.form.copy(storagePath = it); close() },
                { runCatching { session.quickCreate(PickKind.STORAGE_PATH, it) }.getOrNull() })
        }
        UField.TAGS -> EditSheet(stringResource(R.string.kind_tags), close, null) {
            TagsEditor(lookup, vm.form.tags, emptyList(), { vm.form = vm.form.copy(tags = it) }, { runCatching { session.quickCreateTag(it) }.getOrNull() })
        }
        UField.CREATED -> EditSheet(stringResource(R.string.field_created), close, null) { DateEditor(vm.form.created, emptyList()) { vm.form = vm.form.copy(created = it) } }
        UField.ASN -> EditSheet("ASN", close, null) {
            AsnEditor(vm.form.asn, { vm.form = vm.form.copy(asn = it) }, vm::nextAsn, { n -> runCatching { session.documentByAsn(n) }.getOrNull()?.let { it.id to it.title } })
        }
        UField.CUSTOM_FIELDS -> EditSheet(stringResource(R.string.kind_custom_fields), close, null) {
            CustomFieldsEditor(lookup, vm.form.customFields, { vm.form = vm.form.copy(customFields = it) }, session::searchDocuments, null)
        }
        UField.OWNER -> EditSheet(stringResource(R.string.field_owner), close, null) {
            ElementPicker(lookup.users.map { it.id to it.username }, (vm.form.owner as? Owner.User)?.id, emptyList(),
                { vm.form = vm.form.copy(owner = Owner.of(it)); close() }, null, noneLabel = stringResource(R.string.element_owner_nobody))
        }
        UField.PERMISSIONS -> EditSheet(stringResource(R.string.settings_permissions), close, null) {
            PermissionsEditor(lookup, vm.form.permissions ?: Permissions()) { vm.form = vm.form.copy(permissions = it) }
        }
        null -> Unit
    }
}

@Composable
private fun Preview(item: UploadItem) {
    val ctx = LocalContext.current
    val mod = Modifier.size(72.dp, 96.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
    when {
        item.mime.startsWith("image/") -> AsyncImage(item.uri, null, mod, contentScale = ContentScale.Crop)
        item.mime == "application/pdf" -> {
            val bmp by produceState<Bitmap?>(null, item.uri) {
                value = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.openFileDescriptor(item.uri, "r")!!.use { pfd ->
                            PdfRenderer(pfd).use { r ->
                                r.openPage(0).use { p ->
                                    Bitmap.createBitmap(300, (300f * p.height / p.width).toInt(), Bitmap.Config.ARGB_8888).also {
                                        it.eraseColor(android.graphics.Color.WHITE); p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    }
                                }
                            }
                        }
                    }.getOrNull()
                }
            }
            bmp?.let { Image(it.asImageBitmap(), null, mod, contentScale = ContentScale.Crop) } ?: Box(mod)
        }
        else -> Box(mod, contentAlignment = Alignment.Center) { Icon(Icons.Default.Description, null) }
    }
}

@Composable
private fun ServerSelector(servers: List<Connection>, current: Connection, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = 16.dp)) {
        ListItem(
            overlineContent = { Text(stringResource(R.string.settings_server)) },
            headlineContent = { Text(current.displayName) },
            supportingContent = { Text(current.label) },
            modifier = Modifier.clickable { open = true },
        )
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            servers.forEach { s ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Column { Text(s.displayName); Text(s.label, style = MaterialTheme.typography.bodySmall) } },
                    onClick = { open = false; if (s.id != current.id) onSelect(s.id) },
                )
            }
        }
    }
}
