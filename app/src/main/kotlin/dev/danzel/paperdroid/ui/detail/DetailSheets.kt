package dev.danzel.paperdroid.ui.detail

import dev.danzel.paperdroid.container
import dev.danzel.paperdroid.network.ServerUrl
import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.str
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.danzel.paperdroid.model.Document
import dev.danzel.paperdroid.model.MetadataEntry
import dev.danzel.paperdroid.ui.common.Sharing
import dev.danzel.paperdroid.ui.common.bytes
import dev.danzel.paperdroid.ui.common.display
import dev.danzel.paperdroid.ui.common.displayDate
import dev.danzel.paperdroid.ui.edit.EditSheet
import java.time.Duration
import java.time.Instant

@Composable
fun NotesSheet(vm: DocumentDetailViewModel, canAdd: Boolean, onDismiss: () -> Unit) {
    val notes by vm.notes.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    var text by remember { mutableStateOf("") }
    EditSheet(stringResource(R.string.field_notes), onDismiss, null) {
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            val list = notes
            if (list == null) item { Text(stringResource(R.string.common_loading), Modifier.padding(16.dp)) }
            else if (list.isEmpty()) item { Text(stringResource(R.string.detail_no_notes), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else items(list.sortedByDescending { it.created }, key = { it.id }) { n ->
                ListItem(
                    headlineContent = { Text(n.note) },
                    supportingContent = { Text(listOfNotNull(n.username ?: lookup.userName(n.userId), n.created?.display()).joinToString(" · ")) },
                    trailingContent = { if (canAdd) IconButton(onClick = { vm.deleteNote(n.id) }) { Icon(Icons.Default.Delete, stringResource(R.string.action_delete)) } },
                )
            }
        }
        if (canAdd) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { text = it }, placeholder = { Text(stringResource(R.string.detail_new_note)) }, modifier = Modifier.weight(1f))
            IconButton(enabled = text.isNotBlank(), onClick = { vm.addNote(text.trim()); text = "" }) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.action_add)) }
        }
    }
}

@Composable
fun MetadataSheet(vm: DocumentDetailViewModel, doc: Document, onDismiss: () -> Unit) {
    val meta by vm.metadata.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadMetadata() }
    EditSheet(stringResource(R.string.detail_metadata), onDismiss, null) {
        LazyColumn(Modifier.heightIn(max = 600.dp)) {
            fun row(k: Int, v: String?) = item { ListItem(headlineContent = { Text(v ?: "–") }, overlineContent = { Text(stringResource(k)) }) }
            item { ListItem(headlineContent = { Text("${doc.id}") }, overlineContent = { Text("ID") }) }
            row(R.string.field_added, doc.added?.display())
            row(R.string.field_modified, doc.modified?.display())
            row(R.string.field_pages, doc.pageCount?.toString())
            val m = meta
            if (m == null) item { Text(stringResource(R.string.common_loading), Modifier.padding(16.dp)) } else {
                row(R.string.meta_original_filename, m.originalFilename ?: doc.originalFileName)
                row(R.string.meta_original_size, bytes(m.originalSize))
                row(R.string.meta_mime, m.originalMimeType ?: doc.mimeType)
                row(R.string.meta_original_checksum, m.originalChecksum)
                if (m.hasArchiveVersion) {
                    row(R.string.meta_archive_filename, m.archiveMediaFilename ?: doc.archivedFileName)
                    row(R.string.meta_archive_size, bytes(m.archiveSize))
                    row(R.string.meta_archive_checksum, m.archiveChecksum)
                }
                row(R.string.meta_language, m.lang)
                fun entries(title: Int, list: List<MetadataEntry>?) {
                    if (list.isNullOrEmpty()) return
                    item { Text(stringResource(title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(16.dp)) }
                    items(list) { e -> ListItem(headlineContent = { Text(e.value) }, overlineContent = { Text("${e.prefix}:${e.key}") }) }
                }
                entries(R.string.meta_original, m.originalMetadata)
                entries(R.string.meta_archive, m.archiveMetadata)
            }
        }
    }
}

