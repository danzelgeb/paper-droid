package dev.danzel.paperdroid.ui.filter

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.RemoveCircle
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.danzel.paperdroid.model.AsnFilter
import dev.danzel.paperdroid.model.DateFilter
import dev.danzel.paperdroid.model.DateRange
import dev.danzel.paperdroid.model.DateUnit
import dev.danzel.paperdroid.model.DuplicatesFilter
import dev.danzel.paperdroid.model.FilterItem
import dev.danzel.paperdroid.model.ServerFeatures
import dev.danzel.paperdroid.model.SortField
import dev.danzel.paperdroid.model.Sorting
import dev.danzel.paperdroid.model.Tag
import dev.danzel.paperdroid.model.TagFilter
import dev.danzel.paperdroid.model.CustomField
import dev.danzel.paperdroid.ui.common.DatePickerSheet
import dev.danzel.paperdroid.ui.common.OptionRow
import dev.danzel.paperdroid.ui.common.SearchField
import dev.danzel.paperdroid.ui.common.TagChip
import dev.danzel.paperdroid.ui.common.display

@Composable
fun SheetTitle(text: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

// ------------------------------------------------------------------ correspondent / type / path / owner

private enum class ItemMode { ANY, NOT_ASSIGNED, ANY_OF, NONE_OF }

@Composable
fun ItemFilterSheet(title: String, items: List<Pair<Int, String>>, value: FilterItem, onChange: (FilterItem) -> Unit) {
    var query by remember { mutableStateOf("") }
    val mode = when (value) {
        FilterItem.Any -> ItemMode.ANY; FilterItem.NotAssigned -> ItemMode.NOT_ASSIGNED
        is FilterItem.AnyOf -> ItemMode.ANY_OF; is FilterItem.NoneOf -> ItemMode.NONE_OF
    }
    val selected = when (value) { is FilterItem.AnyOf -> value.ids; is FilterItem.NoneOf -> value.ids; else -> emptyList() }
    Column {
        SheetTitle(title) { TextButton(onClick = { onChange(FilterItem.Any) }) { Text("Zurücksetzen") } }
        val modes = listOf(ItemMode.ANY_OF to "Eines von", ItemMode.NONE_OF to "Keines von")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            modes.forEachIndexed { i, (m, label) ->
                SegmentedButton(mode == m || (m == ItemMode.ANY_OF && mode != ItemMode.NONE_OF), {
                    onChange(if (m == ItemMode.ANY_OF) (if (selected.isEmpty()) FilterItem.Any else FilterItem.AnyOf(selected))
                    else (if (selected.isEmpty()) FilterItem.Any else FilterItem.NoneOf(selected)))
                }, SegmentedButtonDefaults.itemShape(i, modes.size)) { Text(label) }
            }
        }
        SearchField(query, { query = it })
        LazyColumn(Modifier.heightIn(max = 520.dp)) {
            item {
                OptionRow("Beliebig", mode == ItemMode.ANY, { RadioButton(mode == ItemMode.ANY, null) }, { onChange(FilterItem.Any) })
                OptionRow("Nicht zugewiesen", mode == ItemMode.NOT_ASSIGNED, { RadioButton(mode == ItemMode.NOT_ASSIGNED, null) }, { onChange(FilterItem.NotAssigned) })
            }
            items(items.filter { query.isBlank() || it.second.contains(query, true) }, key = { it.first }) { (id, name) ->
                val on = id in selected
                OptionRow(name, on, { Icon(if (on) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank, null) }, {
                    val next = if (on) selected - id else selected + id
                    onChange(
                        when {
                            next.isEmpty() -> FilterItem.Any
                            mode == ItemMode.NONE_OF -> FilterItem.NoneOf(next)
                            else -> FilterItem.AnyOf(next)
                        }
                    )
                })
            }
        }
    }
}

// ------------------------------------------------------------------ tags

