package dev.danzel.paperdroid.ui.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
    EditSheet("Notizen", onDismiss, null) {
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            val list = notes
            if (list == null) item { Text("Lädt …", Modifier.padding(16.dp)) }
            else if (list.isEmpty()) item { Text("Keine Notizen", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else items(list.sortedByDescending { it.created }, key = { it.id }) { n ->
                ListItem(
                    headlineContent = { Text(n.note) },
                    supportingContent = { Text(listOfNotNull(n.username ?: lookup.userName(n.userId), n.created?.display()).joinToString(" · ")) },
                    trailingContent = { if (canAdd) IconButton(onClick = { vm.deleteNote(n.id) }) { Icon(Icons.Default.Delete, "Löschen") } },
                )
            }
        }
        if (canAdd) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { text = it }, placeholder = { Text("Neue Notiz") }, modifier = Modifier.weight(1f))
            IconButton(enabled = text.isNotBlank(), onClick = { vm.addNote(text.trim()); text = "" }) { Icon(Icons.AutoMirrored.Filled.Send, "Hinzufügen") }
        }
    }
}

@Composable
fun MetadataSheet(vm: DocumentDetailViewModel, doc: Document, onDismiss: () -> Unit) {
    val meta by vm.metadata.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadMetadata() }
    EditSheet("Metadaten", onDismiss, null) {
        LazyColumn(Modifier.heightIn(max = 600.dp)) {
            fun row(k: String, v: String?) = item { ListItem(headlineContent = { Text(v ?: "–") }, overlineContent = { Text(k) }) }
            row("ID", "${doc.id}")
            row("Hinzugefügt", doc.added?.display())
            row("Geändert", doc.modified?.display())
            row("Seiten", doc.pageCount?.toString())
            val m = meta
            if (m == null) item { Text("Lädt …", Modifier.padding(16.dp)) } else {
                row("Original-Dateiname", m.originalFilename ?: doc.originalFileName)
                row("Original-Größe", bytes(m.originalSize))
                row("MIME-Typ", m.originalMimeType ?: doc.mimeType)
                row("Original-Prüfsumme", m.originalChecksum)
                if (m.hasArchiveVersion) {
                    row("Archiv-Dateiname", m.archiveMediaFilename ?: doc.archivedFileName)
                    row("Archiv-Größe", bytes(m.archiveSize))
                    row("Archiv-Prüfsumme", m.archiveChecksum)
                }
                row("Sprache", m.lang)
                fun entries(title: String, list: List<MetadataEntry>?) {
                    if (list.isNullOrEmpty()) return
                    item { Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(16.dp)) }
                    items(list) { e -> ListItem(headlineContent = { Text(e.value) }, overlineContent = { Text("${e.prefix}:${e.key}") }) }
                }
                entries("Original-Metadaten", m.originalMetadata)
                entries("Archiv-Metadaten", m.archiveMetadata)
            }
        }
    }
}

@Composable
fun ShareLinksSheet(vm: DocumentDetailViewModel, doc: Document, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val links by vm.shareLinks.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadShareLinks() }
    var days by remember { mutableStateOf<Int?>(7) }
    var archive by remember { mutableStateOf(doc.hasArchive) }
    EditSheet("Share-Links", onDismiss, null) {
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            val l = links
            if (l == null) item { Text("Lädt …", Modifier.padding(16.dp)) }
            else if (l.isEmpty()) item { Text("Keine Share-Links", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else items(l, key = { it.id }) { link ->
                val url = vm.session.api.shareLinkUrl(link.slug).toString()
                ListItem(
                    headlineContent = { Text(url, maxLines = 1) },
                    supportingContent = {
                        Text((if (link.fileVersion == "original") "Original" else "Archiv") + " · " +
                            (link.expiration?.let { "läuft ab ${it.displayDate()}" + if (it < Instant.now()) " (abgelaufen)" else "" } ?: "läuft nie ab"))
                    },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { Sharing.copy(ctx, "Share-Link", url); vm.toast("Link kopiert") }) { Icon(Icons.Default.ContentCopy, "Kopieren") }
                            IconButton(onClick = { vm.deleteShareLink(link.id) }) { Icon(Icons.Default.Delete, "Löschen") }
                        }
                    },
                    modifier = Modifier.clickable { Sharing.shareText(ctx, url) },
                )
            }
        }
        HorizontalDivider()
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Neuer Link", style = MaterialTheme.typography.titleSmall)
            val opts = listOf(null to "Nie", 1 to "1 Tag", 7 to "7 Tage", 30 to "30 Tage")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                opts.forEachIndexed { i, (d, l) -> SegmentedButton(days == d, { days = d }, SegmentedButtonDefaults.itemShape(i, opts.size)) { Text(l) } }
            }
            if (doc.hasArchive) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(archive, { archive = true }, { Text("Archiv") })
                FilterChip(!archive, { archive = false }, { Text("Original") })
            }
            Button(onClick = { vm.createShareLink(days?.let { Instant.now() + Duration.ofDays(it.toLong()) }, archive) }) { Text("Link erstellen") }
        }
    }
}

@Composable
fun DuplicatesSheet(doc: Document, onOpen: (Int) -> Unit, onDismiss: () -> Unit) {
    EditSheet("Duplikate", onDismiss, null) {
        val list = doc.duplicateDocuments.orEmpty()
        if (list.isEmpty()) Text("Keine Duplikate", Modifier.padding(16.dp))
        list.forEach { d ->
            ListItem(
                headlineContent = { Text(d.title.ifBlank { "#${d.id}" }) },
                supportingContent = { if (d.deletedAt != null) Text("im Papierkorb") },
                modifier = Modifier.clickable(enabled = d.deletedAt == null) { onDismiss(); onOpen(d.id) },
            )
        }
    }
}
