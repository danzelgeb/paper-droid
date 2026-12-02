package dev.danzel.paperdroid.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.Link
import dev.danzel.paperdroid.network.ServerUrl
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.BuildConfig
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.container
import dev.danzel.paperdroid.model.SearchMode
import dev.danzel.paperdroid.model.SortField
import dev.danzel.paperdroid.network.ElementKind
import dev.danzel.paperdroid.ui.filter.label

/** Navigation targets from the settings root. */
data class SettingsNav(
    val back: () -> Unit,
    val connections: () -> Unit,
    val elements: (ElementKind) -> Unit,
    val trash: () -> Unit,
    val permissions: () -> Unit,
    val identities: () -> Unit,
    val filterBar: () -> Unit,
    val storage: () -> Unit,
    val offlineSync: (String) -> Unit,
    val logs: () -> Unit,
)

@Composable
fun SectionHeader(text: String) = Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp))

@Composable
fun NavRow(title: String, icon: ImageVector, subtitle: String? = null, onClick: () -> Unit) = ListItem(
    headlineContent = { Text(title) }, supportingContent = subtitle?.let { { Text(it) } },
    leadingContent = { Icon(icon, null) }, modifier = Modifier.clickable(onClick = onClick),
)

@Composable
fun SwitchRow(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) = ListItem(
    headlineContent = { Text(title) }, supportingContent = subtitle?.let { { Text(it) } },
    trailingContent = { Switch(checked, onChange) }, modifier = Modifier.clickable { onChange(!checked) },
)

@Composable
fun <T> ChoiceRow(title: String, current: T, options: List<Pair<T, String>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ListItem(headlineContent = { Text(title) }, supportingContent = { Text(options.firstOrNull { it.first == current }?.second ?: "$current") },
            modifier = Modifier.clickable { open = true })
        DropdownMenu(open, { open = false }) { options.forEach { (v, l) -> DropdownMenuItem({ Text(l) }, { onPick(v); open = false }) } }
    }
}

