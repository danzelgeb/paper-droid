package dev.danzel.paperdroid

import android.app.Application
import dev.danzel.paperdroid.data.ConnectionManager
import dev.danzel.paperdroid.data.Identities
import dev.danzel.paperdroid.data.NetworkMonitor
import dev.danzel.paperdroid.data.SecretStore
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.data.SessionRegistry
import dev.danzel.paperdroid.data.db.AppDatabase
import dev.danzel.paperdroid.network.HttpClients
import dev.danzel.paperdroid.network.LoginService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.File

/** Manual DI container, one per process. */
class AppContainer(val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = AppDatabase.open(app)
    val secrets = SecretStore(app)
    val identities = Identities(secrets, app)
    val network = NetworkMonitor(app)
    val baseHttp = HttpClients.base()
    val contentRoot = File(app.filesDir, "content")
    val settings = AppSettings(app)
    val connections = ConnectionManager(app, db, secrets, contentRoot, scope)
    val sessions = SessionRegistry(db, connections, secrets, identities, baseHttp, contentRoot, network, scope)
    val login = LoginService(baseHttp)
    val messages = Messages()
    val appLock = AppLock(settings)

    /** Files waiting for the upload form (from share intents, pickers, scanner). */
    val pendingUploads = kotlinx.coroutines.flow.MutableStateFlow<List<dev.danzel.paperdroid.ui.upload.UploadItem>>(emptyList())

    /** Filter commands from deep links, consumed by the document list. */
    val filterCommands = kotlinx.coroutines.flow.MutableSharedFlow<FilterCommand>(extraBufferCapacity = 4)

    /** OIDC redirect (x-paperless://oidc-callback?...) delivered by MainActivity. */
    val oidcCallback = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** Deep-link / quick-action routes waiting for the UI. */
    val pendingRoute = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    val activeSession: StateFlow<ServerSession?> =
        connections.active.map { it?.let(sessions::get) }.stateIn(scope, SharingStarted.Eagerly, null)
}

sealed interface FilterCommand {
    data object Clear : FilterCommand
    data object Close : FilterCommand
    data class Open(val chip: FilterChip) : FilterCommand
    data class Set(val link: dev.danzel.paperdroid.model.DeepLink.SetFilter) : FilterCommand
}
