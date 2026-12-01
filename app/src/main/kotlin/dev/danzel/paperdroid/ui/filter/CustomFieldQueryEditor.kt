package dev.danzel.paperdroid.ui.filter

import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.str
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.danzel.paperdroid.model.CfLogical
import dev.danzel.paperdroid.model.CfOp
import dev.danzel.paperdroid.model.CustomField
import dev.danzel.paperdroid.model.CustomFieldQuery
import dev.danzel.paperdroid.model.CustomFieldType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

private fun opLabel(op: String) = when (op) {
    "exists" -> str(R.string.cfq_exists); "isnull" -> str(R.string.cfq_isnull); "exact" -> str(R.string.cfq_exact); "gt" -> ">"; "gte" -> "≥"; "lt" -> "<"; "lte" -> "≤"
    "in" -> str(R.string.cfq_in); "contains" -> str(R.string.cfq_contains); "icontains" -> str(R.string.cfq_icontains); "range" -> str(R.string.cfq_range); else -> op
}

private fun defaultArg(op: CfOp, type: CustomFieldType): JsonElement = when (op) {
    CfOp.EXISTS, CfOp.ISNULL -> JsonPrimitive("true")
    CfOp.IN, CfOp.CONTAINS -> JsonArray(emptyList())
    else -> if (type == CustomFieldType.BOOLEAN) JsonPrimitive(true) else JsonPrimitive("")
}

@Composable
fun CustomFieldQuerySheet(fields: List<CustomField>, value: CustomFieldQuery?, onChange: (CustomFieldQuery?) -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        SheetTitle(stringResource(R.string.kind_custom_fields)) { TextButton(onClick = { onChange(null) }) { Text(stringResource(R.string.action_reset)) } }
        if (fields.isEmpty()) {
            Text(stringResource(R.string.cfq_no_fields), Modifier.padding(16.dp)); return@Column
        }
        val root = when (value) {
            null -> null
            is CustomFieldQuery.Op -> value
            is CustomFieldQuery.Expr -> CustomFieldQuery.Op(CfLogical.AND, listOf(value))
        }
        if (root == null) {
            TextButton(onClick = { onChange(CustomFieldQuery.Op(CfLogical.AND, listOf(newExpr(fields)))) }, Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.Default.Add, null); Text(stringResource(R.string.cfq_add_condition))
            }
        } else {
            Group(root, fields, depth = 0, onChange = { onChange(it?.takeIf { g -> (g as CustomFieldQuery.Op).children.isNotEmpty() }) })
        }
    }
}

private fun newExpr(fields: List<CustomField>) = CustomFieldQuery.Expr(fields.first().id, "exists", JsonPrimitive("true"))