@Composable
private fun ShareBaseRow(serverId: String) {
    val c = LocalContext.current.container
    var current by remember(serverId) { mutableStateOf(c.settings.shareBase(serverId)) }
    var edit by remember { mutableStateOf<String?>(null) }
    NavRow(stringResource(R.string.settings_share_base), Icons.Default.Link,
        current.ifBlank { stringResource(R.string.settings_share_base_default) }) { edit = current }
    edit?.let { text ->
        val valid = text.isBlank() || ServerUrl.derive(text) is ServerUrl.Result.Ok
        AlertDialog(
            onDismissRequest = { edit = null },
            title = { Text(stringResource(R.string.settings_share_base)) },
            text = {
                OutlinedTextField(text, { edit = it }, singleLine = true, isError = !valid,
                    placeholder = { Text("https://share.example.com") },
                    supportingText = { Text(stringResource(R.string.settings_share_base_hint)) })
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = { c.settings.setShareBase(serverId, text); current = text.trim(); edit = null }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { edit = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

private fun openUrl(ctx: android.content.Context, url: String) =
    runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(nav: SettingsNav) {
    val ctx = LocalContext.current
    val c = ctx.container
    val prefs by c.settings.prefs.collectAsStateWithLifecycle()
    val active by c.connections.active.collectAsStateWithLifecycle()
    var releaseNotes by remember { mutableStateOf(false) }
    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.settings_title)) }, navigationIcon = { IconButton(onClick = nav.back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } })
    }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState())) {
            SectionHeader(stringResource(R.string.settings_server))
            NavRow(stringResource(R.string.settings_connections), Icons.Default.Dns, active?.label, nav.connections)
            active?.let { a ->
                NavRow(stringResource(R.string.offline_title), Icons.Default.CloudSync,
                    stringResource(if (a.offlineMode == dev.danzel.paperdroid.data.OfflineMode.LIBRARY) R.string.offline_mode_library else R.string.offline_mode_recent)) { nav.offlineSync(a.id) }
            }
            active?.let { a -> ShareBaseRow(a.id) }
            NavRow(stringResource(R.string.settings_permissions), Icons.Default.AdminPanelSettings, stringResource(R.string.settings_permissions_sub), nav.permissions)
            NavRow(stringResource(R.string.settings_trash), Icons.Default.Delete, null, nav.trash)

            SectionHeader(stringResource(R.string.settings_organization))
            NavRow(stringResource(R.string.kind_tags), Icons.AutoMirrored.Filled.Label) { nav.elements(ElementKind.TAG) }
            NavRow(stringResource(R.string.kind_correspondents), Icons.Default.Person) { nav.elements(ElementKind.CORRESPONDENT) }
            NavRow(stringResource(R.string.kind_document_types), Icons.Default.Description) { nav.elements(ElementKind.DOCUMENT_TYPE) }
            NavRow(stringResource(R.string.kind_storage_paths), Icons.Default.Folder) { nav.elements(ElementKind.STORAGE_PATH) }
            NavRow(stringResource(R.string.kind_saved_views), Icons.Default.ViewList) { nav.elements(ElementKind.SAVED_VIEW) }
            NavRow(stringResource(R.string.kind_custom_fields), Icons.Default.TextFields) { nav.elements(ElementKind.CUSTOM_FIELD) }

            SectionHeader(stringResource(R.string.settings_preferences))
            ChoiceRow(stringResource(R.string.settings_default_sort), prefs.sortField, SortField.KNOWN.filter { it != SortField.SCORE }.map { it to it.label() }) { f -> c.settings.update { it.copy(sortField = f) } }
            ChoiceRow(stringResource(R.string.settings_sort_order), prefs.sortDescending, listOf(true to stringResource(R.string.sort_descending), false to stringResource(R.string.sort_ascending))) { d -> c.settings.update { it.copy(sortDescending = d) } }
            ChoiceRow(stringResource(R.string.settings_default_search), prefs.searchMode, listOf(
                SearchMode.TITLE to stringResource(R.string.search_mode_title),
                SearchMode.TITLE_CONTENT to stringResource(R.string.search_mode_title_content),
                SearchMode.ADVANCED to stringResource(R.string.search_mode_advanced),
            )) { m -> c.settings.update { it.copy(searchMode = m) } }
            SwitchRow(stringResource(R.string.settings_confirm_delete), checked = prefs.confirmDelete) { v -> c.settings.update { it.copy(confirmDelete = v) } }
            SwitchRow(stringResource(R.string.settings_hide_detail_bar), stringResource(R.string.settings_hide_detail_bar_sub), prefs.hideDetailBar) { v -> c.settings.update { it.copy(hideDetailBar = v) } }
            SwitchRow(stringResource(R.string.settings_app_lock), stringResource(R.string.settings_app_lock_sub), prefs.biometricLock) { v ->
                if (v && !dev.danzel.paperdroid.AppLock.isAvailable(ctx)) {
                    c.messages.show(dev.danzel.paperdroid.str(R.string.settings_app_lock_unavailable))
                } else {
                    c.settings.update { it.copy(biometricLock = v) }
                    if (!v) c.appLock.disable()
                }
            }
            SwitchRow(stringResource(R.string.settings_intent_upload), stringResource(R.string.settings_intent_upload_sub), prefs.intentUpload) { v ->
                c.settings.update { it.copy(intentUpload = v) }
            }
            NavRow(stringResource(R.string.settings_filter_bar), Icons.Default.ViewList, null, nav.filterBar)
            // Per-app language lives in the system settings from Android 13 on (generated locale config).
            if (android.os.Build.VERSION.SDK_INT >= 33) NavRow(stringResource(R.string.settings_language), Icons.Default.Language, java.util.Locale.getDefault().displayLanguage) {
                runCatching {
                    ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_LOCALE_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null)))
                }
            }

            SectionHeader(stringResource(R.string.settings_security_storage))
            NavRow(stringResource(R.string.settings_identities), Icons.Default.Key, null, nav.identities)
            NavRow(stringResource(R.string.settings_storage), Icons.Default.Storage, null, nav.storage)

            SectionHeader(stringResource(R.string.settings_about))
            ListItem(headlineContent = { Text("Paper Droid ${BuildConfig.VERSION_NAME}") }, supportingContent = { Text(stringResource(R.string.settings_about_sub)) },
                leadingContent = { Icon(Icons.Default.Info, null) })
            NavRow(stringResource(R.string.settings_whats_new), Icons.Default.NewReleases) { releaseNotes = true }
            NavRow(stringResource(R.string.settings_logs), Icons.Default.Terminal, stringResource(R.string.settings_logs_sub), nav.logs)
            NavRow(stringResource(R.string.settings_help), Icons.AutoMirrored.Filled.HelpOutline, null) { openUrl(ctx, dev.danzel.paperdroid.Help.TROUBLESHOOTING) }
            HorizontalDivider()
            ListItem(headlineContent = { Text(stringResource(R.string.settings_no_tracking)) }, supportingContent = { Text(stringResource(R.string.settings_no_tracking_sub)) },
                leadingContent = { Icon(Icons.Default.Badge, null) })
        }
    }
    if (releaseNotes) ReleaseNotesDialog(all = true) { releaseNotes = false }
}
