package dev.danzel.paperdroid.ui.edit

import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.str
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.danzel.paperdroid.model.Permissions
import dev.danzel.paperdroid.model.PermissionSet
import dev.danzel.paperdroid.model.Tag
import dev.danzel.paperdroid.ui.common.DatePickerSheet
import dev.danzel.paperdroid.ui.common.Lookup
import dev.danzel.paperdroid.ui.common.OptionRow
import dev.danzel.paperdroid.ui.common.SearchField
import dev.danzel.paperdroid.ui.common.TagChip
import dev.danzel.paperdroid.ui.common.display
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Bottom sheet with title and a Save button that runs [onSave] (closes on success). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditSheet(
    title: String,
    onDismiss: () -> Unit,
    onSave: (suspend () -> Boolean)?,
    saveEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (onSave != null) {
                if (busy) CircularProgressIndicator(Modifier.size(24.dp).padding(end = 8.dp), strokeWidth = 2.dp)
                else TextButton(enabled = saveEnabled, onClick = { busy = true; scope.launch { if (onSave()) onDismiss(); busy = false } }) { Text(stringResource(R.string.action_save)) }
            }
        }
        Column(Modifier.padding(bottom = 24.dp)) { content() }
    }
}

@Composable
fun TitleEditor(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, label = { Text(stringResource(R.string.field_title)) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
}

/** Hierarchical display order: parents followed by their children, depth for indentation. */
fun tagTree(tags: List<Tag>): List<Pair<Tag, Int>> {
    val byParent = tags.groupBy { it.parent?.takeIf { p -> tags.any { t -> t.id == p } } }
    val out = mutableListOf<Pair<Tag, Int>>()
    fun visit(parent: Int?, depth: Int) {
        byParent[parent].orEmpty().sortedBy { it.name.lowercase() }.forEach { t -> out += t to depth; if (depth < 10) visit(t.id, depth + 1) }
    }
    visit(null, 0)
    return out
}

/** Multi-select tags with search, tree, quick-add and highlighted server suggestions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagsEditor(lookup: Lookup, selected: List<Int>, suggestions: List<Int>, onChange: (List<Int>) -> Unit, onCreate: (suspend (String) -> Tag?)?) {
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val chosen = selected.mapNotNull { lookup.tagMap[it] }
    if (chosen.isNotEmpty()) FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        chosen.forEach { t -> TagChip(t, Modifier.clickable { onChange(selected - t.id) }) }
    }
    val sugg = suggestions.filter { it !in selected }.mapNotNull { lookup.tagMap[it] }
    if (sugg.isNotEmpty()) Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.AutoAwesome, stringResource(R.string.edit_suggestions), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        FlowRow(Modifier.padding(start = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) { sugg.forEach { t -> TagChip(t, Modifier.clickable { onChange(selected + t.id) }) } }
    }
    SearchField(query, { query = it }, stringResource(R.string.edit_search_tags))
    val tree = tagTree(lookup.tags)
    val filtered = if (query.isBlank()) tree else lookup.tags.filter { it.name.contains(query, true) }.map { it to 0 }
    LazyColumn(Modifier.heightIn(max = 420.dp)) {
        if (onCreate != null && query.isNotBlank() && lookup.tags.none { it.name.equals(query.trim(), true) }) item {
            OptionRow(stringResource(R.string.edit_create_named, query.trim()), false, { Icon(Icons.Default.Add, null) }, {
                val name = query.trim()
                scope.launch { onCreate(name)?.let { onChange(selected + it.id); query = "" } }
            })
        }
        items(filtered, key = { it.first.id }) { (t, depth) ->
            val on = t.id in selected
            Row(
                Modifier.fillMaxWidth().clickable { onChange(if (on) selected - t.id else selected + t.id) }
                    .padding(start = (16 + depth * 20).dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (on) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank, null)
                TagChip(t, Modifier.padding(start = 12.dp))
                if (t.id in suggestions) Icon(Icons.Default.AutoAwesome, stringResource(R.string.edit_suggestion), Modifier.padding(start = 6.dp).size(14.dp), tint = MaterialTheme.colorScheme.primary)
                if (t.isInboxTag) Text("Inbox", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

/** Single select (correspondent / type / storage path / owner) with "not assigned", search, quick-add, suggestions. */
@Composable
fun ElementPicker(
    items: List<Pair<Int, String>>, selected: Int?, suggestions: List<Int>, onPick: (Int?) -> Unit,
    onCreate: (suspend (String) -> Int?)?, noneLabel: String = str(R.string.edit_not_assigned),
) {
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    SearchField(query, { query = it })
    val sugg = suggestions.filter { it != selected }.mapNotNull { id -> items.firstOrNull { it.first == id } }
    LazyColumn(Modifier.heightIn(max = 460.dp)) {
        if (sugg.isNotEmpty() && query.isBlank()) items(sugg, key = { "s${it.first}" }) { (id, name) ->
            OptionRow(name, false, { Icon(Icons.Default.AutoAwesome, stringResource(R.string.edit_suggestion), tint = MaterialTheme.colorScheme.primary) }, { onPick(id) })
        }
        if (onCreate != null && query.isNotBlank() && items.none { it.second.equals(query.trim(), true) }) item {
            OptionRow(stringResource(R.string.edit_create_named, query.trim()), false, { Icon(Icons.Default.Add, null) }, {
                val name = query.trim()
                scope.launch { onCreate(name)?.let { onPick(it); query = "" } }
            })
        }
        item { OptionRow(noneLabel, selected == null, { RadioButton(selected == null, null) }, { onPick(null) }) }
        items(items.filter { query.isBlank() || it.second.contains(query, true) }, key = { it.first }) { (id, name) ->
            OptionRow(name, selected == id, { RadioButton(selected == id, null) }, { onPick(id) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DateEditor(value: LocalDate?, suggestions: List<LocalDate>, onChange: (LocalDate) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value?.display() ?: "", {}, readOnly = true, label = { Text(stringResource(R.string.field_created)) },
            modifier = Modifier.fillMaxWidth(), enabled = false,
        )
        Button(onClick = { picking = true }) { Text(stringResource(R.string.cf_pick_date)) }
        val s = suggestions.filter { it != value }
        if (s.isNotEmpty()) {
            Text(stringResource(R.string.edit_suggestions), style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { s.forEach { d -> FilterChip(false, { onChange(d) }, { Text(d.display()) }) } }
        }
    }
    if (picking) DatePickerSheet(value, { picking = false }, onChange)
}

/** ASN with "next free" and duplicate check (spec 01 §4.2). */
@Composable
fun AsnEditor(
    value: Int?, onChange: (Int?) -> Unit,
    nextAsn: (suspend () -> Int?)?, checkTaken: (suspend (Int) -> Pair<Int, String>?)?, onOpenDocument: ((Int) -> Unit)? = null,
) {
    var text by remember { mutableStateOf(value?.toString() ?: "") }
    var taken by remember { mutableStateOf<Pair<Int, String>?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(text) {
        taken = null
        val n = text.toIntOrNull() ?: return@LaunchedEffect
        delay(400)
        taken = checkTaken?.invoke(n)
    }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            text, { t -> text = t.filter(Char::isDigit); onChange(text.toIntOrNull()) },
            label = { Text("ASN") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
        )
        taken?.let { (id, title) ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(enabled = onOpenDocument != null) { onOpenDocument?.invoke(id) }) {
                Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.edit_asn_taken, title), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 6.dp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (nextAsn != null) Button(onClick = { scope.launch { nextAsn()?.let { text = "$it"; onChange(it) } } }) { Text(stringResource(R.string.edit_next_asn)) }
            TextButton(onClick = { text = ""; onChange(null) }) { Text(stringResource(R.string.action_remove)) }
        }
    }
}

/** View/change × users/groups (spec 01 §4.2 Berechtigungen). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PermissionsEditor(lookup: Lookup, value: Permissions, onChange: (Permissions) -> Unit) {
    @Composable
    fun section(title: String, set: PermissionSet, update: (PermissionSet) -> Unit) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        if (lookup.users.isNotEmpty()) FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            lookup.users.forEach { u ->
                val on = u.id in set.users
                FilterChip(on, { update(set.copy(users = if (on) set.users - u.id else set.users + u.id)) }, { Text(u.username) })
            }
        }
        if (lookup.groups.isNotEmpty()) FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            lookup.groups.forEach { g ->
                val on = g.id in set.groups
                FilterChip(on, { update(set.copy(groups = if (on) set.groups - g.id else set.groups + g.id)) }, { Text("👥 ${g.name}") })
            }
        }
        if (lookup.users.isEmpty() && lookup.groups.isEmpty()) Text(
            stringResource(R.string.edit_users_unavailable),
            Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall,
        )
    }
    section(stringResource(R.string.perm_view), value.view) { onChange(value.copy(view = it)) }
    section(stringResource(R.string.perm_change), value.change) { onChange(value.copy(change = it)) }
}
