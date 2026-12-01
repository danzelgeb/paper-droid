package dev.danzel.paperdroid.ui.documents

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.container
import dev.danzel.paperdroid.helpUrl
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.describe
import dev.danzel.paperdroid.model.Document
import dev.danzel.paperdroid.model.ObjectPermissions
import dev.danzel.paperdroid.model.PermissionOp
import dev.danzel.paperdroid.model.PermissionResource
import dev.danzel.paperdroid.model.SearchMode
import dev.danzel.paperdroid.network.RequestError
import dev.danzel.paperdroid.ui.common.Lookup
import kotlinx.coroutines.launch

/** Callbacks into the navigation layer. */
data class DocumentsNav(
    val openDocument: (Int) -> Unit,
    val openSettings: () -> Unit,
    val addServer: () -> Unit,
    val reauth: (String) -> Unit,
    val openConnections: () -> Unit = {},
    val toolbarActions: @Composable (ServerSession) -> Unit = {},
    val detailPane: (@Composable (id: Int, onClose: () -> Unit) -> Unit)? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentsScreen(session: ServerSession, nav: DocumentsNav) {
    val ctx = LocalContext.current
    val c = ctx.container
    val vm: DocumentListViewModel = viewModel(key = "docs-${session.id}-${System.identityHashCode(session)}") { DocumentListViewModel(c, session) }
    val filter by vm.filter.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val load by vm.load.collectAsStateWithLifecycle()
    val prefs by c.settings.prefs.collectAsStateWithLifecycle()
    val net by vm.network.collectAsStateWithLifecycle()
    val connections by c.connections.connections.collectAsStateWithLifecycle()
    val conn = connections?.firstOrNull { it.id == session.id } ?: session.connection

    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    var confirmDelete by remember { mutableStateOf<Document?>(null) }
    var saveAsOpen by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    val keptOnly by vm.keptOnly.collectAsStateWithLifecycle()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp && nav.detailPane != null
        val open: (Int) -> Unit = { id -> if (wide) selected = id else nav.openDocument(id) }

        Row(Modifier.fillMaxSize()) {
            Scaffold(
                modifier = if (wide) Modifier.width(420.dp) else Modifier.fillMaxSize(),
                topBar = {
                    TopAppBar(
                        title = { ViewTitle(vm, lookup, filter.savedView, keptOnly) },
                        actions = {
                            nav.toolbarActions(session)
                            ServerMenu(session, nav) { confirmLogout = true }
                        },
                    )
                },
            ) { pad ->
                Column(Modifier.padding(pad).fillMaxSize()) {
                    if (!keptOnly) {
                        SearchBar(search, filter.searchMode, load.refreshing, vm::setSearch) { m -> vm.updateFilter { it.copy(searchMode = m) } }
                        val openChip by vm.openChip.collectAsStateWithLifecycle()
                        FilterBar(filter, lookup, session.client.features, prefs.filterChips, vm::setFilter, vm::resetFilter, openChip) { vm.openChip.value = it }
                    }
                    if (!keptOnly && vm.isViewModified(filter, lookup)) ModifiedViewBanner(
                        canSave = vm.activeView?.let { vm.canChangeView(it, lookup) } == true,
                        onSave = vm::saveView, onSaveAs = { saveAsOpen = true }, onDiscard = vm::discardViewChanges,
                    )
                    if (conn.needsAuth) Banner(stringResource(R.string.docs_login_expired), stringResource(R.string.docs_sign_in_again)) { nav.reauth(conn.id) }
                    else if (!net.online) Banner(stringResource(R.string.docs_offline_cached), null) {}
                    else load.error?.let { e ->
                        if (e is RequestError.Transport) Banner(stringResource(R.string.docs_server_unreachable, describe(e)), stringResource(R.string.action_retry)) { vm.refresh() }
                    }
                    PullToRefreshBox(isRefreshing = load.refreshing && snap?.items?.isNotEmpty() == true, onRefresh = { vm.refresh(force = true) }, modifier = Modifier.weight(1f)) {
                        DocumentList(
                            vm, session, lookup, selected, open, onDelete = { d -> if (prefs.confirmDelete) confirmDelete = d else vm.delete(d) },
                            onSwitchServer = nav.openConnections, onLogout = { confirmLogout = true },
                        )
                    }
                }
            }
            if (wide) {
                VerticalDivider()
                Box(Modifier.weight(1f).fillMaxSize()) {
                    val id = selected
                    if (id == null) Text(stringResource(R.string.docs_none_selected), Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else nav.detailPane!!(id) { selected = null }
                }
            }
        }
    }

    confirmDelete?.let { d ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.docs_delete_title)) },
            text = { Text(stringResource(R.string.docs_delete_text, d.title)) },
            confirmButton = { TextButton(onClick = { vm.delete(d); confirmDelete = null }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if (saveAsOpen) SaveViewDialog(vm.activeView?.name ?: "", onDismiss = { saveAsOpen = false }) { name, sidebar, dashboard ->
        vm.saveAsView(name, sidebar, dashboard); saveAsOpen = false
    }
    if (confirmLogout) LogoutDialog(session) { confirmLogout = false }
}

@Composable
private fun ViewTitle(vm: DocumentListViewModel, lookup: Lookup, current: Int?, keptOnly: Boolean) {
    var open by remember { mutableStateOf(false) }
    val visibleIds = lookup.ui?.sidebarViewIds
    val views = lookup.savedViews.filter { v -> visibleIds?.contains(v.id) ?: (v.showInSidebar ?: true) || v.id == current }
    val others = lookup.savedViews - views.toSet()
    Box {
        Row(Modifier.clickable { open = true }, verticalAlignment = Alignment.CenterVertically) {
            val title = if (keptOnly) stringResource(R.string.docs_kept_offline) else lookup.savedViews.firstOrNull { it.id == current }?.name ?: stringResource(R.string.docs_all)
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Default.ArrowDropDown, stringResource(R.string.docs_choose_view))
        }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.docs_all)) }, { vm.selectView(null); open = false }, trailingIcon = { if (current == null && !keptOnly) Icon(Icons.Default.Check, null) })
            DropdownMenuItem(
                { Text(stringResource(R.string.docs_kept_offline)) }, { vm.showKept(true); open = false },
                leadingIcon = { Icon(Icons.Default.CloudDownload, null) }, trailingIcon = { if (keptOnly) Icon(Icons.Default.Check, null) },
            )
            if (views.isNotEmpty()) HorizontalDivider()
            views.forEach { v ->
                DropdownMenuItem({ Text(v.name) }, { vm.selectView(v); open = false }, trailingIcon = { if (current == v.id && !keptOnly) Icon(Icons.Default.Check, null) })
            }
            if (others.isNotEmpty()) {
                HorizontalDivider()
                others.forEach { v -> DropdownMenuItem({ Text(v.name, color = MaterialTheme.colorScheme.onSurfaceVariant) }, { vm.selectView(v); open = false }) }
            }
        }
    }
}

