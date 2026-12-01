package dev.danzel.paperdroid.ui.settings

import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.str
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.danzel.paperdroid.container
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.describe
import dev.danzel.paperdroid.model.Correspondent
import dev.danzel.paperdroid.model.DocumentType
import dev.danzel.paperdroid.model.MatchingAlgorithm
import dev.danzel.paperdroid.model.Owner
import dev.danzel.paperdroid.model.Permissions
import dev.danzel.paperdroid.model.SavedView
import dev.danzel.paperdroid.model.SortField
import dev.danzel.paperdroid.model.StoragePath
import dev.danzel.paperdroid.model.Tag
import dev.danzel.paperdroid.network.Bodies
import dev.danzel.paperdroid.network.ElementKind
import dev.danzel.paperdroid.ui.common.Lookup
import dev.danzel.paperdroid.ui.common.lookup
import dev.danzel.paperdroid.ui.common.parseColor
import dev.danzel.paperdroid.ui.edit.PermissionsEditor
import dev.danzel.paperdroid.ui.filter.label
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val colors = listOf("#a6cee3", "#1f78b4", "#b2df8a", "#33a02c", "#fb9a99", "#e31a1c", "#fdbf6f", "#ff7f00", "#cab2d6", "#6a3d9a", "#ffff99", "#b15928", "#000000", "#ffffff")

private fun algoLabel(a: MatchingAlgorithm) = when (a) {
    MatchingAlgorithm.NONE -> str(R.string.match_none); MatchingAlgorithm.ANY -> str(R.string.match_any); MatchingAlgorithm.ALL -> str(R.string.match_all)
    MatchingAlgorithm.LITERAL -> str(R.string.match_literal); MatchingAlgorithm.REGEX -> str(R.string.match_regex); MatchingAlgorithm.FUZZY -> str(R.string.match_fuzzy); MatchingAlgorithm.AUTO -> str(R.string.match_auto)
}

