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
import dev.danzel.paperdroid.BuildConfig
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(nav: SettingsNav) {
    val c = LocalContext.current.container
    val prefs by c.settings.prefs.collectAsStateWithLifecycle()
    val active by c.connections.active.collectAsStateWithLifecycle()
    Scaffold(topBar = {
        TopAppBar(title = { Text("Einstellungen") }, navigationIcon = { IconButton(onClick = nav.back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } })
    }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState())) {
            SectionHeader("Server")
            NavRow("Verbindungen", Icons.Default.Dns, active?.label, nav.connections)
            NavRow("Berechtigungen", Icons.Default.AdminPanelSettings, "Rechte des aktuellen Benutzers", nav.permissions)
            NavRow("Papierkorb", Icons.Default.Delete, null, nav.trash)

            SectionHeader("Organisation")
            NavRow("Tags", Icons.AutoMirrored.Filled.Label) { nav.elements(ElementKind.TAG) }
            NavRow("Korrespondenten", Icons.Default.Person) { nav.elements(ElementKind.CORRESPONDENT) }
            NavRow("Dokumenttypen", Icons.Default.Description) { nav.elements(ElementKind.DOCUMENT_TYPE) }
            NavRow("Speicherpfade", Icons.Default.Folder) { nav.elements(ElementKind.STORAGE_PATH) }
            NavRow("Gespeicherte Ansichten", Icons.Default.ViewList) { nav.elements(ElementKind.SAVED_VIEW) }
            NavRow("Custom Fields", Icons.Default.TextFields) { nav.elements(ElementKind.CUSTOM_FIELD) }

            SectionHeader("Präferenzen")
            ChoiceRow("Standard-Sortierung", prefs.sortField, SortField.KNOWN.filter { it != SortField.SCORE }.map { it to it.label() }) { f -> c.settings.update { it.copy(sortField = f) } }
            ChoiceRow("Sortierreihenfolge", prefs.sortDescending, listOf(true to "Absteigend", false to "Aufsteigend")) { d -> c.settings.update { it.copy(sortDescending = d) } }
            ChoiceRow("Standard-Suchmodus", prefs.searchMode, listOf(SearchMode.TITLE to "Titel", SearchMode.TITLE_CONTENT to "Titel & Inhalt", SearchMode.ADVANCED to "Erweitert")) { m ->
                c.settings.update { it.copy(searchMode = m) }
            }
            SwitchRow("Löschen bestätigen", checked = prefs.confirmDelete) { v -> c.settings.update { it.copy(confirmDelete = v) } }
            SwitchRow("Detail-Leiste ausblenden", "Metadatenleiste im Dokument standardmäßig eingeklappt", prefs.hideDetailBar) { v -> c.settings.update { it.copy(hideDetailBar = v) } }
            val ctx = LocalContext.current
            SwitchRow("App-Sperre", "Biometrie/Geräte-PIN beim Öffnen und nach Rückkehr", prefs.biometricLock) { v ->
                if (v && !dev.danzel.paperdroid.AppLock.isAvailable(ctx)) {
                    c.messages.show("Keine Displaysperre oder Biometrie eingerichtet")
                } else {
                    c.settings.update { it.copy(biometricLock = v) }
                    if (!v) c.appLock.disable()
                }
            }
            SwitchRow("Upload per Intent", "Automatisierungs-Apps (z. B. Tasker) dürfen ohne Rückfrage hochladen: dev.danzel.paperdroid.action.UPLOAD", prefs.intentUpload) { v ->
                c.settings.update { it.copy(intentUpload = v) }
            }
            NavRow("Filterleiste anpassen", Icons.Default.ViewList, null, nav.filterBar)

            SectionHeader("Sicherheit & Speicher")
            NavRow("Client-Zertifikate (mTLS)", Icons.Default.Key, null, nav.identities)
            NavRow("Speicher & Cache", Icons.Default.Storage, null, nav.storage)

            SectionHeader("Über")
            ListItem(headlineContent = { Text("Paper Droid ${BuildConfig.VERSION_NAME}") }, supportingContent = { Text("Android-Client für Paperless-ngx") },
                leadingContent = { Icon(Icons.Default.Info, null) })
            HorizontalDivider()
            ListItem(headlineContent = { Text("Keine Analyse, kein Tracking") }, supportingContent = { Text("Die App spricht ausschließlich mit deinen Paperless-Servern.") },
                leadingContent = { Icon(Icons.Default.Badge, null) })
        }
    }
}