@Composable
fun TagFilterSheet(tags: List<Tag>, value: TagFilter, onChange: (TagFilter) -> Unit) {
    var query by remember { mutableStateOf("") }
    val allMode = value is TagFilter.AllOf
    val include = when (value) { is TagFilter.AllOf -> value.include; is TagFilter.AnyOf -> value.ids; else -> emptyList() }
    val exclude = (value as? TagFilter.AllOf)?.exclude ?: emptyList()
    fun emit(all: Boolean, inc: List<Int>, exc: List<Int>) = onChange(
        when {
            inc.isEmpty() && exc.isEmpty() -> TagFilter.Any
            all -> TagFilter.AllOf(inc, exc)
            else -> TagFilter.AnyOf(inc)
        }
    )
    Column {
        SheetTitle("Tags") { TextButton(onClick = { onChange(TagFilter.Any) }) { Text("Zurücksetzen") } }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            SegmentedButton(!allMode, { emit(false, include, emptyList()) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("Eines davon") }
            SegmentedButton(allMode, { onChange(TagFilter.AllOf(include, exclude)) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("Alle") }
        }
        if (allMode) Text("Antippen: einschließen → ausschließen → aus", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        SearchField(query, { query = it })
        LazyColumn(Modifier.heightIn(max = 520.dp)) {
            item {
                OptionRow("Beliebig", value == TagFilter.Any, { RadioButton(value == TagFilter.Any, null) }, { onChange(TagFilter.Any) })
                OptionRow("Keine Tags", value == TagFilter.NotAssigned, { RadioButton(value == TagFilter.NotAssigned, null) }, { onChange(TagFilter.NotAssigned) })
            }
            items(tags.filter { query.isBlank() || it.name.contains(query, true) }, key = { it.id }) { t ->
                val inc = t.id in include
                val exc = t.id in exclude
                Row(
                    Modifier.fillMaxWidth().clickable {
                        when {
                            inc && allMode -> emit(true, include - t.id, exclude + t.id)
                            inc -> emit(false, include - t.id, emptyList())
                            exc -> emit(true, include, exclude - t.id)
                            else -> emit(allMode, include + t.id, exclude)
                        }
                    }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    Icon(
                        when { inc -> Icons.Default.AddCircle; exc -> Icons.Default.RemoveCircle; else -> Icons.Default.CheckBoxOutlineBlank },
                        null, tint = if (exc) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                    TagChip(t, Modifier.padding(start = 12.dp))
                    t.parent?.let { pid -> tags.firstOrNull { it.id == pid } }?.let {
                        Text("in ${it.name}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ ASN

@Composable
fun AsnFilterSheet(value: AsnFilter, onChange: (AsnFilter) -> Unit) {
    var number by remember { mutableStateOf(when (value) { is AsnFilter.EqualTo -> "${value.n}"; is AsnFilter.GreaterThan -> "${value.n}"; is AsnFilter.LessThan -> "${value.n}"; else -> "" }) }
    val n = number.toIntOrNull()
    Column(Modifier.padding(bottom = 16.dp)) {
        SheetTitle("ASN")
        OptionRow("Beliebig", value == AsnFilter.Any, { RadioButton(value == AsnFilter.Any, null) }, { onChange(AsnFilter.Any) })
        OptionRow("Ohne ASN", value == AsnFilter.IsNull, { RadioButton(value == AsnFilter.IsNull, null) }, { onChange(AsnFilter.IsNull) })
        OptionRow("Mit ASN", value == AsnFilter.IsNotNull, { RadioButton(value == AsnFilter.IsNotNull, null) }, { onChange(AsnFilter.IsNotNull) })
        OutlinedTextField(
            number, { number = it.filter(Char::isDigit); it.filter(Char::isDigit).toIntOrNull()?.let { v ->
                onChange(when (value) { is AsnFilter.GreaterThan -> AsnFilter.GreaterThan(v); is AsnFilter.LessThan -> AsnFilter.LessThan(v); else -> AsnFilter.EqualTo(v) })
            } },
            label = { Text("Nummer") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(value is AsnFilter.EqualTo, { n?.let { onChange(AsnFilter.EqualTo(it)) } }, { Text("= gleich") }, enabled = n != null)
            FilterChip(value is AsnFilter.GreaterThan, { n?.let { onChange(AsnFilter.GreaterThan(it)) } }, { Text("> größer") }, enabled = n != null)
            FilterChip(value is AsnFilter.LessThan, { n?.let { onChange(AsnFilter.LessThan(it)) } }, { Text("< kleiner") }, enabled = n != null)
        }
    }
}

// ------------------------------------------------------------------ dates

fun DateRange.label(): String = when (this) {
    is DateRange.Within -> when (unit) {
        DateUnit.WEEK -> "Innerhalb ${-n} Woche(n)"; DateUnit.MONTH -> "Innerhalb ${-n} Monat(en)"; DateUnit.YEAR -> "Innerhalb ${-n} Jahr(en)"
    }
    DateRange.CurrentYear -> "Dieses Jahr"; DateRange.CurrentMonth -> "Dieser Monat"; DateRange.Today -> "Heute"
    DateRange.Yesterday -> "Gestern"; DateRange.PreviousWeek -> "Vorige Woche"; DateRange.PreviousMonth -> "Voriger Monat"
    DateRange.PreviousQuarter -> "Voriges Quartal"; DateRange.PreviousYear -> "Voriges Jahr"
}

fun DateFilter.label(): String? = when (this) {
    DateFilter.Any -> null
    is DateFilter.Range -> range.label()
    is DateFilter.Between -> "${start?.display() ?: "…"} – ${end?.display() ?: "…"}"
}

@Composable
fun DateFilterSheet(
    created: DateFilter, added: DateFilter, modified: DateFilter, features: ServerFeatures,
    onChange: (created: DateFilter, added: DateFilter, modified: DateFilter) -> Unit,
) {
    var tab by remember { mutableStateOf(0) }
    val tabs = buildList { add("Erstellt"); add("Hinzugefügt"); if (features.dateFilterModified || modified != DateFilter.Any) add("Geändert") }
    val current = listOf(created, added, modified)[tab]
    fun set(v: DateFilter) = when (tab) { 0 -> onChange(v, added, modified); 1 -> onChange(created, v, modified); else -> onChange(created, added, v) }
    var picking by remember { mutableStateOf<Int?>(null) } // 0 = start, 1 = end
    val between = current as? DateFilter.Between

    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        SheetTitle("Datum") { TextButton(onClick = { onChange(DateFilter.Any, DateFilter.Any, DateFilter.Any) }) { Text("Zurücksetzen") } }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            tabs.forEachIndexed { i, l -> SegmentedButton(tab == i, { tab = i }, SegmentedButtonDefaults.itemShape(i, tabs.size)) { Text(l) } }
        }
        OptionRow("Beliebig", current == DateFilter.Any, { RadioButton(current == DateFilter.Any, null) }, { set(DateFilter.Any) })
        val ranges = buildList {
            add(DateRange.Within(-1, DateUnit.WEEK)); add(DateRange.Within(-1, DateUnit.MONTH)); add(DateRange.Within(-3, DateUnit.MONTH))
            add(DateRange.Within(-1, DateUnit.YEAR)); add(DateRange.CurrentYear); add(DateRange.CurrentMonth); add(DateRange.Today); add(DateRange.Yesterday)
            if (features.dateFilterPreviousIntervals) { add(DateRange.PreviousWeek); add(DateRange.PreviousMonth); add(DateRange.PreviousQuarter); add(DateRange.PreviousYear) }
        }
        ranges.forEach { r ->
            val on = (current as? DateFilter.Range)?.range == r
            OptionRow(r.label(), on, { RadioButton(on, null) }, { set(DateFilter.Range(r)) })
        }
        OptionRow("Zeitraum", between != null, { RadioButton(between != null, null) }, { set(DateFilter.Between(null, null)) })
        if (between != null) Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(between.start != null, { picking = 0 }, { Text("Von: " + (between.start?.display() ?: "–")) })
            FilterChip(between.end != null, { picking = 1 }, { Text("Bis: " + (between.end?.display() ?: "–")) })
        }
        picking?.let { which ->
            DatePickerSheet(if (which == 0) between?.start else between?.end, { picking = null }) { d ->
                val b = between ?: DateFilter.Between(null, null)
                set(if (which == 0) b.copy(start = d) else b.copy(end = d))
            }
        }
    }
}

// ------------------------------------------------------------------ duplicates

@Composable
fun DuplicatesSheet(value: DuplicatesFilter, onChange: (DuplicatesFilter) -> Unit) {
    Column(Modifier.padding(bottom = 16.dp)) {
        SheetTitle("Duplikate")
        listOf(DuplicatesFilter.ANY to "Beliebig", DuplicatesFilter.WITH to "Mit Duplikaten", DuplicatesFilter.WITHOUT to "Ohne Duplikate").forEach { (v, l) ->
            OptionRow(l, value == v, { RadioButton(value == v, null) }, { onChange(v) })
        }
    }
}

// ------------------------------------------------------------------ sorting

fun SortField.label(customFields: Map<Int, CustomField> = emptyMap()): String = when (this) {
    SortField.ASN -> "ASN"; SortField.CORRESPONDENT -> "Korrespondent"; SortField.TITLE -> "Titel"
    SortField.DOCUMENT_TYPE -> "Dokumenttyp"; SortField.CREATED -> "Erstellt"; SortField.ADDED -> "Hinzugefügt"
    SortField.MODIFIED -> "Geändert"; SortField.STORAGE_PATH -> "Speicherpfad"; SortField.OWNER -> "Eigentümer"
    SortField.NOTES -> "Notizen"; SortField.PAGE_COUNT -> "Seitenzahl"; SortField.SCORE -> "Relevanz"
    else -> customFieldId?.let { customFields[it]?.name } ?: raw
}

@Composable
fun SortSheet(value: Sorting, customFields: List<CustomField>, onChange: (Sorting) -> Unit) {
    val cfMap = customFields.associateBy { it.id }
    val fields = SortField.KNOWN + customFields.map { SortField.customField(it.id) } +
        listOfNotNull(value.field.takeIf { it !in SortField.KNOWN && it.customFieldId == null })
    Column {
        SheetTitle("Sortierung")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            SegmentedButton(!value.descending, { onChange(value.copy(descending = false)) }, SegmentedButtonDefaults.itemShape(0, 2),
                icon = { Icon(Icons.Default.ArrowUpward, null) }) { Text("Aufsteigend") }
            SegmentedButton(value.descending, { onChange(value.copy(descending = true)) }, SegmentedButtonDefaults.itemShape(1, 2),
                icon = { Icon(Icons.Default.ArrowDownward, null) }) { Text("Absteigend") }
        }
        LazyColumn(Modifier.heightIn(max = 520.dp)) {
            items(fields, key = { it.raw }) { f ->
                OptionRow(f.label(cfMap), value.field == f, { RadioButton(value.field == f, null) }, { onChange(value.copy(field = f)) })
            }
        }
    }
}
