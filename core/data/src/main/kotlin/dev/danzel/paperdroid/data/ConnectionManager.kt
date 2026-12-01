package dev.danzel.paperdroid.data

import android.content.Context
import dev.danzel.paperdroid.data.db.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.File
import java.util.UUID

/** Stored servers, active server, tokens (spec 02 §2 ConnectionManager). */
class ConnectionManager(
    context: Context,
    private val db: AppDatabase,
    private val secrets: SecretStore,
    private val contentRoot: File,
    scope: CoroutineScope,
) {
    private val prefs = context.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val _activeId = MutableStateFlow(prefs.getString("active_server", null))
    val activeId: StateFlow<String?> = _activeId.asStateFlow()

    /** null until loaded from DB. */
    val connections: StateFlow<List<Connection>?> = db.servers().observeAll()
        .map { list -> list.map(Connection::from) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    val active: StateFlow<Connection?> = combine(connections, _activeId) { list, id ->
        list?.firstOrNull { it.id == id } ?: list?.firstOrNull()
    }.stateIn(scope, SharingStarted.Eagerly, null)

    fun newId(): String = UUID.randomUUID().toString()

    fun token(id: String): String? = secrets.token(id)

    suspend fun save(c: Connection, token: String?, activate: Boolean = true) {
        secrets.setToken(c.id, token)
        db.servers().upsert(c.toEntity())
        if (activate) setActive(c.id)
    }

    suspend fun update(id: String, transform: (Connection) -> Connection) {
        val e = db.servers().get(id) ?: return
        db.servers().upsert(transform(Connection.from(e)).toEntity().copy(sortIndex = e.sortIndex))
    }

    fun setActive(id: String) {
        _activeId.value = id
        prefs.edit().putString("active_server", id).apply()
    }

    /** Disconnect: token, cache rows and files of that server (spec 01 §2). */
    suspend fun remove(id: String) {
        secrets.setToken(id, null)
        db.cache().wipeServer(id)
        db.servers().delete(id)
        File(contentRoot, id).deleteRecursively()
        if (_activeId.value == id) {
            val next = db.servers().all().firstOrNull()?.id
            _activeId.value = next
            prefs.edit().putString("active_server", next).apply()
        }
    }
}
