package dev.danzel.paperdroid.ui.settings

import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.str
import dev.danzel.paperdroid.plural
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.danzel.paperdroid.container
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.model.MatchingElement
import dev.danzel.paperdroid.model.ObjectPermissions
import dev.danzel.paperdroid.model.PermissionOp
import dev.danzel.paperdroid.model.PermissionResource
import dev.danzel.paperdroid.network.ElementKind
import dev.danzel.paperdroid.ui.common.Lookup
import dev.danzel.paperdroid.ui.common.SearchField
import dev.danzel.paperdroid.ui.common.lookup
import dev.danzel.paperdroid.ui.common.parseColor
import dev.danzel.paperdroid.ui.edit.tagTree
import kotlinx.coroutines.launch

fun ElementKind.title() = when (this) {
    ElementKind.TAG -> str(R.string.kind_tags); ElementKind.CORRESPONDENT -> str(R.string.kind_correspondents); ElementKind.DOCUMENT_TYPE -> str(R.string.kind_document_types)
    ElementKind.STORAGE_PATH -> str(R.string.kind_storage_paths); ElementKind.SAVED_VIEW -> str(R.string.kind_saved_views); ElementKind.CUSTOM_FIELD -> str(R.string.kind_custom_fields)
    ElementKind.USER -> str(R.string.kind_users); ElementKind.GROUP -> str(R.string.kind_groups)
}

fun ElementKind.permissionResource() = when (this) {
    ElementKind.TAG -> PermissionResource.TAG; ElementKind.CORRESPONDENT -> PermissionResource.CORRESPONDENT
    ElementKind.DOCUMENT_TYPE -> PermissionResource.DOCUMENT_TYPE; ElementKind.STORAGE_PATH -> PermissionResource.STORAGE_PATH
    ElementKind.SAVED_VIEW -> PermissionResource.SAVED_VIEW; ElementKind.CUSTOM_FIELD -> PermissionResource.CUSTOM_FIELD
    ElementKind.USER -> PermissionResource.USER; ElementKind.GROUP -> PermissionResource.GROUP
}

private data class Row(val id: Int, val name: String, val sub: String?, val depth: Int, val color: String?, val owner: Int?, val perms: dev.danzel.paperdroid.model.Permissions?, val canChange: Boolean?)

private fun rows(kind: ElementKind, l: Lookup): List<Row> {
    fun m(e: MatchingElement, depth: Int = 0, color: String? = null) =
        Row(e.id, e.name, e.documentCount?.let { plural(R.plurals.elements_doc_count, it) }, depth, color, e.owner, e.permissions, e.userCanChange)
    return when (kind) {
        ElementKind.TAG -> tagTree(l.tags).map { (t, d) -> m(t, d, t.color).copy(sub = listOfNotNull(t.documentCount?.let { plural(R.plurals.elements_doc_count, it) }, "Inbox".takeIf { t.isInboxTag }).joinToString(" · ").ifEmpty { null }) }
        ElementKind.CORRESPONDENT -> l.correspondents.map { m(it) }
        ElementKind.DOCUMENT_TYPE -> l.documentTypes.map { m(it) }
        ElementKind.STORAGE_PATH -> l.storagePaths.map { m(it).copy(sub = it.path) }
        ElementKind.SAVED_VIEW -> l.savedViews.map { Row(it.id, it.name, plural(R.plurals.elements_rule_count, it.filterRules.size), 0, null, it.owner, it.permissions, it.userCanChange) }
        ElementKind.CUSTOM_FIELD -> l.customFields.map { Row(it.id, it.name, it.dataTypeRaw + (it.documentCount?.let { n -> " · " + plural(R.plurals.elements_doc_count, n) } ?: ""), 0, null, null, null, false) }
        else -> emptyList()
    }
}

/** List + search + delete for one kind of master data (spec 01 §7). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ElementsScreen(session: ServerSession, kind: ElementKind, onBack: () -> Unit, onEdit: (Int?) -> Unit) {
    val c = LocalContext.current.container
    val lookup by remember(session) { session.lookup() }.collectAsStateWithLifecycle(Lookup())
    var query by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<Row?>(null) }
    val deleting = remember { mutableStateSetOf<Int>() }
    val scope = rememberCoroutineScope()
    val res = kind.permissionResource()
    val readOnly = kind == ElementKind.CUSTOM_FIELD
    val canAdd = !readOnly && lookup.can(PermissionOp.ADD, res)
    val canDeleteGlobal = !readOnly && lookup.can(PermissionOp.DELETE, res)
    val canChangeGlobal = !readOnly && lookup.can(PermissionOp.CHANGE, res)

    Scaffold(
        topBar = { TopAppBar(title = { Text(kind.title()) }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } }) },
        floatingActionButton = { if (canAdd) FloatingActionButton(onClick = { onEdit(null) }) { Icon(Icons.Default.Add, stringResource(R.string.action_create)) } },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            SearchField(query, { query = it })
            val list = rows(kind, lookup).filter { query.isBlank() || it.name.contains(query, true) }.let { r -> if (query.isBlank()) r else r.map { it.copy(depth = 0) } }
            if (list.isEmpty()) Text(stringResource(R.string.elements_empty), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn {
                items(list, key = { it.id }) { r ->
                    val me = lookup.me
                    val canChange = canChangeGlobal && (r.canChange ?: (me == null || ObjectPermissions.canChange(me, r.owner, r.perms)))
                    val canDelete = canDeleteGlobal && (me == null || ObjectPermissions.canDelete(me, r.owner))
                    ListItem(
                        headlineContent = { Text(r.name) },
                        supportingContent = r.sub?.let { { Text(it) } },
                        leadingContent = r.color?.let { col -> { Box(Modifier.size(20.dp).clip(CircleShape).background(parseColor(col))) } },
                        trailingContent = {
                            if (r.id in deleting) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else if (canDelete) IconButton(onClick = { confirm = r }) { Icon(Icons.Default.Delete, stringResource(R.string.action_delete)) }
                        },
                        modifier = Modifier.clickable(enabled = canChange) { onEdit(r.id) }.padding(start = (r.depth * 20).dp),
                    )
                    HorizontalDivider()
                }
            }
        }
    }
    confirm?.let { r ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.elements_delete_title, r.name)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    deleting += r.id
                    scope.launch {
                        // stays visible until the server confirms (spec 01 §7)
                        try { session.api.deleteElement(kind, r.id); session.uncacheElement(kind, r.id) }
                        catch (e: Exception) { c.messages.error(e, str(R.string.msg_delete_failed_short)) }
                        deleting -= r.id
                    }
                }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