@Composable
private fun ServerMenu(session: ServerSession, nav: DocumentsNav, onLogout: () -> Unit) {
    val c = LocalContext.current.container
    val connections by c.connections.connections.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.action_menu)) }
        DropdownMenu(open, { open = false }) {
            connections.orEmpty().forEach { conn ->
                DropdownMenuItem(
                    text = { Column { Text(conn.displayName); Text(conn.label, style = MaterialTheme.typography.bodySmall) } },
                    leadingIcon = { Icon(Icons.Default.Dns, null) },
                    trailingIcon = { if (conn.id == session.id) Icon(Icons.Default.Check, null) },
                    onClick = { c.connections.setActive(conn.id); open = false },
                )
            }
            DropdownMenuItem({ Text(stringResource(R.string.docs_add_server)) }, { open = false; nav.addServer() })
            HorizontalDivider()
            DropdownMenuItem({ Text(stringResource(R.string.settings_title)) }, { open = false; nav.openSettings() }, leadingIcon = { Icon(Icons.Default.Settings, null) })
            DropdownMenuItem({ Text(stringResource(R.string.docs_logout)) }, { open = false; onLogout() })
        }
    }
}

@Composable
private fun LogoutDialog(session: ServerSession, onDismiss: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.docs_logout_title, session.connection.displayName)) },
        text = { Text(stringResource(R.string.docs_logout_text)) },
        confirmButton = { TextButton(onClick = { onDismiss(); scope.launch { c.connections.remove(session.id); c.sessions.drop(session.id) } }) { Text(stringResource(R.string.docs_logout)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun SearchBar(text: String, mode: SearchMode, loading: Boolean, onText: (String) -> Unit, onMode: (SearchMode) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    TextField(
        value = text, onValueChange = onText, singleLine = true,
        placeholder = {
            Text(stringResource(when (mode) {
                SearchMode.TITLE -> R.string.search_hint_title; SearchMode.TITLE_CONTENT -> R.string.search_hint_title_content
                SearchMode.CONTENT -> R.string.search_hint_content; SearchMode.ADVANCED -> R.string.search_hint_advanced
            }))
        },
        leadingIcon = { if (loading && text.isNotEmpty()) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Search, null) },
        trailingIcon = {
            Row {
                if (text.isNotEmpty()) IconButton(onClick = { onText("") }) { Icon(Icons.Default.Clear, stringResource(R.string.action_clear)) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.Tune, stringResource(R.string.search_mode)) }
                    DropdownMenu(menu, { menu = false }) {
                        val modes = listOf(SearchMode.TITLE to R.string.search_mode_title, SearchMode.TITLE_CONTENT to R.string.search_mode_title_content, SearchMode.ADVANCED to R.string.search_mode_advanced_syntax) +
                            (if (mode == SearchMode.CONTENT) listOf(SearchMode.CONTENT to R.string.search_mode_content) else emptyList())
                        modes.forEach { (m, l) -> DropdownMenuItem({ Text(stringResource(l)) }, { onMode(m); menu = false }, trailingIcon = { if (m == mode) Icon(Icons.Default.Check, null) }) }
                    }
                }
            }
        },
        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

@Composable
private fun Banner(text: String, action: String?, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.CloudOff, null, Modifier.size(18.dp))
        Text(text, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
        action?.let { TextButton(onClick = onAction) { Text(it) } }
    }
}

@Composable
private fun ModifiedViewBanner(canSave: Boolean, onSave: () -> Unit, onSaveAs: () -> Unit, onDiscard: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.view_modified), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onDiscard) { Text(stringResource(R.string.action_discard)) }
        if (canSave) TextButton(onClick = onSave) { Text(stringResource(R.string.action_save)) }
        TextButton(onClick = onSaveAs) { Text(stringResource(R.string.view_save_new)) }
    }
}

