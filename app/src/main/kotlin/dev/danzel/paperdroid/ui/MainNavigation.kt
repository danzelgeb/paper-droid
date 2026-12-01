package dev.danzel.paperdroid.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.model.PermissionOp
import dev.danzel.paperdroid.model.PermissionResource
import dev.danzel.paperdroid.ui.detail.DocumentDetailScreen
import dev.danzel.paperdroid.ui.documents.DocumentsNav
import dev.danzel.paperdroid.ui.documents.DocumentsScreen
import dev.danzel.paperdroid.ui.login.LoginScreen
import dev.danzel.paperdroid.ui.tasks.TasksIndicator
import dev.danzel.paperdroid.ui.tasks.TasksScreen
import dev.danzel.paperdroid.ui.upload.AddMenu
import dev.danzel.paperdroid.ui.upload.UploadScreen
import dev.danzel.paperdroid.network.ElementKind
import dev.danzel.paperdroid.ui.settings.ConnectionsScreen
import dev.danzel.paperdroid.ui.settings.ElementEditScreen
import dev.danzel.paperdroid.ui.settings.ElementsScreen
import dev.danzel.paperdroid.ui.settings.FilterBarConfigScreen
import dev.danzel.paperdroid.ui.settings.IdentitiesScreen
import dev.danzel.paperdroid.ui.settings.PermissionsScreen
import dev.danzel.paperdroid.ui.settings.SettingsNav
import dev.danzel.paperdroid.ui.settings.SettingsScreen
import dev.danzel.paperdroid.ui.settings.StorageScreen
import dev.danzel.paperdroid.ui.settings.TrashScreen
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

object Routes {
    @Serializable data object Documents
    @Serializable data class DocumentDetail(val id: Int, val edit: String? = null)
    @Serializable data object AddServer
    @Serializable data class Reauth(val serverId: String)
    @Serializable data object Upload
    @Serializable data object Tasks
    @Serializable data object Settings
    @Serializable data object Connections
    @Serializable data class Elements(val kind: String)
    @Serializable data class ElementEdit(val kind: String, val id: Int = -1)
    @Serializable data object Trash
    @Serializable data object Permissions
    @Serializable data object Identities
    @Serializable data object FilterBarConfig
    @Serializable data object Storage
}

@Composable
private fun WithSession(content: @Composable (ServerSession) -> Unit) {
    val container = LocalContainer.current
    val session by container.activeSession.collectAsStateWithLifecycle()
    session?.let { key(it) { content(it) } }
}

@Composable
fun MainNavigation() {
    val nav = rememberNavController()
    val container = LocalContainer.current
    val pending by container.pendingUploads.collectAsStateWithLifecycle()
    var scanRequested by remember { mutableStateOf(false) }

    LaunchedEffect(pending) { if (pending.isNotEmpty()) nav.navigate(Routes.Upload) { launchSingleTop = true } }
    LaunchedEffect(Unit) {
        container.pendingRoute.collect { url ->
            if (url == null) return@collect
            container.pendingRoute.value = null
            handleDeepLink(url, nav, container) { scanRequested = true }
        }
    }

    NavHost(nav, startDestination = Routes.Documents) {
        composable<Routes.Documents> {
            WithSession { s ->
                val canAdd by s.permissions.map { it.test(PermissionOp.ADD, PermissionResource.DOCUMENT) }.collectAsStateWithLifecycle(true)
                DocumentsScreen(s, DocumentsNav(
                    openDocument = { nav.navigate(Routes.DocumentDetail(it)) },
                    openSettings = { nav.navigate(Routes.Settings) },
                    addServer = { nav.navigate(Routes.AddServer) },
                    reauth = { nav.navigate(Routes.Reauth(it)) },
                    toolbarActions = { session ->
                        TasksIndicator(session) { nav.navigate(Routes.Tasks) }
                        AddMenu(canAdd, null, scanRequested) { scanRequested = false }
                    },
                    detailPane = { id, close ->
                        key(id) { DocumentDetailScreen(s, id, onBack = close, onOpenDocument = { nav.navigate(Routes.DocumentDetail(it)) }, isPane = true) }
                    },
                ))
            }
        }
        composable<Routes.DocumentDetail> { e ->
            val r = e.toRoute<Routes.DocumentDetail>()
            WithSession { s ->
                DocumentDetailScreen(
                    s, r.id, onBack = { nav.popBackStack() }, onOpenDocument = { nav.navigate(Routes.DocumentDetail(it)) },
                    initialEdit = r.edit?.let { n -> dev.danzel.paperdroid.ui.detail.EditField.entries.firstOrNull { it.name.equals(n, true) } },
                )
            }
        }
        composable<Routes.Upload> {
            WithSession { s ->
                val items = remember { container.pendingUploads.value }
                if (items.isEmpty()) LaunchedEffect(Unit) { nav.popBackStack() }
                else UploadScreen(s, items) { container.pendingUploads.value = emptyList(); nav.popBackStack() }
            }
        }
        composable<Routes.Tasks> {
            WithSession { s -> TasksScreen(s, { nav.popBackStack() }) { nav.navigate(Routes.DocumentDetail(it)) } }
        }
        composable<Routes.Settings> {
            SettingsScreen(SettingsNav(
                back = { nav.popBackStack() },
                connections = { nav.navigate(Routes.Connections) },
                elements = { nav.navigate(Routes.Elements(it.name)) },
                trash = { nav.navigate(Routes.Trash) },
                permissions = { nav.navigate(Routes.Permissions) },
                identities = { nav.navigate(Routes.Identities) },
                filterBar = { nav.navigate(Routes.FilterBarConfig) },
                storage = { nav.navigate(Routes.Storage) },
            ))
        }
        composable<Routes.Connections> { ConnectionsScreen({ nav.popBackStack() }, { nav.navigate(Routes.AddServer) }) { nav.navigate(Routes.Reauth(it)) } }
        composable<Routes.Elements> { e ->
            val kind = ElementKind.valueOf(e.toRoute<Routes.Elements>().kind)
            WithSession { s -> ElementsScreen(s, kind, { nav.popBackStack() }) { id -> nav.navigate(Routes.ElementEdit(kind.name, id ?: -1)) } }
        }
        composable<Routes.ElementEdit> { e ->
            val r = e.toRoute<Routes.ElementEdit>()
            WithSession { s -> ElementEditScreen(s, ElementKind.valueOf(r.kind), r.id.takeIf { it >= 0 }) { nav.popBackStack() } }
        }
        composable<Routes.Trash> { WithSession { s -> TrashScreen(s) { nav.popBackStack() } } }
        composable<Routes.Permissions> { WithSession { s -> PermissionsScreen(s) { nav.popBackStack() } } }
        composable<Routes.Identities> { IdentitiesScreen { nav.popBackStack() } }
        composable<Routes.FilterBarConfig> { FilterBarConfigScreen { nav.popBackStack() } }
        composable<Routes.Storage> { StorageScreen { nav.popBackStack() } }
        composable<Routes.AddServer> { LoginScreen(onDone = { nav.popBackStack() }, onBack = { nav.popBackStack() }) }
        composable<Routes.Reauth> { e ->
            val r = e.toRoute<Routes.Reauth>()
            LoginScreen(reauthId = r.serverId, onDone = { nav.popBackStack() }, onBack = { nav.popBackStack() })
        }
    }
}

/** Minimal router; full deep-link support follows in the integrations phase. */
fun handleDeepLink(url: String, nav: NavHostController, container: dev.danzel.paperdroid.AppContainer, onScan: () -> Unit) {
    if (url.startsWith("x-paperless://v1/scan")) onScan()
}
