package dev.danzel.paperdroid.ui.edit

import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.str
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.danzel.paperdroid.model.CustomField
import dev.danzel.paperdroid.model.CustomFieldInstance
import dev.danzel.paperdroid.model.CustomFieldType
import dev.danzel.paperdroid.model.Dates
import dev.danzel.paperdroid.model.Document
import dev.danzel.paperdroid.model.Monetary
import dev.danzel.paperdroid.ui.common.DatePickerSheet
import dev.danzel.paperdroid.ui.common.Lookup
import dev.danzel.paperdroid.ui.common.display
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.util.Currency
import java.util.Locale

private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { this !is JsonNull }?.content

/** Human-readable value for display (detail metadata panel). */
fun displayValue(field: CustomField?, value: JsonElement?): String {
    if (value == null || value is JsonNull) return "–"
    return when (field?.dataType) {
        CustomFieldType.BOOLEAN -> if ((value as? JsonPrimitive)?.booleanOrNull == true) str(R.string.common_yes) else str(R.string.common_no)
        CustomFieldType.DATE -> value.str()?.let(Dates::parseDate)?.display() ?: value.str() ?: "–"
        CustomFieldType.SELECT -> {
            val v = value.str()
            field.selectOptions.firstOrNull { it.id == v }?.label
                ?: v?.toIntOrNull()?.let { field.selectOptions.getOrNull(it)?.label } ?: v ?: "–"
        }
        CustomFieldType.MONETARY -> Monetary.parse(value.str())?.let { m ->
            val cur = m.currency ?: field.defaultCurrency
            if (cur != null) "%s %s".format(m.amount.setScale(2), cur) else m.amount.setScale(2).toPlainString()
        } ?: value.str() ?: "–"
        CustomFieldType.DOCUMENTLINK -> (value as? JsonArray)?.joinToString { "#" + (it.str() ?: "?") } ?: "–"
        else -> value.str() ?: value.toString()
    }
}

/** Is this value representable by the typed editor? Unknown shapes stay read-only (spec 03 §3.1). */
private fun editable(type: CustomFieldType, v: JsonElement?): Boolean = when {
    v == null || v is JsonNull -> type != CustomFieldType.UNKNOWN
    type == CustomFieldType.UNKNOWN -> false
    type == CustomFieldType.DOCUMENTLINK -> v is JsonArray
    else -> v is JsonPrimitive
}

