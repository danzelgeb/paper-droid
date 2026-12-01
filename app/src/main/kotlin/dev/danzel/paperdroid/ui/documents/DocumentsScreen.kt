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
import dev.danzel.paperdroid.container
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

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp && nav.detailPane != null
        val open: (Int) -> Unit = { id -> if (wide) selected = id else nav.openDocument(id) }

        Row(Modifier.fillMaxSize()) {
            Scaffold(
                modifier = if (wide) Modifier.width(420.dp) else Modifier.fillMaxSize(),
                topBar = {
                    TopAppBar(
                        title = { ViewTitle(vm, lookup, filter.savedView) },
                        actions = {
                            nav.toolbarActions(session)
                            ServerMenu(session, nav)
                        },
                    )
                },
            ) { pad ->
                Column(Modifier.padding(pad).fillMaxSize()) {
                    SearchBar(search, filter.searchMode, load.refreshing, vm::setSearch) { m -> vm.updateFilter { it.copy(searchMode = m) } }
                    val openChip by vm.openChip.collectAsStateWithLifecycle()
                    FilterBar(filter, lookup, session.client.features, prefs.filterChips, vm::setFilter, vm::resetFilter, openChip) { vm.openChip.value = it }
                    if (vm.isViewModified(filter, lookup)) ModifiedViewBanner(
                        canSave = vm.activeView?.let { vm.canChangeView(it, lookup) } == true,
                        onSave = vm::saveView, onSaveAs = { saveAsOpen = true }, onDiscard = vm::discardViewChanges,
                    )
                    if (conn.needsAuth) Banner("Anmeldung abgelaufen", "Neu anmelden") { nav.reauth(conn.id) }
                    else if (!net.online) Banner("Offline – zeige zwischengespeicherte Daten", null) {}
                    else load.error?.let { e ->
                        if (e is RequestError.Transport) Banner("Server nicht erreichbar: ${describe(e)}", "Erneut") { vm.refresh() }
                    }
                    PullToRefreshBox(isRefreshing = load.refreshing && snap?.items?.isNotEmpty() == true, onRefresh = { vm.refresh(force = true) }, modifier = Modifier.weight(1f)) {
                        DocumentList(vm, session, lookup, selected, open, onDelete = { d -> if (prefs.confirmDelete) confirmDelete = d else vm.delete(d) })
                    }
                }
            }
            if (wide) {
                VerticalDivider()
                Box(Modifier.weight(1f).fillMaxSize()) {
                    val id = selected
                    if (id == null) Text("Kein Dokument ausgewählt", Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else nav.detailPane!!(id) { selected = null }
                }
            }
        }
    }

    confirmDelete?.let { d ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Dokument löschen?") },
            text = { Text("„${d.title}“ wird in den Papierkorb verschoben.") },
            confirmButton = { TextButton(onClick = { vm.delete(d); confirmDelete = null }) { Text("Löschen", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Abbrechen") } },
        )
    }
    if (saveAsOpen) SaveViewDialog(vm.activeView?.name ?: "", onDismiss = { saveAsOpen = false }) { name, sidebar, dashboard ->
        vm.saveAsView(name, sidebar, dashboard); saveAsOpen = false
    }
}

@Composable
private fun ViewTitle(vm: DocumentListViewModel, lookup: Lookup, current: Int?) {
    var open by remember { mutableStateOf(false) }
    val visibleIds = lookup.ui?.sidebarViewIds
    val views = lookup.savedViews.filter { v -> visibleIds?.contains(v.id) ?: (v.showInSidebar ?: true) || v.id == current }
    val others = lookup.savedViews - views.toSet()
    Box {
        Row(Modifier.clickable { open = true }, verticalAlignment = Alignment.CenterVertically) {
            Text(lookup.savedViews.firstOrNull { it.id == current }?.name ?: "Alle Dokumente", maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Default.ArrowDropDown, "Ansicht wählen")
        }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("Alle Dokumente") }, { vm.selectView(null); open = false }, trailingIcon = { if (current == null) Icon(Icons.Default.Check, null) })
            if (views.isNotEmpty()) HorizontalDivider()
            views.forEach { v ->
                DropdownMenuItem({ Text(v.name) }, { vm.selectView(v); open = false }, trailingIcon = { if (current == v.id) Icon(Icons.Default.Check, null) })
            }
            if (others.isNotEmpty()) {
                HorizontalDivider()
                others.forEach { v -> DropdownMenuItem({ Text(v.name, color = MaterialTheme.colorScheme.onSurfaceVariant) }, { vm.selectView(v); open = false }) }
            }
        }
    }
}