@Composable
private fun Group(node: CustomFieldQuery.Op, fields: List<CustomField>, depth: Int, onChange: (CustomFieldQuery?) -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = if (depth == 0) 16.dp else 0.dp, vertical = 4.dp)) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                    SegmentedButton(node.op == CfLogical.AND, { onChange(node.copy(op = CfLogical.AND)) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.cfq_all_and)) }
                    SegmentedButton(node.op == CfLogical.OR, { onChange(node.copy(op = CfLogical.OR)) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.cfq_any_or)) }
                }
                if (depth > 0) IconButton(onClick = { onChange(null) }) { Icon(Icons.Default.Close, stringResource(R.string.cfq_remove_group)) }
            }
            node.children.forEachIndexed { i, child ->
                val replace: (CustomFieldQuery?) -> Unit = { n ->
                    val kids = node.children.toMutableList()
                    if (n == null) kids.removeAt(i) else kids[i] = n
                    onChange(node.copy(children = kids))
                }
                when (child) {
                    is CustomFieldQuery.Op -> Group(child, fields, depth + 1, replace)
                    is CustomFieldQuery.Expr -> ExprRow(child, fields, replace)
                }
            }
            Row {
                TextButton(onClick = { onChange(node.copy(children = node.children + newExpr(fields))) }) { Icon(Icons.Default.Add, null); Text(stringResource(R.string.cfq_condition)) }
                if (depth < 3) TextButton(onClick = {
                    onChange(node.copy(children = node.children + CustomFieldQuery.Op(if (node.op == CfLogical.AND) CfLogical.OR else CfLogical.AND, listOf(newExpr(fields)))))
                }) { Icon(Icons.Default.Add, null); Text(stringResource(R.string.cfq_group)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExprRow(e: CustomFieldQuery.Expr, fields: List<CustomField>, onChange: (CustomFieldQuery?) -> Unit) {
    val field = fields.firstOrNull { it.id == e.field }
    val type = field?.dataType ?: CustomFieldType.UNKNOWN
    val ops = CfOp.forType(type).map { it.wire }.let { if (e.op in it) it else it + e.op }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.Center) {
            Dropdown(field?.name ?: stringResource(R.string.cf_field_n, e.field), fields.map { it.id to it.name }) { id ->
                val t = fields.first { it.id == id }.dataType
                val op = if (CfOp.of(e.op) in CfOp.forType(t)) CfOp.of(e.op)!! else CfOp.EXISTS
                onChange(CustomFieldQuery.Expr(id, op.wire, defaultArg(op, t)))
            }
            Dropdown(opLabel(e.op), ops.map { it to opLabel(it) }) { op ->
                onChange(e.copy(op = op, arg = CfOp.of(op)?.let { defaultArg(it, type) } ?: e.arg))
            }
            IconButton(onClick = { onChange(null) }) { Icon(Icons.Default.Close, stringResource(R.string.action_remove)) }
        }
        ArgEditor(e, field, type, onChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArgEditor(e: CustomFieldQuery.Expr, field: CustomField?, type: CustomFieldType, onChange: (CustomFieldQuery?) -> Unit) {
    when (e.op) {
        "exists", "isnull" -> {
            val on = (e.arg as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.content == "true") } ?: true
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(on, { onChange(e.copy(arg = JsonPrimitive("true"))) }, { Text(stringResource(R.string.cfq_yes)) })
                FilterChip(!on, { onChange(e.copy(arg = JsonPrimitive("false"))) }, { Text(stringResource(R.string.cfq_no)) })
            }
        }
        "in" -> if (type == CustomFieldType.SELECT && field != null) {
            val sel = (e.arg as? JsonArray)?.map { (it as? JsonPrimitive)?.content } ?: emptyList()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                field.selectOptions.forEach { o ->
                    val on = o.id in sel
                    FilterChip(on, {
                        val next = if (on) sel - o.id else sel + o.id
                        onChange(e.copy(arg = JsonArray(next.filterNotNull().map(::JsonPrimitive))))
                    }, { Text(o.label) })
                }
            }
        } else ListArg(e, onChange)
        "contains" -> if (type == CustomFieldType.DOCUMENTLINK) ListArg(e, onChange) else TextArg(e, type, onChange)
        else -> when {
            type == CustomFieldType.BOOLEAN -> {
                val on = (e.arg as? JsonPrimitive)?.booleanOrNull ?: false
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(on, { onChange(e.copy(arg = JsonPrimitive(true))) }, { Text(stringResource(R.string.cfq_true)) })
                    FilterChip(!on, { onChange(e.copy(arg = JsonPrimitive(false))) }, { Text(stringResource(R.string.cfq_false)) })
                }
            }
            type == CustomFieldType.SELECT && field != null -> {
                val cur = (e.arg as? JsonPrimitive)?.content
                Dropdown(field.selectOptions.firstOrNull { it.id == cur }?.label ?: stringResource(R.string.cfq_pick_option), field.selectOptions.map { it.id to it.label }) {
                    onChange(e.copy(arg = JsonPrimitive(it)))
                }
            }
            else -> TextArg(e, type, onChange)
        }
    }
}

@Composable
private fun TextArg(e: CustomFieldQuery.Expr, type: CustomFieldType, onChange: (CustomFieldQuery?) -> Unit) {
    var text by remember(e.field, e.op) { mutableStateOf((e.arg as? JsonPrimitive)?.content ?: "") }
    val numeric = type == CustomFieldType.INTEGER || type == CustomFieldType.FLOAT || type == CustomFieldType.MONETARY
    OutlinedTextField(
        text,
        {
            text = it
            val arg = when (type) {
                CustomFieldType.INTEGER -> it.toLongOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(it)
                CustomFieldType.FLOAT, CustomFieldType.MONETARY -> it.toDoubleOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(it)
                else -> JsonPrimitive(it)
            }
            onChange(e.copy(arg = arg))
        },
        singleLine = true,
        placeholder = { Text(if (type == CustomFieldType.DATE) stringResource(R.string.cfq_date_hint) else stringResource(R.string.cfq_value)) },
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ListArg(e: CustomFieldQuery.Expr, onChange: (CustomFieldQuery?) -> Unit) {
    var text by remember(e.field, e.op) {
        mutableStateOf((e.arg as? JsonArray)?.joinToString(",") { (it as? JsonPrimitive)?.content ?: "" } ?: "")
    }
    OutlinedTextField(
        text,
        {
            text = it
            val items = it.split(',').map(String::trim).filter(String::isNotEmpty).map { s -> s.toIntOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(s) }
            onChange(e.copy(arg = JsonArray(items)))
        },
        singleLine = true, placeholder = { Text(stringResource(R.string.cfq_values_hint)) }, modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun <T> Dropdown(label: String, options: List<Pair<T, String>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        AssistChip(onClick = { open = true }, label = { Text(label) }, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline))
        DropdownMenu(open, { open = false }) {
            options.forEach { (v, l) -> DropdownMenuItem({ Text(l) }, { onPick(v); open = false }) }
        }
    }
}
