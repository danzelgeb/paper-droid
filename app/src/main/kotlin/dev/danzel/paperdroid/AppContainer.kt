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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
    val transferStats = dev.danzel.paperdroid.data.TransferStats(app, scope)
    val sessions = SessionRegistry(db, connections, secrets, identities, baseHttp, contentRoot, network, scope, transferStats)
    val sync = dev.danzel.paperdroid.data.sync.SyncEngine(db, connections, sessions, secrets, network, contentRoot, scope) {
        val p = settings.prefs.value
        dev.danzel.paperdroid.model.FilterState(sorting = p.defaultSorting, searchMode = p.searchMode)
    }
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

    /** Sync triggers (spec 02 §5.3): foreground, server switch, regained connectivity. */
    fun startSync() {
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) { sync.request(dev.danzel.paperdroid.data.sync.SyncTrigger.FOREGROUND) }
        })
        scope.launch {
            connections.activeId.drop(1).distinctUntilChanged().collect { id ->
                if (id != null) sync.request(dev.danzel.paperdroid.data.sync.SyncTrigger.SERVER_SWITCH, setOf(id))
            }
        }
        scope.launch { network.changes.drop(1).collect { sync.request(dev.danzel.paperdroid.data.sync.SyncTrigger.NETWORK) } }
    }
}

sealed interface FilterCommand {
    data object Clear : FilterCommand
    data object Close : FilterCommand
    data class Open(val chip: FilterChip) : FilterCommand
    data class Set(val link: dev.danzel.paperdroid.model.DeepLink.SetFilter) : FilterCommand
}
