package dev.danzel.paperdroid.ui.documents

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.model.Document
import dev.danzel.paperdroid.ui.common.Lookup
import dev.danzel.paperdroid.ui.common.TagChip
import dev.danzel.paperdroid.ui.common.Thumbnails
import dev.danzel.paperdroid.ui.common.display

/** Offline status icon of a list row (spec 01 §3.1). */
enum class OfflineBadge { KEPT, CACHED }

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun DocumentCell(
    doc: Document,
    lookup: Lookup,
    session: ServerSession,
    selected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    offline: OfflineBadge? = null,
) {
    val ctx = LocalContext.current
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        AsyncImage(
            model = session.api.thumbnailUrl(doc).toString(),
            imageLoader = Thumbnails.loader(ctx, session),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = Modifier.size(64.dp, 86.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(doc.title.ifBlank { androidx.compose.ui.res.stringResource(dev.danzel.paperdroid.R.string.doc_untitled) }, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                offline?.let {
                    Icon(
                        if (it == OfflineBadge.KEPT) Icons.Default.CloudDone else Icons.Default.OfflinePin,
                        androidx.compose.ui.res.stringResource(if (it == OfflineBadge.KEPT) dev.danzel.paperdroid.R.string.docs_kept_offline else dev.danzel.paperdroid.R.string.doc_available_offline),
                        Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary,
                    )
                }
                doc.created?.let { Text(it.display(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                doc.asn?.let { Meta(Icons.Default.Numbers, "$it") }
                if (doc.notesCount > 0) Meta(Icons.AutoMirrored.Filled.Notes, "${doc.notesCount}")
            }
            doc.correspondent?.let { lookup.correspondentMap[it] }?.let { Meta(Icons.Default.Person, it.name) }
            val typeAndPath = listOfNotNull(
                doc.documentType?.let { lookup.documentTypeMap[it]?.name },
                doc.storagePath?.let { lookup.storagePathMap[it]?.name },
            )
            if (typeAndPath.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                doc.documentType?.let { lookup.documentTypeMap[it] }?.let { Meta(Icons.Default.Description, it.name) }
                doc.storagePath?.let { lookup.storagePathMap[it] }?.let { Meta(Icons.Default.Folder, it.name) }
            }
            val me = lookup.me
            if (doc.owner != null && me != null && doc.owner != me.id) Meta(Icons.Default.Lock, lookup.userName(doc.owner) ?: "")
            val tags = doc.tags.mapNotNull { lookup.tagMap[it] }
            if (tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                tags.forEach { TagChip(it) }
            }
        }
    }
}

@Composable
private fun Meta(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(3.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun PlaceholderCell() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Box(Modifier.size(64.dp, 86.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.height(14.dp).width(180.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
            Box(Modifier.height(12.dp).width(100.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
        }
    }
}