/** Create/edit for tags, correspondents, document types, storage paths, saved views (spec 01 §7). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ElementEditScreen(session: ServerSession, kind: ElementKind, id: Int?, onDone: () -> Unit) {
    val c = LocalContext.current.container
    val lookup by remember(session) { session.lookup() }.collectAsStateWithLifecycle(Lookup())
    val scope = rememberCoroutineScope()
    val create = id == null

    // load existing once
    val existingTag = lookup.tagMap[id]; val existingC = lookup.correspondentMap[id]; val existingD = lookup.documentTypeMap[id]
    val existingS = lookup.storagePathMap[id]; val existingV = lookup.savedViews.firstOrNull { it.id == id }
    val base: Any? = when (kind) {
        ElementKind.TAG -> existingTag; ElementKind.CORRESPONDENT -> existingC; ElementKind.DOCUMENT_TYPE -> existingD
        ElementKind.STORAGE_PATH -> existingS; ElementKind.SAVED_VIEW -> existingV; else -> null
    }
    if (!create && base == null) { Box(Modifier.fillMaxWidth().padding(32.dp)) { CircularProgressIndicator() }; return }
    val m = base as? dev.danzel.paperdroid.model.MatchingElement

    var name by rememberSaveable { mutableStateOf(m?.name ?: existingV?.name ?: "") }
    var algo by rememberSaveable { mutableStateOf(m?.matchingAlgorithm ?: MatchingAlgorithm.AUTO.code) }
    var match by rememberSaveable { mutableStateOf(m?.match ?: "") }
    var insensitive by rememberSaveable { mutableStateOf(m?.isInsensitive ?: true) }
    var color by rememberSaveable { mutableStateOf(existingTag?.color ?: colors.random()) }
    var inbox by rememberSaveable { mutableStateOf(existingTag?.isInboxTag ?: false) }
    var parent by rememberSaveable { mutableStateOf(existingTag?.parent) }
    var path by rememberSaveable { mutableStateOf(existingS?.path ?: "") }
    var sidebar by rememberSaveable { mutableStateOf(existingV?.showInSidebar ?: true) }
    var dashboard by rememberSaveable { mutableStateOf(existingV?.showOnDashboard ?: false) }
    var sortField by rememberSaveable { mutableStateOf(existingV?.sortField ?: SortField.CREATED.raw) }
    var sortReverse by rememberSaveable { mutableStateOf(existingV?.sortReverse ?: true) }
    var owner by remember { mutableStateOf<Int?>(existingV?.owner ?: m?.owner) }
    var perms by remember { mutableStateOf<Permissions?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val showPerms = create || (kind == ElementKind.SAVED_VIEW && session.client.features.savedViewPermissions)

    fun save() = scope.launch {
        busy = true; error = null
        try {
            val ui = session.uiSettings.first()
            val ownerArg = if (create && owner == null) ui?.defaultOwner ?: Owner.Unset else Owner.of(owner)
            val permArg = perms ?: if (create) ui?.defaultPermissions else null
            when (kind) {
                ElementKind.TAG -> {
                    val t = (existingTag ?: Tag(0)).copy(name = name.trim(), color = color, isInboxTag = inbox, parent = parent, match = match, matchingAlgorithm = algo, isInsensitive = insensitive)
                    val r = if (create) session.api.createElement(kind, Bodies.tag(t, true, ownerArg, permArg), Tag.serializer())
                    else session.api.updateElement(kind, t.id, Bodies.tag(t, false), Tag.serializer())
                    session.cacheElement(kind, Tag.serializer(), r, r.id, r.name)
                }
                ElementKind.CORRESPONDENT -> {
                    val t = (existingC ?: Correspondent(0)).copy(name = name.trim(), match = match, matchingAlgorithm = algo, isInsensitive = insensitive)
                    val r = if (create) session.api.createElement(kind, Bodies.correspondent(t, true, ownerArg, permArg), Correspondent.serializer())
                    else session.api.updateElement(kind, t.id, Bodies.correspondent(t, false), Correspondent.serializer())
                    session.cacheElement(kind, Correspondent.serializer(), r, r.id, r.name)
                }
                ElementKind.DOCUMENT_TYPE -> {
                    val t = (existingD ?: DocumentType(0)).copy(name = name.trim(), match = match, matchingAlgorithm = algo, isInsensitive = insensitive)
                    val r = if (create) session.api.createElement(kind, Bodies.documentType(t, true, ownerArg, permArg), DocumentType.serializer())
                    else session.api.updateElement(kind, t.id, Bodies.documentType(t, false), DocumentType.serializer())
                    session.cacheElement(kind, DocumentType.serializer(), r, r.id, r.name)
                }
                ElementKind.STORAGE_PATH -> {
                    val t = (existingS ?: StoragePath(0)).copy(name = name.trim(), path = path, match = match, matchingAlgorithm = algo, isInsensitive = insensitive)
                    val r = if (create) session.api.createElement(kind, Bodies.storagePath(t, true, ownerArg, permArg), StoragePath.serializer())
                    else session.api.updateElement(kind, t.id, Bodies.storagePath(t, false), StoragePath.serializer())
                    session.cacheElement(kind, StoragePath.serializer(), r, r.id, r.name)
                }
                ElementKind.SAVED_VIEW -> {
                    val v = (existingV ?: SavedView(0)).copy(name = name.trim(), showInSidebar = sidebar, showOnDashboard = dashboard, sortField = sortField, sortReverse = sortReverse, owner = owner)
                    val r = if (create) session.api.createElement(kind, Bodies.savedView(v, true, ownerArg, permArg), SavedView.serializer())
                    else session.api.updateElement(kind, v.id, Bodies.savedView(v, false, perms = perms), SavedView.serializer())
                    session.cacheElement(kind, SavedView.serializer(), r, r.id, r.name)
                }
                else -> Unit
            }
            onDone()
        } catch (e: Exception) {
            error = describe(e)
        } finally { busy = false }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (create) stringResource(R.string.element_new, kind.title()) else name) },
            navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
            actions = {
                if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                else TextButton(onClick = { save() }, enabled = name.isNotBlank()) { Text(stringResource(R.string.action_save)) }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.field_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(16.dp))
            error?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }

            if (kind == ElementKind.TAG) {
                SectionHeader(stringResource(R.string.element_color))
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    colors.forEach { col ->
                        Box(Modifier.size(36.dp).clip(CircleShape).background(parseColor(col))
                            .border(if (col.equals(color, true)) 3.dp else 1.dp, MaterialTheme.colorScheme.outline, CircleShape).clickable { color = col })
                    }
                }
                OutlinedTextField(color, { if (it.length <= 7) color = it }, label = { Text("Hex") }, singleLine = true,
                    isError = !Regex("^#[0-9a-fA-F]{6}$").matches(color), modifier = Modifier.padding(16.dp))
                SwitchRow(stringResource(R.string.element_inbox_tag), stringResource(R.string.element_inbox_tag_sub), inbox) { inbox = it }
                ChoiceRow(stringResource(R.string.element_parent_tag), parent, listOf<Pair<Int?, String>>(null to stringResource(R.string.common_none_m)) +
                    lookup.tags.filter { it.id != id }.map { it.id to it.name }) { parent = it }
            }
            if (kind == ElementKind.STORAGE_PATH) {
                OutlinedTextField(path, { path = it }, label = { Text(stringResource(R.string.element_path_template)) }, placeholder = { Text("{{ created_year }}/{{ correspondent }}/{{ title }}") },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            }
            if (kind == ElementKind.SAVED_VIEW) {
                SwitchRow(stringResource(R.string.view_show_in_sidebar), checked = sidebar) { sidebar = it }
                SwitchRow(stringResource(R.string.view_show_on_dashboard), checked = dashboard) { dashboard = it }
                ChoiceRow(stringResource(R.string.field_sorting), sortField, (SortField.KNOWN + lookup.customFields.map { SortField.customField(it.id) }).map { it.raw to it.label(lookup.customFieldMap) }) { sortField = it }
                ChoiceRow(stringResource(R.string.settings_sort_order), sortReverse, listOf(true to stringResource(R.string.sort_descending), false to stringResource(R.string.sort_ascending))) { sortReverse = it }
                Text(stringResource(R.string.element_view_rules_hint, existingV?.filterRules?.size ?: 0),
                    Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            }
            if (kind != ElementKind.SAVED_VIEW) {
                SectionHeader(stringResource(R.string.element_matching))
                ChoiceRow(stringResource(R.string.element_algorithm), algo, MatchingAlgorithm.entries.map { it.code to algoLabel(it) }) { algo = it }
                if (algo != MatchingAlgorithm.NONE.code && algo != MatchingAlgorithm.AUTO.code) {
                    OutlinedTextField(match, { match = it }, label = { Text(stringResource(R.string.element_match_text)) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    SwitchRow(stringResource(R.string.element_case_insensitive), checked = insensitive) { insensitive = it }
                }
            }
            if (showPerms) {
                SectionHeader(stringResource(R.string.element_owner_permissions))
                ChoiceRow(stringResource(R.string.field_owner), owner, listOf<Pair<Int?, String>>(null to if (create) stringResource(R.string.element_owner_default) else stringResource(R.string.element_owner_nobody)) + lookup.users.map { it.id to it.username }) { owner = it }
                PermissionsEditor(lookup, perms ?: existingV?.permissions ?: Permissions()) { perms = it }
            }
        }
    }
}