@Composable
private fun SaveViewDialog(initial: String, onDismiss: () -> Unit, onSave: (String, Boolean, Boolean) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    var sidebar by remember { mutableStateOf(true) }
    var dashboard by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.view_save_as_title)) },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.field_name)) }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(sidebar, { sidebar = it }); Text(stringResource(R.string.view_show_in_sidebar)) }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(dashboard, { dashboard = it }); Text(stringResource(R.string.view_show_on_dashboard)) }
            }
        },
        confirmButton = { Button(onClick = { onSave(name.trim(), sidebar, dashboard) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentList(
    vm: DocumentListViewModel, session: ServerSession, lookup: Lookup, selected: Int?,
    open: (Int) -> Unit, onDelete: (Document) -> Unit, onSwitchServer: () -> Unit, onLogout: () -> Unit,
) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val keptOnly by vm.keptOnly.collectAsStateWithLifecycle()
    val load by vm.load.collectAsStateWithLifecycle()
    val state = rememberLazyListState()
    val s = snap
    val items = s?.items.orEmpty()
    val total = s?.total
    // placeholders up to the known total
    val rows = if (total != null && total > items.size) items + List(minOf(total - items.size, 50)) { null } else items

    val nearEnd by remember { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= rows.size - 20 } }
    val firstVisibleHole by remember(rows) {
        derivedStateOf { state.layoutInfo.visibleItemsInfo.any { it.index < rows.size && rows[it.index] == null } }
    }
    LaunchedEffect(nearEnd, firstVisibleHole, rows.size) { if ((nearEnd || firstVisibleHole) && total != null && s.items.size <= total) vm.loadMore() }

    when {
        s == null || (items.isEmpty() && total == null && load.refreshing) -> LoadingState(onSwitchServer, onLogout)
        items.isEmpty() && load.error != null -> Empty(
            if (load.error is RequestError.Forbidden) stringResource(R.string.docs_no_permission) else stringResource(R.string.docs_load_failed, describe(load.error!!)),
            stringResource(R.string.action_try_again), helpUrl(load.error!!),
        ) { vm.refresh() }
        items.isEmpty() && keptOnly -> Empty(stringResource(R.string.docs_kept_empty), null) {}
        items.isEmpty() && total == 0 -> Empty(stringResource(R.string.docs_empty), null) {}
        else -> LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 80.dp)) {
            if (load.error != null && items.isNotEmpty()) item {
                Text(stringResource(R.string.docs_partially_loaded, describe(load.error!!)), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            itemsIndexed(rows, key = { i, d -> d?.id ?: "p$i" }) { _, d ->
                if (d == null) PlaceholderCell() else SwipeCell(d, vm, session, lookup, d.id == selected, open, onDelete)
                HorizontalDivider(Modifier.padding(start = 92.dp))
            }
            if (load.loadingMore) item { Box(Modifier.fillMaxWidth().padding(16.dp)) { CircularProgressIndicator(Modifier.align(Alignment.Center)) } }
        }
    }
}

@Composable
private fun Empty(text: String, action: String?, helpUrl: String? = null, onAction: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action?.let { TextButton(onClick = onAction) { Text(it) } }
        helpUrl?.let { url ->
            TextButton(onClick = { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) } }) {
                Text(stringResource(R.string.action_help))
            }
        }
    }
}