@Composable
private fun ServerMenu(session: ServerSession, nav: DocumentsNav) {
    val c = LocalContext.current.container
    val connections by c.connections.connections.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, "Menü") }
        DropdownMenu(open, { open = false }) {
            connections.orEmpty().forEach { conn ->
                DropdownMenuItem(
                    text = { Column { Text(conn.displayName); Text(conn.label, style = MaterialTheme.typography.bodySmall) } },
                    leadingIcon = { Icon(Icons.Default.Dns, null) },
                    trailingIcon = { if (conn.id == session.id) Icon(Icons.Default.Check, null) },
                    onClick = { c.connections.setActive(conn.id); open = false },
                )
            }
            DropdownMenuItem({ Text("Server hinzufügen") }, { open = false; nav.addServer() })
            HorizontalDivider()
            DropdownMenuItem({ Text("Einstellungen") }, { open = false; nav.openSettings() }, leadingIcon = { Icon(Icons.Default.Settings, null) })
            DropdownMenuItem({ Text("Abmelden") }, { open = false; confirmLogout = true })
        }
    }
    if (confirmLogout) AlertDialog(
        onDismissRequest = { confirmLogout = false },
        title = { Text("Von ${session.connection.displayName} abmelden?") },
        text = { Text("Token, zwischengespeicherte Daten und Dateien dieses Servers werden gelöscht.") },
        confirmButton = { TextButton(onClick = { confirmLogout = false; scope.launch { c.connections.remove(session.id); c.sessions.drop(session.id) } }) { Text("Abmelden") } },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Abbrechen") } },
    )
}

@Composable
private fun SearchBar(text: String, mode: SearchMode, loading: Boolean, onText: (String) -> Unit, onMode: (SearchMode) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    TextField(
        value = text, onValueChange = onText, singleLine = true,
        placeholder = {
            Text(when (mode) { SearchMode.TITLE -> "Titel durchsuchen"; SearchMode.TITLE_CONTENT -> "Titel & Inhalt durchsuchen"; SearchMode.CONTENT -> "Inhalt durchsuchen"; SearchMode.ADVANCED -> "Erweiterte Suche" })
        },
        leadingIcon = { if (loading && text.isNotEmpty()) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Search, null) },
        trailingIcon = {
            Row {
                if (text.isNotEmpty()) IconButton(onClick = { onText("") }) { Icon(Icons.Default.Clear, "Leeren") }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.Tune, "Suchmodus") }
                    DropdownMenu(menu, { menu = false }) {
                        val modes = listOf(SearchMode.TITLE to "Titel", SearchMode.TITLE_CONTENT to "Titel & Inhalt", SearchMode.ADVANCED to "Erweitert (Volltext-Syntax)") +
                            (if (mode == SearchMode.CONTENT) listOf(SearchMode.CONTENT to "Nur Inhalt") else emptyList())
                        modes.forEach { (m, l) -> DropdownMenuItem({ Text(l) }, { onMode(m); menu = false }, trailingIcon = { if (m == mode) Icon(Icons.Default.Check, null) }) }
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
        Text("Ansicht geändert", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onDiscard) { Text("Verwerfen") }
        if (canSave) TextButton(onClick = onSave) { Text("Speichern") }
        TextButton(onClick = onSaveAs) { Text("Neu …") }
    }
}

@Composable
private fun SaveViewDialog(initial: String, onDismiss: () -> Unit, onSave: (String, Boolean, Boolean) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    var sidebar by remember { mutableStateOf(true) }
    var dashboard by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Als neue Ansicht speichern") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(sidebar, { sidebar = it }); Text("In Seitenleiste zeigen") }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(dashboard, { dashboard = it }); Text("Auf Dashboard zeigen") }
            }
        },
        confirmButton = { Button(onClick = { onSave(name.trim(), sidebar, dashboard) }, enabled = name.isNotBlank()) { Text("Speichern") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentList(
    vm: DocumentListViewModel, session: ServerSession, lookup: Lookup, selected: Int?,
    open: (Int) -> Unit, onDelete: (Document) -> Unit,
) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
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
        s == null || (items.isEmpty() && total == null && load.refreshing) -> Box(Modifier.fillMaxSize()) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
        items.isEmpty() && load.error != null -> Empty(
            if (load.error is RequestError.Forbidden) "Keine Berechtigung, Dokumente anzuzeigen" else "Liste konnte nicht geladen werden\n${describe(load.error!!)}",
            "Erneut versuchen",
        ) { vm.refresh() }
        items.isEmpty() && total == 0 -> Empty("Keine Dokumente", null) {}
        else -> LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 80.dp)) {
            if (load.error != null && items.isNotEmpty()) item {
                Text("Teilweise geladen – ${describe(load.error!!)}", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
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
private fun Empty(text: String, action: String?, onAction: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action?.let { TextButton(onClick = onAction) { Text(it) } }
    }
}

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
                if (toStart) Icon(Icons.Default.Delete, "Löschen") else Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Inbox, null); Text("Inbox-Tags entfernen", Modifier.padding(start = 8.dp))
                }
            }
        },
    ) {
        Box {
            DocumentCell(d, lookup, session, isSelected, onClick = { open(d.id) }, onLongClick = { menu = true })
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Öffnen / Bearbeiten") }, { menu = false; open(d.id) }, leadingIcon = { Icon(Icons.Default.Edit, null) })
                if (hasInbox && canChange) DropdownMenuItem({ Text("Inbox-Tags entfernen") }, { menu = false; vm.removeInboxTags(d) }, leadingIcon = { Icon(Icons.Default.Inbox, null) })
                if (canDelete) DropdownMenuItem({ Text("Löschen", color = MaterialTheme.colorScheme.error) }, { menu = false; onDelete(d) }, leadingIcon = { Icon(Icons.Default.Delete, null) })
            }
        }
    }
}
