package dev.danzel.paperdroid.ui.documents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.danzel.paperdroid.FilterChip as Chip
import dev.danzel.paperdroid.model.AsnFilter
import dev.danzel.paperdroid.model.DateFilter
import dev.danzel.paperdroid.model.DuplicatesFilter
import dev.danzel.paperdroid.model.FilterItem
import dev.danzel.paperdroid.model.FilterState
import dev.danzel.paperdroid.model.ServerFeatures
import dev.danzel.paperdroid.model.TagFilter
import dev.danzel.paperdroid.ui.common.Lookup
import dev.danzel.paperdroid.ui.filter.AsnFilterSheet
import dev.danzel.paperdroid.ui.filter.CustomFieldQuerySheet
import dev.danzel.paperdroid.ui.filter.DateFilterSheet
import dev.danzel.paperdroid.ui.filter.DuplicatesSheet
import dev.danzel.paperdroid.ui.filter.ItemFilterSheet
import dev.danzel.paperdroid.ui.filter.SortSheet
import dev.danzel.paperdroid.ui.filter.TagFilterSheet
import dev.danzel.paperdroid.ui.filter.label

private fun itemLabel(base: String, f: FilterItem, names: (Int) -> String?): Pair<String, Boolean> = when (f) {
    FilterItem.Any -> base to false
    FilterItem.NotAssigned -> "$base: keiner" to true
    is FilterItem.AnyOf -> (if (f.ids.size == 1) names(f.ids[0]) ?: base else "$base (${f.ids.size})") to true
    is FilterItem.NoneOf -> "$base: nicht ${if (f.ids.size == 1) names(f.ids[0]) ?: "" else "(${f.ids.size})"}" to true
}

/** Horizontal filter chips (spec 01 §3.4); order/visibility from settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterBar(
    filter: FilterState, lookup: Lookup, features: ServerFeatures, chips: List<Chip>,
    onChange: (FilterState) -> Unit, onReset: () -> Unit,
) {
    var open by remember { mutableStateOf<Chip?>(null) }
    val visible = chips.filter { c ->
        when (c) {
            Chip.DUPLICATES -> features.hasDuplicatesFilter
            Chip.CUSTOM_FIELDS -> lookup.customFields.isNotEmpty()
            Chip.OWNER -> lookup.users.isNotEmpty()
            else -> true
        }
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (filter.isFiltering) item {
            InputChip(selected = true, onClick = onReset, label = { Text("${filter.activeCount}") }, trailingIcon = { Icon(Icons.Default.Clear, "Filter zurücksetzen") })
        }
        items(visible) { c ->
            val (label, active) = when (c) {
                Chip.TAGS -> when (val t = filter.tags) {
                    TagFilter.Any -> "Tags" to false
                    TagFilter.NotAssigned -> "Keine Tags" to true
                    is TagFilter.AnyOf -> (if (t.ids.size == 1) lookup.tagMap[t.ids[0]]?.name ?: "Tags" else "Tags (${t.ids.size})") to true
                    is TagFilter.AllOf -> "Tags (${t.include.size + t.exclude.size})" to true
                }
                Chip.CORRESPONDENT -> itemLabel("Korrespondent", filter.correspondent) { lookup.correspondentMap[it]?.name }
                Chip.DOCUMENT_TYPE -> itemLabel("Dokumenttyp", filter.documentType) { lookup.documentTypeMap[it]?.name }
                Chip.STORAGE_PATH -> itemLabel("Speicherpfad", filter.storagePath) { lookup.storagePathMap[it]?.name }
                Chip.OWNER -> itemLabel("Eigentümer", filter.owner) { lookup.userMap[it]?.username }
                Chip.ASN -> when (val a = filter.asn) {
                    AsnFilter.Any -> "ASN" to false; AsnFilter.IsNull -> "Ohne ASN" to true; AsnFilter.IsNotNull -> "Mit ASN" to true
                    is AsnFilter.EqualTo -> "ASN = ${a.n}" to true; is AsnFilter.GreaterThan -> "ASN > ${a.n}" to true; is AsnFilter.LessThan -> "ASN < ${a.n}" to true
                }
                Chip.DATE -> {
                    val parts = listOfNotNull(filter.created.label(), filter.added.label()?.let { "+ $it" }, filter.modified.label()?.let { "Δ $it" })
                    (parts.firstOrNull()?.let { if (parts.size > 1) "$it …" else it } ?: "Datum") to parts.isNotEmpty()
                }
                Chip.CUSTOM_FIELDS -> "Custom Fields" to (filter.customField != null)
                Chip.DUPLICATES -> when (filter.duplicates) {
                    DuplicatesFilter.ANY -> "Duplikate" to false; DuplicatesFilter.WITH -> "Mit Duplikaten" to true; DuplicatesFilter.WITHOUT -> "Ohne Duplikate" to true
                }
                Chip.SORT -> filter.sorting.field.label(lookup.customFieldMap) to false
            }
            FilterChip(
                selected = active, onClick = { open = c }, label = { Text(label, maxLines = 1) },
                leadingIcon = if (c == Chip.SORT) ({ Icon(if (filter.sorting.descending) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward, null) }) else null,
            )
        }
    }
    open?.let { c ->
        ModalBottomSheet(onDismissRequest = { open = null }) {
            when (c) {
                Chip.TAGS -> TagFilterSheet(lookup.tags, filter.tags) { onChange(filter.copy(tags = it)) }
                Chip.CORRESPONDENT -> ItemFilterSheet("Korrespondent", lookup.correspondents.map { it.id to it.name }, filter.correspondent) { onChange(filter.copy(correspondent = it)) }
                Chip.DOCUMENT_TYPE -> ItemFilterSheet("Dokumenttyp", lookup.documentTypes.map { it.id to it.name }, filter.documentType) { onChange(filter.copy(documentType = it)) }
                Chip.STORAGE_PATH -> ItemFilterSheet("Speicherpfad", lookup.storagePaths.map { it.id to it.name }, filter.storagePath) { onChange(filter.copy(storagePath = it)) }
                Chip.OWNER -> ItemFilterSheet("Eigentümer", lookup.users.map { it.id to it.username }, filter.owner) { onChange(filter.copy(owner = it)) }
                Chip.ASN -> AsnFilterSheet(filter.asn) { onChange(filter.copy(asn = it)) }
                Chip.DATE -> DateFilterSheet(filter.created, filter.added, filter.modified, features) { cr, ad, mo ->
                    onChange(filter.copy(created = cr, added = ad, modified = mo))
                }
                Chip.CUSTOM_FIELDS -> CustomFieldQuerySheet(lookup.customFields, filter.customField) { onChange(filter.copy(customField = it)) }
                Chip.DUPLICATES -> DuplicatesSheet(filter.duplicates) { onChange(filter.copy(duplicates = it)) }
                Chip.SORT -> SortSheet(filter.sorting, lookup.customFields) { onChange(filter.copy(sorting = it)) }
            }
        }
    }
}