@Composable
fun CustomFieldsEditor(
    lookup: Lookup, values: List<CustomFieldInstance>, onChange: (List<CustomFieldInstance>) -> Unit,
    searchDocuments: suspend (String) -> List<Document>, selfId: Int?,
) {
    var adding by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEachIndexed { i, inst ->
            val field = lookup.customFieldMap[inst.field]
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(field?.name ?: stringResource(R.string.cf_field_n, inst.field), style = MaterialTheme.typography.labelLarge)
                    FieldValueEditor(field, inst.value, { v -> onChange(values.toMutableList().also { it[i] = inst.copy(value = v) }) }, searchDocuments, selfId)
                }
                IconButton(onClick = { onChange(values.filterIndexed { j, _ -> j != i }) }) { Icon(Icons.Default.Close, stringResource(R.string.cf_remove_field)) }
            }
            HorizontalDivider()
        }
        val available = lookup.customFields.filter { f -> values.none { it.field == f.id } }
        if (available.isNotEmpty()) Box {
            TextButton(onClick = { adding = true }) { Icon(Icons.Default.Add, null); Text(stringResource(R.string.cf_add_field)) }
            DropdownMenu(adding, { adding = false }) {
                available.forEach { f -> DropdownMenuItem({ Text(f.name) }, { onChange(values + CustomFieldInstance(f.id, JsonNull)); adding = false }) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FieldValueEditor(
    field: CustomField?, value: JsonElement?, onChange: (JsonElement) -> Unit,
    searchDocuments: suspend (String) -> List<Document>, selfId: Int?,
) {
    val type = field?.dataType ?: CustomFieldType.UNKNOWN
    if (!editable(type, value)) {
        Text(stringResource(R.string.cf_not_editable, displayValue(field, value)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    when (type) {
        CustomFieldType.STRING, CustomFieldType.URL, CustomFieldType.LONGTEXT -> {
            val uri = LocalUriHandler.current
            OutlinedTextField(
                value.str() ?: "", { onChange(if (it.isEmpty()) JsonNull else JsonPrimitive(it)) },
                singleLine = type != CustomFieldType.LONGTEXT, minLines = if (type == CustomFieldType.LONGTEXT) 3 else 1,
                keyboardOptions = KeyboardOptions(keyboardType = if (type == CustomFieldType.URL) KeyboardType.Uri else KeyboardType.Text),
                trailingIcon = if (type == CustomFieldType.URL && !value.str().isNullOrBlank()) ({
                    IconButton(onClick = { runCatching { uri.openUri(value.str()!!) } }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.action_open)) }
                }) else null,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        CustomFieldType.INTEGER, CustomFieldType.FLOAT -> {
            var text by remember { mutableStateOf(value.str() ?: "") }
            OutlinedTextField(
                text, { t ->
                    text = t
                    val v: JsonElement = when {
                        t.isBlank() -> JsonNull
                        type == CustomFieldType.INTEGER -> t.toLongOrNull()?.let(::JsonPrimitive) ?: return@OutlinedTextField
                        else -> t.replace(',', '.').toDoubleOrNull()?.let(::JsonPrimitive) ?: return@OutlinedTextField
                    }
                    onChange(v)
                },
                singleLine = true, isError = text.isNotBlank() && (if (type == CustomFieldType.INTEGER) text.toLongOrNull() == null else text.replace(',', '.').toDoubleOrNull() == null),
                keyboardOptions = KeyboardOptions(keyboardType = if (type == CustomFieldType.INTEGER) KeyboardType.Number else KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        CustomFieldType.MONETARY -> {
            val m = Monetary.parse(value.str())
            val defaultCur = field?.defaultCurrency ?: runCatching { Currency.getInstance(Locale.getDefault()).currencyCode }.getOrDefault("EUR")
            var cur by remember { mutableStateOf(m?.currency ?: defaultCur) }
            var amount by remember { mutableStateOf(m?.amount?.toPlainString() ?: "") }
            fun emit() {
                val a = amount.replace(',', '.').toBigDecimalOrNull()
                onChange(if (a == null) JsonNull else JsonPrimitive(Monetary(cur.uppercase().takeIf { it.length == 3 }, a).encode()))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(cur, { cur = it.uppercase().filter(Char::isLetter).take(3); emit() }, label = { Text(stringResource(R.string.cf_currency)) }, singleLine = true, modifier = Modifier.width(100.dp))
                OutlinedTextField(amount, { amount = it; emit() }, label = { Text(stringResource(R.string.cf_amount)) }, singleLine = true,
                    isError = amount.isNotBlank() && amount.replace(',', '.').toBigDecimalOrNull() == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
            }
        }
        CustomFieldType.DATE -> {
            var picking by remember { mutableStateOf(false) }
            val d = value.str()?.let(Dates::parseDate)
            Row(verticalAlignment = Alignment.CenterVertically) {
                AssistChip(onClick = { picking = true }, label = { Text(d?.display() ?: stringResource(R.string.cf_pick_date)) })
                if (d != null) IconButton(onClick = { onChange(JsonNull) }) { Icon(Icons.Default.Close, stringResource(R.string.action_clear)) }
            }
            if (picking) DatePickerSheet(d, { picking = false }) { onChange(JsonPrimitive(Dates.formatDate(it))) }
        }
        CustomFieldType.BOOLEAN -> Switch((value as? JsonPrimitive)?.booleanOrNull == true, { onChange(JsonPrimitive(it)) })
        CustomFieldType.SELECT -> {
            var open by remember { mutableStateOf(false) }
            val opts = field!!.selectOptions
            val cur = value.str()
            val label = opts.firstOrNull { it.id == cur }?.label ?: (value as? JsonPrimitive)?.intOrNull?.let { opts.getOrNull(it)?.label } ?: stringResource(R.string.cf_select)
            Box {
                AssistChip(onClick = { open = true }, label = { Text(label) })
                DropdownMenu(open, { open = false }) {
                    DropdownMenuItem({ Text(stringResource(R.string.common_none_option)) }, { onChange(JsonNull); open = false })
                    opts.forEach { o -> DropdownMenuItem({ Text(o.label) }, { onChange(JsonPrimitive(o.id)); open = false }) }
                }
            }
        }
        CustomFieldType.DOCUMENTLINK -> {
            val ids = (value as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull } ?: emptyList()
            var titles by remember { mutableStateOf(mapOf<Int, String>()) }
            var query by remember { mutableStateOf("") }
            var results by remember { mutableStateOf<List<Document>>(emptyList()) }
            LaunchedEffect(query) {
                if (query.length < 2) { results = emptyList(); return@LaunchedEffect }
                delay(400)
                results = runCatching { searchDocuments(query) }.getOrDefault(emptyList()).filter { it.id != selfId && it.id !in ids }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ids.forEach { id ->
                    InputChip(true, { onChange(JsonArray((ids - id).map(::JsonPrimitive))) }, { Text(titles[id] ?: "#$id") },
                        trailingIcon = { Icon(Icons.Default.Close, stringResource(R.string.action_remove)) })
                }
            }
            OutlinedTextField(query, { query = it }, placeholder = { Text(stringResource(R.string.cf_search_document)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            results.take(8).forEach { d ->
                TextButton(onClick = {
                    titles = titles + (d.id to d.title)
                    onChange(JsonArray((ids + d.id).map(::JsonPrimitive))); query = ""
                }) { Text(d.title) }
            }
        }
        CustomFieldType.UNKNOWN -> Unit
    }
}

