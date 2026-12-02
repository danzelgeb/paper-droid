package dev.danzel.paperdroid.ui.detail

import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.str
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.danzel.paperdroid.container
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.model.Document
import dev.danzel.paperdroid.model.ExportFileName
import dev.danzel.paperdroid.model.Permissions
import dev.danzel.paperdroid.model.RuleQuery
import dev.danzel.paperdroid.model.SearchMode
import dev.danzel.paperdroid.model.FilterState
import dev.danzel.paperdroid.ui.common.Lookup
import dev.danzel.paperdroid.ui.common.PickKind
import dev.danzel.paperdroid.ui.common.Sharing
import dev.danzel.paperdroid.ui.common.TagChip
import dev.danzel.paperdroid.ui.common.display
import dev.danzel.paperdroid.ui.common.quickCreate
import dev.danzel.paperdroid.ui.common.quickCreateTag
import dev.danzel.paperdroid.ui.edit.AsnEditor
import dev.danzel.paperdroid.ui.edit.CustomFieldsEditor
import dev.danzel.paperdroid.ui.edit.DateEditor
import dev.danzel.paperdroid.ui.edit.EditSheet
import dev.danzel.paperdroid.ui.edit.ElementPicker
import dev.danzel.paperdroid.ui.edit.PermissionsEditor
import dev.danzel.paperdroid.ui.edit.TagsEditor
import dev.danzel.paperdroid.ui.edit.TitleEditor
import dev.danzel.paperdroid.ui.edit.displayValue
import kotlinx.coroutines.launch

enum class EditField { TITLE, TAGS, CORRESPONDENT, DOCUMENT_TYPE, STORAGE_PATH, CREATED, ASN, OWNER, PERMISSIONS, CUSTOM_FIELDS }
private enum class Extra { NOTES, METADATA, SHARE_LINKS, DUPLICATES, CONTENT }

