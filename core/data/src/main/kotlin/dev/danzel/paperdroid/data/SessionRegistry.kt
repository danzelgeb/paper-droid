package dev.danzel.paperdroid.data

import dev.danzel.paperdroid.data.db.AppDatabase
import kotlinx.coroutines.CoroutineScope
import okhttp3.OkHttpClient
import java.io.File

/** One lazily-built [ServerSession] per server; rebuilt when its connection settings change. */
class SessionRegistry(
    private val db: AppDatabase,
    private val connections: ConnectionManager,
    private val secrets: SecretStore,
    private val identities: Identities,
    private val baseHttp: OkHttpClient,
    private val contentRoot: File,
    private val network: NetworkMonitor,
    private val scope: CoroutineScope,
    private val transfer: dev.danzel.paperdroid.network.TransferListener? = null,
) {
    private val sessions = mutableMapOf<String, Pair<String, ServerSession>>()

    /** Config fingerprint; version/user changes don't require a new session. */
    private fun fingerprint(c: Connection) = listOf(c.url, c.extraHeaders, c.identityName, secrets.token(c.id)).toString()

    @Synchronized fun get(c: Connection): ServerSession {
        val fp = fingerprint(c)
        sessions[c.id]?.let { (f, s) -> if (f == fp) return s }
        val s = ServerSession(
            connection = c,
            token = secrets.token(c.id),
            baseHttp = baseHttp,
            keyManager = c.identityName?.let(identities::keyManager),
            db = db,
            contentRoot = contentRoot,
            network = network,
            connections = connections,
            scope = scope,
            transfer = transfer,
        )
        sessions[c.id] = fp to s
        return s
    }

    @Synchronized fun drop(id: String) { sessions.remove(id) }
}
