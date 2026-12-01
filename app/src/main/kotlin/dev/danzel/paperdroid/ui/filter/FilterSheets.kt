package dev.danzel.paperdroid.ui.filter

import dev.danzel.paperdroid.str
import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.str
import dev.danzel.paperdroid.plural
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
        SheetTitle(title) { TextButton(onClick = { onChange(FilterItem.Any) }) { Text(stringResource(R.string.action_reset)) } }
        val modes = listOf(ItemMode.ANY_OF to stringResource(R.string.filter_any_of), ItemMode.NONE_OF to stringResource(R.string.filter_none_of))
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
                OptionRow(stringResource(R.string.filter_any), mode == ItemMode.ANY, { RadioButton(mode == ItemMode.ANY, null) }, { onChange(FilterItem.Any) })
                OptionRow(stringResource(R.string.edit_not_assigned), mode == ItemMode.NOT_ASSIGNED, { RadioButton(mode == ItemMode.NOT_ASSIGNED, null) }, { onChange(FilterItem.NotAssigned) })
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
        SheetTitle(stringResource(R.string.kind_tags)) { TextButton(onClick = { onChange(TagFilter.Any) }) { Text(stringResource(R.string.action_reset)) } }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            SegmentedButton(!allMode, { emit(false, include, emptyList()) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.filter_one_of_them)) }
            SegmentedButton(allMode, { onChange(TagFilter.AllOf(include, exclude)) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.filter_all)) }
        }
        if (allMode) Text(stringResource(R.string.filter_tag_cycle_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        SearchField(query, { query = it })
        LazyColumn(Modifier.heightIn(max = 520.dp)) {
            item {
                OptionRow(stringResource(R.string.filter_any), value == TagFilter.Any, { RadioButton(value == TagFilter.Any, null) }, { onChange(TagFilter.Any) })
                OptionRow(stringResource(R.string.filter_no_tags), value == TagFilter.NotAssigned, { RadioButton(value == TagFilter.NotAssigned, null) }, { onChange(TagFilter.NotAssigned) })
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
                        Text(stringResource(R.string.filter_in_parent, it.name), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 8.dp))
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
        OptionRow(stringResource(R.string.filter_any), value == AsnFilter.Any, { RadioButton(value == AsnFilter.Any, null) }, { onChange(AsnFilter.Any) })
        OptionRow(stringResource(R.string.filter_asn_null), value == AsnFilter.IsNull, { RadioButton(value == AsnFilter.IsNull, null) }, { onChange(AsnFilter.IsNull) })
        OptionRow(stringResource(R.string.filter_asn_not_null), value == AsnFilter.IsNotNull, { RadioButton(value == AsnFilter.IsNotNull, null) }, { onChange(AsnFilter.IsNotNull) })
        OutlinedTextField(
            number, { number = it.filter(Char::isDigit); it.filter(Char::isDigit).toIntOrNull()?.let { v ->
                onChange(when (value) { is AsnFilter.GreaterThan -> AsnFilter.GreaterThan(v); is AsnFilter.LessThan -> AsnFilter.LessThan(v); else -> AsnFilter.EqualTo(v) })
            } },
            label = { Text(stringResource(R.string.filter_number)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(value is AsnFilter.EqualTo, { n?.let { onChange(AsnFilter.EqualTo(it)) } }, { Text(stringResource(R.string.filter_eq)) }, enabled = n != null)
            FilterChip(value is AsnFilter.GreaterThan, { n?.let { onChange(AsnFilter.GreaterThan(it)) } }, { Text(stringResource(R.string.filter_gt)) }, enabled = n != null)
            FilterChip(value is AsnFilter.LessThan, { n?.let { onChange(AsnFilter.LessThan(it)) } }, { Text(stringResource(R.string.filter_lt)) }, enabled = n != null)
        }
    }
}

// ------------------------------------------------------------------ dates

fun DateRange.label(): String = when (this) {
    is DateRange.Within -> when (unit) {
        DateUnit.WEEK -> plural(R.plurals.date_within_weeks, -n); DateUnit.MONTH -> plural(R.plurals.date_within_months, -n); DateUnit.YEAR -> plural(R.plurals.date_within_years, -n)
    }
    DateRange.CurrentYear -> str(R.string.date_this_year); DateRange.CurrentMonth -> str(R.string.date_this_month); DateRange.Today -> str(R.string.date_today)
    DateRange.Yesterday -> str(R.string.date_yesterday); DateRange.PreviousWeek -> str(R.string.date_prev_week); DateRange.PreviousMonth -> str(R.string.date_prev_month)
    DateRange.PreviousQuarter -> str(R.string.date_prev_quarter); DateRange.PreviousYear -> str(R.string.date_prev_year)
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
    val tabs = buildList { add(str(R.string.field_created_short)); add(str(R.string.field_added)); if (features.dateFilterModified || modified != DateFilter.Any) add(str(R.string.field_modified)) }
    val current = listOf(created, added, modified)[tab]
    fun set(v: DateFilter) = when (tab) { 0 -> onChange(v, added, modified); 1 -> onChange(created, v, modified); else -> onChange(created, added, v) }
    var picking by remember { mutableStateOf<Int?>(null) } // 0 = start, 1 = end
    val between = current as? DateFilter.Between

    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        SheetTitle(stringResource(R.string.field_date)) { TextButton(onClick = { onChange(DateFilter.Any, DateFilter.Any, DateFilter.Any) }) { Text(stringResource(R.string.action_reset)) } }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            tabs.forEachIndexed { i, l -> SegmentedButton(tab == i, { tab = i }, SegmentedButtonDefaults.itemShape(i, tabs.size)) { Text(l) } }
        }
        OptionRow(stringResource(R.string.filter_any), current == DateFilter.Any, { RadioButton(current == DateFilter.Any, null) }, { set(DateFilter.Any) })
        val ranges = buildList {
            add(DateRange.Within(-1, DateUnit.WEEK)); add(DateRange.Within(-1, DateUnit.MONTH)); add(DateRange.Within(-3, DateUnit.MONTH))
            add(DateRange.Within(-1, DateUnit.YEAR)); add(DateRange.CurrentYear); add(DateRange.CurrentMonth); add(DateRange.Today); add(DateRange.Yesterday)
            if (features.dateFilterPreviousIntervals) { add(DateRange.PreviousWeek); add(DateRange.PreviousMonth); add(DateRange.PreviousQuarter); add(DateRange.PreviousYear) }
        }
        ranges.forEach { r ->
            val on = (current as? DateFilter.Range)?.range == r
            OptionRow(r.label(), on, { RadioButton(on, null) }, { set(DateFilter.Range(r)) })
        }
        OptionRow(stringResource(R.string.filter_period), between != null, { RadioButton(between != null, null) }, { set(DateFilter.Between(null, null)) })
        if (between != null) Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(between.start != null, { picking = 0 }, { Text(stringResource(R.string.filter_from, between.start?.display() ?: "–")) })
            FilterChip(between.end != null, { picking = 1 }, { Text(stringResource(R.string.filter_to, between.end?.display() ?: "–")) })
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
        SheetTitle(stringResource(R.string.filter_duplicates))
        listOf(DuplicatesFilter.ANY to stringResource(R.string.filter_any), DuplicatesFilter.WITH to stringResource(R.string.filter_with_duplicates), DuplicatesFilter.WITHOUT to stringResource(R.string.filter_without_duplicates)).forEach { (v, l) ->
            OptionRow(l, value == v, { RadioButton(value == v, null) }, { onChange(v) })
        }
    }
}

// ------------------------------------------------------------------ sorting

fun SortField.label(customFields: Map<Int, CustomField> = emptyMap()): String = when (this) {
    SortField.ASN -> "ASN"; SortField.CORRESPONDENT -> str(R.string.field_correspondent); SortField.TITLE -> str(R.string.field_title)
    SortField.DOCUMENT_TYPE -> str(R.string.field_document_type); SortField.CREATED -> str(R.string.field_created_short); SortField.ADDED -> str(R.string.field_added)
    SortField.MODIFIED -> str(R.string.field_modified); SortField.STORAGE_PATH -> str(R.string.field_storage_path); SortField.OWNER -> str(R.string.field_owner)
    SortField.NOTES -> str(R.string.field_notes); SortField.PAGE_COUNT -> str(R.string.field_page_count); SortField.SCORE -> str(R.string.field_score)
    else -> customFieldId?.let { customFields[it]?.name } ?: raw
}

@Composable
fun SortSheet(value: Sorting, customFields: List<CustomField>, onChange: (Sorting) -> Unit) {
    val cfMap = customFields.associateBy { it.id }
    val fields = SortField.KNOWN + customFields.map { SortField.customField(it.id) } +
        listOfNotNull(value.field.takeIf { it !in SortField.KNOWN && it.customFieldId == null })
    Column {
        SheetTitle(stringResource(R.string.field_sorting))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            SegmentedButton(!value.descending, { onChange(value.copy(descending = false)) }, SegmentedButtonDefaults.itemShape(0, 2),
                icon = { Icon(Icons.Default.ArrowUpward, null) }) { Text(stringResource(R.string.sort_ascending)) }
            SegmentedButton(value.descending, { onChange(value.copy(descending = true)) }, SegmentedButtonDefaults.itemShape(1, 2),
                icon = { Icon(Icons.Default.ArrowDownward, null) }) { Text(stringResource(R.string.sort_descending)) }
        }
        LazyColumn(Modifier.heightIn(max = 520.dp)) {
            items(fields, key = { it.raw }) { f ->
                OptionRow(f.label(cfMap), value.field == f, { RadioButton(value.field == f, null) }, { onChange(value.copy(field = f)) })
            }
        }
    }
}