/** Start-up loading; offers switching server / signing out if the server does not answer (spec 01 §1.4). */
@Composable
private fun LoadingState(onSwitchServer: () -> Unit, onLogout: () -> Unit) {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(LOADING_TIMEOUT_MS); slow = true }
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        if (slow) {
            Text(stringResource(R.string.docs_loading_slow), Modifier.padding(top = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onSwitchServer) { Text(stringResource(R.string.docs_switch_server)) }
                TextButton(onClick = onLogout) { Text(stringResource(R.string.docs_logout)) }
            }
        }
    }
}

private const val LOADING_TIMEOUT_MS = 8_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeCell(
    d: Document, vm: DocumentListViewModel, session: ServerSession, lookup: Lookup, isSelected: Boolean,
    open: (Int) -> Unit, onDelete: (Document) -> Unit,
) {
    val hasInbox = vm.hasInboxTags(d, lookup)
    val me = lookup.me
    val canChange = lookup.can(PermissionOp.CHANGE, PermissionResource.DOCUMENT) && (me == null || ObjectPermissions.canChange(me, d.owner, d.permissions, d.userCanChange))
    val canDelete = lookup.can(PermissionOp.DELETE, PermissionResource.DOCUMENT) && (me == null || ObjectPermissions.canDelete(me, d.owner))
    var menu by remember { mutableStateOf(false) }
    val kept by vm.keptIds.collectAsStateWithLifecycle()
    val files by vm.fileDocIds.collectAsStateWithLifecycle()
    val isKept = d.id in kept
    val state = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
        when (v) {
            SwipeToDismissBoxValue.StartToEnd -> { vm.removeInboxTags(d); false }
            SwipeToDismissBoxValue.EndToStart -> { onDelete(d); false }
            else -> false
        }
    })
    SwipeToDismissBox(
        state,
        enableDismissFromStartToEnd = hasInbox && canChange,
        enableDismissFromEndToStart = canDelete,
        backgroundContent = {
            val toStart = state.dismissDirection == SwipeToDismissBoxValue.EndToStart
            Box(
                Modifier.fillMaxSize().background(if (toStart) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 24.dp),
                contentAlignment = if (toStart) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                if (toStart) Icon(Icons.Default.Delete, stringResource(R.string.action_delete)) else Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Inbox, null); Text(stringResource(R.string.docs_remove_inbox), Modifier.padding(start = 8.dp))
                }
            }
        },
    ) {
        Box {
            DocumentCell(d, lookup, session, isSelected, onClick = { open(d.id) }, onLongClick = { menu = true },
                offline = when { isKept -> OfflineBadge.KEPT; d.id in files -> OfflineBadge.CACHED; else -> null })
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text(stringResource(R.string.docs_open_edit)) }, { menu = false; open(d.id) }, leadingIcon = { Icon(Icons.Default.Edit, null) })
                if (hasInbox && canChange) DropdownMenuItem({ Text(stringResource(R.string.docs_remove_inbox)) }, { menu = false; vm.removeInboxTags(d) }, leadingIcon = { Icon(Icons.Default.Inbox, null) })
                DropdownMenuItem(
                    { Text(stringResource(if (isKept) R.string.docs_unkeep_offline else R.string.docs_keep_offline)) },
                    { menu = false; vm.toggleKeep(d) },
                    leadingIcon = { Icon(if (isKept) Icons.Default.CloudDone else Icons.Default.CloudDownload, null) },
                )
                if (canDelete) DropdownMenuItem({ Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }, { menu = false; onDelete(d) }, leadingIcon = { Icon(Icons.Default.Delete, null) })
            }
        }
    }
}