@Composable
fun ShareLinksSheet(vm: DocumentDetailViewModel, doc: Document, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val links by vm.shareLinks.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadShareLinks() }
    val shareBase = remember { (ServerUrl.derive(ctx.container.settings.shareBase(vm.session.connection.id)) as? ServerUrl.Result.Ok)?.url }
    var days by remember { mutableStateOf<Int?>(7) }
    var archive by remember { mutableStateOf(doc.hasArchive) }
    EditSheet(stringResource(R.string.detail_share_links), onDismiss, null) {
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            val l = links
            if (l == null) item { Text(stringResource(R.string.common_loading), Modifier.padding(16.dp)) }
            else if (l.isEmpty()) item { Text(stringResource(R.string.detail_no_share_links), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else items(l, key = { it.id }) { link ->
                val url = vm.session.api.shareLinkUrl(link.slug, shareBase).toString()
                ListItem(
                    headlineContent = { Text(url, maxLines = 1) },
                    supportingContent = {
                        Text((if (link.fileVersion == "original") stringResource(R.string.share_original) else stringResource(R.string.share_archive)) + " · " +
                            (link.expiration?.let { stringResource(if (it < Instant.now()) R.string.share_expired else R.string.share_expires, it.displayDate()) } ?: stringResource(R.string.share_never_expires)))
                    },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { Sharing.copy(ctx, "Share link", url); vm.toast(str(R.string.share_link_copied)) }) { Icon(Icons.Default.ContentCopy, stringResource(R.string.action_copy)) }
                            IconButton(onClick = { vm.deleteShareLink(link.id) }) { Icon(Icons.Default.Delete, stringResource(R.string.action_delete)) }
                        }
                    },
                    modifier = Modifier.clickable { Sharing.shareText(ctx, url) },
                )
            }
        }
        HorizontalDivider()
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.share_new_link), style = MaterialTheme.typography.titleSmall)
            val opts = listOf(null to stringResource(R.string.share_never)) + listOf(1, 7, 30).map { it to androidx.compose.ui.res.pluralStringResource(R.plurals.share_days, it, it) }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                opts.forEachIndexed { i, (d, l) -> SegmentedButton(days == d, { days = d }, SegmentedButtonDefaults.itemShape(i, opts.size)) { Text(l) } }
            }
            if (doc.hasArchive) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(archive, { archive = true }, { Text(stringResource(R.string.share_archive)) })
                FilterChip(!archive, { archive = false }, { Text(stringResource(R.string.share_original)) })
            }
            Button(onClick = { vm.createShareLink(days?.let { Instant.now() + Duration.ofDays(it.toLong()) }, archive) }) { Text(stringResource(R.string.share_create_link)) }
        }
    }
}

@Composable
fun DuplicatesSheet(doc: Document, onOpen: (Int) -> Unit, onDismiss: () -> Unit) {
    EditSheet(stringResource(R.string.filter_duplicates), onDismiss, null) {
        val list = doc.duplicateDocuments.orEmpty()
        if (list.isEmpty()) Text(stringResource(R.string.detail_no_duplicates), Modifier.padding(16.dp))
        list.forEach { d ->
            ListItem(
                headlineContent = { Text(d.title.ifBlank { "#${d.id}" }) },
                supportingContent = { if (d.deletedAt != null) Text(stringResource(R.string.detail_in_trash)) },
                modifier = Modifier.clickable(enabled = d.deletedAt == null) { onDismiss(); onOpen(d.id) },
            )
        }
    }
}

/** OCR full text from Paperless, selectable, with copy-all. */
@Composable
fun ContentSheet(vm: DocumentDetailViewModel, doc: Document, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val text = doc.content
    EditSheet(stringResource(R.string.detail_content), onDismiss, null) {
        if (text.isNullOrBlank()) Text(stringResource(R.string.detail_no_content), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else {
            Button(onClick = { Sharing.copy(ctx, doc.title, text); vm.toast(str(R.string.detail_content_copied)) }, Modifier.padding(horizontal = 16.dp)) {
                Icon(Icons.Default.ContentCopy, null); Text(stringResource(R.string.action_copy), Modifier.padding(start = 8.dp))
            }
            androidx.compose.foundation.text.selection.SelectionContainer(
                Modifier.heightIn(max = 480.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(16.dp),
            ) { Text(text, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