/** Search documents by title (for document-link custom fields). */
suspend fun ServerSession.searchDocuments(q: String): List<Document> {
    val f = FilterState(searchText = q, searchMode = SearchMode.TITLE)
    return api.documents(api.documentsUrl(RuleQuery.toQuery(f.rules(client.features)), pageSize = 20)).results
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentDetailScreen(
    session: ServerSession, id: Int, onBack: () -> Unit, onOpenDocument: (Int) -> Unit,
    isPane: Boolean = false, initialEdit: EditField? = null, openNotes: Boolean = false,
) {
    val ctx = LocalContext.current
    val c = ctx.container
    val vm: DocumentDetailViewModel = viewModel(key = "doc-${session.id}-$id") { DocumentDetailViewModel(c, session, id) }
    val doc by vm.doc.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val fileState by vm.file.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val missing by vm.missing.collectAsStateWithLifecycle()
    val deleted by vm.deleted.collectAsStateWithLifecycle()
    val prefs by c.settings.prefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var editing by remember { mutableStateOf(initialEdit) }
    var extra by remember { mutableStateOf(if (openNotes) Extra.NOTES else null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var hitIndex by remember { mutableIntStateOf(-1) }
    LaunchedEffect(deleted) { if (deleted) onBack() }

    val sheetState = rememberBottomSheetScaffoldState(
        rememberStandardBottomSheetState(initialValue = if (prefs.hideDetailBar) SheetValue.Hidden else SheetValue.PartiallyExpanded, skipHiddenState = false)
    )
    val d = doc
    val access = d?.let { vm.access(it, lookup) }
    val listState = rememberLazyListState()
    val pdf = (fileState as? FileState.Ready)?.takeIf { it.mime == "application/pdf" }?.let { rememberPdf(it.file) }

    suspend fun share(original: Boolean) {
        val dd = doc ?: return
        val (file, mime) = vm.fileForShare(original) ?: return
        val name = ExportFileName.build(dd, dd.correspondent?.let { lookup.correspondentMap[it]?.name }, mime)
        Sharing.shareFile(ctx, file, name, mime)
    }

    BottomSheetScaffold(
        scaffoldState = sheetState,
        sheetPeekHeight = 132.dp,
        topBar = {
            if (searchOpen) TopAppBar(
                navigationIcon = { IconButton(onClick = { searchOpen = false; hits = emptyList(); query = "" }) { Icon(Icons.Default.Close, stringResource(R.string.detail_close_search)) } },
                title = {
                    TextField(query, { query = it }, singleLine = true, placeholder = { Text(stringResource(R.string.detail_search_in_doc)) }, modifier = Modifier.fillMaxWidth())
                },
                actions = {
                    if (hits.isNotEmpty()) Text("${hitIndex + 1}/${hits.size}", style = MaterialTheme.typography.labelMedium)
                    IconButton(enabled = hits.isNotEmpty(), onClick = { hitIndex = (hitIndex - 1 + hits.size) % hits.size }) { Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.action_previous)) }
                    IconButton(enabled = hits.isNotEmpty(), onClick = { hitIndex = (hitIndex + 1) % hits.size }) { Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.action_next_hit)) }
                },
            ) else TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(if (isPane) Icons.Default.Close else Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
                title = { Text(d?.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    if (pdf?.canSearch == true) IconButton(onClick = { searchOpen = true }) { Icon(Icons.Default.Search, stringResource(R.string.action_search)) }
                    if (d != null) ShareMenu(d, onShare = { o -> scope.launch { share(o) } }, onLinks = { extra = Extra.SHARE_LINKS })
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.action_more)) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text(stringResource(R.string.action_refresh)) }, { menu = false; vm.refresh() }, leadingIcon = { Icon(Icons.Default.Refresh, null) })
                            DropdownMenuItem({ Text(stringResource(R.string.field_notes)) }, { menu = false; extra = Extra.NOTES }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.Notes, null) })
                            DropdownMenuItem({ Text(stringResource(R.string.detail_metadata)) }, { menu = false; extra = Extra.METADATA }, leadingIcon = { Icon(Icons.Default.Info, null) })
                            DropdownMenuItem({ Text(stringResource(R.string.detail_content)) }, { menu = false; extra = Extra.CONTENT }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.Article, null) })
                            val kept by vm.kept.collectAsStateWithLifecycle()
                            DropdownMenuItem(
                                { Text(androidx.compose.ui.res.stringResource(if (kept) dev.danzel.paperdroid.R.string.docs_unkeep_offline else dev.danzel.paperdroid.R.string.docs_keep_offline)) },
                                { menu = false; vm.toggleKeep() },
                                leadingIcon = { Icon(if (kept) Icons.Default.CloudDone else Icons.Default.CloudDownload, null) },
                            )
                            if (!d?.duplicateDocuments.isNullOrEmpty()) DropdownMenuItem({ Text(stringResource(R.string.detail_duplicates_n, d!!.duplicateDocuments!!.size)) }, { menu = false; extra = Extra.DUPLICATES }, leadingIcon = { Icon(Icons.Default.FileCopy, null) })
                            if (access?.canDelete == true) DropdownMenuItem({ Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }, {
                                menu = false; if (prefs.confirmDelete) confirmDelete = true else vm.delete()
                            }, leadingIcon = { Icon(Icons.Default.Delete, null) })
                        }
                    }
                },
            )
        },
        sheetContent = {
            if (d != null) MetadataPanel(d, lookup, access?.readOnlyReason, vm.notes.collectAsStateWithLifecycle().value?.size ?: d.notesCount,
                onEdit = { f -> if (access?.canChange == true) editing = f else c.messages.show(access?.readOnlyReason ?: str(R.string.detail_read_only)) },
                onNotes = { extra = Extra.NOTES })
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when {
                missing -> Text(stringResource(R.string.detail_not_found), Modifier.align(Alignment.Center))
                else -> when (val fs = fileState) {
                    FileState.Idle, is FileState.Loading -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        val p = progress
                        if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.width(200.dp)) else CircularProgressIndicator()
                        Text(stringResource(R.string.detail_loading), Modifier.padding(top = 8.dp))
                    }
                    is FileState.Failed -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(fs.message, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = vm::retryFile) { Text(stringResource(R.string.action_try_again)) }
                    }
                    is FileState.Ready -> when {
                        fs.mime == "application/pdf" && pdf != null -> {
                            val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
                            PdfView(
                                pdf, state = listState, hits = hits, currentHit = hitIndex, contentPadding = PaddingValues(8.dp, 8.dp, 8.dp, 140.dp),
                                onLongPressPage = if (!pdf.canSearch) null else { page ->
                                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                    scope.launch {
                                        val text = runCatching { pdf.pageText(page) }.getOrDefault("").trim()
                                        if (text.isEmpty()) vm.toast(str(R.string.pdf_page_no_text))
                                        else { Sharing.copy(ctx, d?.title ?: "PDF", text); vm.toast(str(R.string.pdf_page_text_copied, page + 1)) }
                                    }
                                },
                            )
                            PageIndicator(listState.firstVisibleItemIndex, pdf.pageCount, fs.checking || refreshing, Modifier.align(Alignment.TopEnd).padding(8.dp))
                        }
                        fs.mime == "application/pdf" -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                        fs.mime?.startsWith("image/") == true -> AsyncImage(fs.file, d?.title, Modifier.fillMaxSize().padding(bottom = 132.dp))
                        else -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(R.string.detail_no_preview, fs.mime ?: "?"))
                            Button(onClick = { d?.let { Sharing.openWith(ctx, fs.file, ExportFileName.build(it, null, fs.mime), fs.mime) } }) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.detail_open_with))
                            }
                        }
                    }
                }
            }
            val p = progress
            if (p != null && fileState is FileState.Ready) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
    }

    LaunchedEffect(query, pdf) {
        if (!searchOpen || pdf == null) return@LaunchedEffect
        kotlinx.coroutines.delay(300)
        hits = pdf.search(query).groupBy { it.first }.flatMap { (page, list) -> list.map { SearchHit(page, it.second) } }
        hitIndex = if (hits.isEmpty()) -1 else 0
    }

    if (d != null) editing?.let { f -> FieldSheet(f, d, lookup, vm, session, onOpenDocument) { editing = null } }
    if (d != null) when (extra) {
        Extra.NOTES -> NotesSheet(vm, access?.canChange == true) { extra = null }
        Extra.METADATA -> MetadataSheet(vm, d) { extra = null }
        Extra.SHARE_LINKS -> ShareLinksSheet(vm, d) { extra = null }
        Extra.DUPLICATES -> DuplicatesSheet(d, onOpenDocument) { extra = null }
        Extra.CONTENT -> ContentSheet(vm, d) { extra = null }
        null -> Unit
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.docs_delete_title)) },
        text = { Text(stringResource(R.string.detail_delete_text)) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete() }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun PageIndicator(index: Int, count: Int, busy: Boolean, modifier: Modifier) {
    Row(
        modifier.background(Color(0xAA000000), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) { CircularProgressIndicator(Modifier.size(12.dp), color = Color.White, strokeWidth = 1.5.dp); Spacer(Modifier.width(6.dp)) }
        Text("${index + 1} / $count", color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ShareMenu(d: Document, onShare: (original: Boolean) -> Unit, onLinks: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.Share, stringResource(R.string.action_share)) }
        DropdownMenu(open, { open = false }) {
            if (d.hasArchive) DropdownMenuItem({ Text(stringResource(R.string.detail_share_archive)) }, { open = false; onShare(false) })
            DropdownMenuItem({ Text(stringResource(R.string.detail_share_original)) }, { open = false; onShare(true) })
            HorizontalDivider()
            DropdownMenuItem({ Text(stringResource(R.string.detail_share_links)) }, { open = false; onLinks() }, leadingIcon = { Icon(Icons.Default.Link, null) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetadataPanel(d: Document, lookup: Lookup, readOnly: String?, notesCount: Int, onEdit: (EditField) -> Unit, onNotes: () -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
        Text(d.title.ifBlank { stringResource(R.string.doc_untitled) }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clickable { onEdit(EditField.TITLE) }.padding(horizontal = 16.dp).fillMaxWidth())
        val tags = d.tags.mapNotNull { lookup.tagMap[it] }
        FlowRow(
            Modifier.clickable { onEdit(EditField.TAGS) }.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (tags.isEmpty()) Text(stringResource(R.string.filter_no_tags), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            tags.forEach { TagChip(it) }
        }
        readOnly?.let {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, null, Modifier.size(14.dp)); Text(it, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
        HorizontalDivider(Modifier.padding(top = 8.dp))
        @Composable fun field(label: String, value: String?, f: EditField) = ListItem(
            overlineContent = { Text(label) }, headlineContent = { Text(value ?: "–") }, modifier = Modifier.clickable { onEdit(f) },
        )
        field(stringResource(R.string.field_created_short), d.created?.display(), EditField.CREATED)
        field(stringResource(R.string.field_correspondent), d.correspondent?.let { lookup.correspondentMap[it]?.name ?: "#$it" }, EditField.CORRESPONDENT)
        field(stringResource(R.string.field_document_type), d.documentType?.let { lookup.documentTypeMap[it]?.name ?: "#$it" }, EditField.DOCUMENT_TYPE)
        field(stringResource(R.string.field_storage_path), d.storagePath?.let { lookup.storagePathMap[it]?.name ?: "#$it" }, EditField.STORAGE_PATH)
        field("ASN", d.asn?.toString(), EditField.ASN)
        field(stringResource(R.string.field_owner), d.owner?.let { lookup.userName(it) } ?: stringResource(R.string.detail_owner_nobody), EditField.OWNER)
        if (d.permissions != null) field(stringResource(R.string.settings_permissions), permissionsSummary(d.permissions!!, lookup), EditField.PERMISSIONS)
        ListItem(overlineContent = { Text(stringResource(R.string.field_notes)) }, headlineContent = { Text("$notesCount") }, modifier = Modifier.clickable(onClick = onNotes))
        HorizontalDivider()
        Text(stringResource(R.string.kind_custom_fields), style = MaterialTheme.typography.titleSmall, modifier = Modifier.clickable { onEdit(EditField.CUSTOM_FIELDS) }.padding(16.dp).fillMaxWidth())
        d.customFields.forEach { cf ->
            val field = lookup.customFieldMap[cf.field]
            ListItem(overlineContent = { Text(field?.name ?: "#${cf.field}") }, headlineContent = { Text(displayValue(field, cf.value)) },
                modifier = Modifier.clickable { onEdit(EditField.CUSTOM_FIELDS) })
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun permissionsSummary(p: Permissions, l: Lookup): String {
    fun names(u: List<Int>, g: List<Int>) = (u.map { l.userName(it) ?: "#$it" } + g.map { "👥 " + (l.groupMap[it]?.name ?: "#$it") }).joinToString().ifEmpty { "–" }
    return str(R.string.detail_perm_summary, names(p.view.users, p.view.groups), names(p.change.users, p.change.groups))
}

/** One edit sheet per field (spec 01 §4.2); Save PATCHes the whole document. */
@Composable
private fun FieldSheet(f: EditField, d: Document, lookup: Lookup, vm: DocumentDetailViewModel, session: ServerSession, onOpenDocument: (Int) -> Unit, onDismiss: () -> Unit) {
    var draft by remember(f) { mutableStateOf(d) }
    var perms by remember(f) { mutableStateOf(d.permissions ?: Permissions()) }
    val sugg by vm.suggestions.collectAsStateWithLifecycle()
    val save: suspend () -> Boolean = { vm.save(draft, if (f == EditField.PERMISSIONS) perms else draft.permissions) }
    when (f) {
        EditField.TITLE -> EditSheet(stringResource(R.string.field_title), onDismiss, save, draft.title.isNotBlank()) { TitleEditor(draft.title) { draft = draft.copy(title = it) } }
        EditField.TAGS -> EditSheet(stringResource(R.string.kind_tags), onDismiss, save) {
            TagsEditor(lookup, draft.tags, sugg?.tags.orEmpty(), { draft = draft.copy(tags = it) }, { name -> runCatching { session.quickCreateTag(name) }.getOrNull() })
        }
        EditField.CORRESPONDENT -> EditSheet(stringResource(R.string.field_correspondent), onDismiss, save) {
            ElementPicker(lookup.correspondents.map { it.id to it.name }, draft.correspondent, sugg?.correspondents.orEmpty(), { draft = draft.copy(correspondent = it) },
                { runCatching { session.quickCreate(PickKind.CORRESPONDENT, it) }.getOrNull() })
        }
        EditField.DOCUMENT_TYPE -> EditSheet(stringResource(R.string.field_document_type), onDismiss, save) {
            ElementPicker(lookup.documentTypes.map { it.id to it.name }, draft.documentType, sugg?.documentTypes.orEmpty(), { draft = draft.copy(documentType = it) },
                { runCatching { session.quickCreate(PickKind.DOCUMENT_TYPE, it) }.getOrNull() })
        }
        EditField.STORAGE_PATH -> EditSheet(stringResource(R.string.field_storage_path), onDismiss, save) {
            ElementPicker(lookup.storagePaths.map { it.id to it.name }, draft.storagePath, sugg?.storagePaths.orEmpty(), { draft = draft.copy(storagePath = it) },
                { runCatching { session.quickCreate(PickKind.STORAGE_PATH, it) }.getOrNull() })
        }
        EditField.CREATED -> EditSheet(stringResource(R.string.field_created_date), onDismiss, save) {
            DateEditor(draft.created, sugg?.parsedDates.orEmpty()) { draft = draft.copy(created = it) }
        }
        EditField.ASN -> EditSheet("ASN", onDismiss, save) {
            AsnEditor(draft.asn, { draft = draft.copy(asn = it) }, vm::nextAsn, { n -> vm.asnOwner(n)?.let { it.id to it.title } }) { onDismiss(); onOpenDocument(it) }
        }
        EditField.OWNER -> EditSheet(stringResource(R.string.field_owner), onDismiss, save) {
            ElementPicker(lookup.users.map { it.id to it.username }, draft.owner, emptyList(), { draft = draft.copy(owner = it) }, null, noneLabel = stringResource(R.string.element_owner_nobody))
        }
        EditField.PERMISSIONS -> EditSheet(stringResource(R.string.settings_permissions), onDismiss, save) { PermissionsEditor(lookup, perms) { perms = it } }
        EditField.CUSTOM_FIELDS -> EditSheet(stringResource(R.string.kind_custom_fields), onDismiss, save) {
            CustomFieldsEditor(lookup, draft.customFields, { draft = draft.copy(customFields = it) }, session::searchDocuments, d.id)
        }
    }
}

