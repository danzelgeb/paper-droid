package dev.danzel.paperdroid.data.sync


import dev.danzel.paperdroid.data.AppLog
import dev.danzel.paperdroid.data.AuthMethod
import dev.danzel.paperdroid.data.Connection
import dev.danzel.paperdroid.data.ConnectionManager
import dev.danzel.paperdroid.data.FileKind
import dev.danzel.paperdroid.data.NetworkMonitor
import dev.danzel.paperdroid.data.OfflineMode
import dev.danzel.paperdroid.data.SecretStore
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.data.SessionRegistry
import dev.danzel.paperdroid.data.db.AppDatabase
import dev.danzel.paperdroid.data.db.SyncErrorEntity
import dev.danzel.paperdroid.data.db.SyncStateEntity
import dev.danzel.paperdroid.model.Document
import dev.danzel.paperdroid.model.FilterState
import dev.danzel.paperdroid.model.SavedView
import dev.danzel.paperdroid.model.SortField
import dev.danzel.paperdroid.network.RequestError
import dev.danzel.paperdroid.network.TransferCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId

enum class SyncTrigger { START, FOREGROUND, SERVER_SWITCH, PULL_TO_REFRESH, NETWORK, BACKGROUND, BACKGROUND_FULL, SETTINGS, NEW_SERVER }

/** Live progress of one server's sync (spec 01 §8.2 status display). */
data class SyncProgress(
    val running: Boolean = false,
    val phase: SyncPhase? = null,
    val done: Int = 0,
    val total: Int = 0,
)

/**
 * Offline sync (spec 02 §5): plans rounds with [SyncPlan] and runs the phases
 * elements → reconcile → seed → fill → files per server, then storage maintenance.
 */
class SyncEngine(
    private val db: AppDatabase,
    private val connections: ConnectionManager,
    private val sessions: SessionRegistry,
    private val secrets: SecretStore,
    private val network: NetworkMonitor,
    private val contentRoot: File,
    private val scope: CoroutineScope,
    /** The default document list (sorting from the user's preferences). */
    private val defaultFilter: () -> FilterState,
) {
    private val cache = db.cache()
    private val mutex = Mutex()
    private val _progress = MutableStateFlow<Map<String, SyncProgress>>(emptyMap())
    val progress: StateFlow<Map<String, SyncProgress>> = _progress.asStateFlow()
    @Volatile private var lastRepairAt = 0L

    fun observeState(serverId: String) = cache.observeSyncState(serverId)
    fun observeErrors(serverId: String) = cache.observeSyncErrors(serverId)

    /** Fire-and-forget round on the app scope. */
    fun request(trigger: SyncTrigger, forced: Set<String> = emptySet(), full: Boolean = false): Job =
        scope.launch { runCatching { sync(trigger, forced, full) }.onFailure { if (it is CancellationException) throw it; AppLog.w(TAG, "sync failed", it) } }

    fun linkCost(): LinkCost {
        val s = network.current()
        return when {
            !s.online -> LinkCost.OFFLINE
            s.dataSaver -> LinkCost.LOW_DATA
            s.metered -> LinkCost.METERED
            else -> LinkCost.UNMETERED
        }
    }

    private fun credential(c: Connection) = when {
        c.authMethod == AuthMethod.NONE -> Credential.PRESENT
        secrets.token(c.id) != null -> Credential.PRESENT
        secrets.hasToken(c.id) -> Credential.UNREADABLE
        else -> Credential.MISSING
    }

    /** One sync round over all servers; returns false if any server failed. */
    suspend fun sync(trigger: SyncTrigger, forced: Set<String> = emptySet(), full: Boolean = false): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            // read the DB directly: the connections StateFlow can lag right after a settings change
            val conns = db.servers().all().map(Connection::from)
            val now = System.currentTimeMillis()
            val snaps = conns.map { c ->
                val st = cache.syncState(c.id)
                ServerSnapshot(
                    c.id, credential(c), c.offlineMode, c.syncOverCellular, st?.lastSweepAt,
                    fillDue = (st?.libraryCoverageAt ?: 0) < now - DAY,
                )
            }
            val plan = SyncPlan.plan(snaps, now, linkCost(), forced, full)
            AppLog.i(TAG, "sync $trigger: ${plan.size} server(s)")
            var ok = true
            for (p in plan) {
                val conn = conns.first { it.id == p.serverId }
                when (p) {
                    is PlannedSync.MarkNeedsAuth -> if (!conn.needsAuth) connections.update(conn.id) { it.copy(needsAuth = true) }
                    is PlannedSync.Run -> ok = runServer(conn, p.phases) && ok
                }
            }
            maintenance(conns)
            ok
        }
    }

    // ------------------------------------------------------------------ per server

    private fun report(id: String, f: (SyncProgress) -> SyncProgress) = _progress.update { it + (id to f(it[id] ?: SyncProgress())) }

    private suspend fun runServer(conn: Connection, phases: List<SyncPhase>): Boolean {
        val s = sessions.get(conn)
        var state = cache.syncState(conn.id) ?: SyncStateEntity(conn.id)
        var ok = true
        report(conn.id) { SyncProgress(running = true) }
        try {
            for (phase in phases) {
                report(conn.id) { it.copy(phase = phase, done = 0, total = 0) }
                try {
                    state = when (phase) {
                        SyncPhase.ELEMENTS -> { s.refreshElements(); state }
                        SyncPhase.RECONCILE -> reconcile(s, state)
                        SyncPhase.SEED -> seed(s, state)
                        SyncPhase.FILL -> fill(s, state)
                        SyncPhase.FILES -> { files(s, conn); state }
                    }
                    cache.upsertSyncState(state)
                    cache.clearSyncError(conn.id, phase.name)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ok = false
                    AppLog.w(TAG, "${phase.name} failed for server ${conn.id}", e)
                    cache.upsertSyncError(SyncErrorEntity(conn.id, phase.name, e.message ?: e.javaClass.simpleName, System.currentTimeMillis()))
                    // without master data or a reachable server the later phases are pointless
                    if (phase == SyncPhase.ELEMENTS || e is RequestError.Transport || e is RequestError.Unauthorized) break
                }
            }
            val now = System.currentTimeMillis()
            state = state.copy(lastSweepAt = now, lastSuccessfulSyncAt = if (ok) now else state.lastSuccessfulSyncAt)
            cache.upsertSyncState(state)
        } finally {
            report(conn.id) { SyncProgress(running = false) }
        }
        return ok
    }

    private fun viewFilter(v: SavedView) = FilterState.fromRules(v.filterRules, v.sortField ?: SortField.CREATED.raw, v.sortReverse, v.id)

    /** Lists the sync keeps complete: default list + every saved view. */
    private suspend fun syncedLists(s: ServerSession): List<Pair<String, List<Pair<String, String>>>> {
        val views = s.savedViews.first()
        return (listOf(defaultFilter()) + views.map(::viewFilter)).map { s.queryKey(it) to s.listParams(it) }
    }

    private suspend fun reconcile(s: ServerSession, state0: SyncStateEntity): SyncStateEntity {
        var state = state0
        // 1. deletions: Paperless has no delete feed, so compare complete id sets
        val remote = s.fetchIds(listOf("ordering" to "id")).toHashSet()
        val local = cache.documentIds(s.id)
        val gone = local.filter { it !in remote }
        report(s.id) { it.copy(total = gone.size) }
        gone.forEach { cache.deleteDocument(s.id, it) }

        // 2. delta since the watermark, page by page so it can resume after interruption
        val watermark = state.deltaWatermark ?: cache.newestModified(s.id)
        if (watermark != null) {
            val since = Instant.ofEpochMilli(watermark - DAY).atZone(ZoneId.systemDefault()).toLocalDate()
            var url: okhttp3.HttpUrl? = s.api.documentsUrl(listOf("modified__date__gt" to since.toString()), 1, ServerSession.PAGE_SIZE, "modified,id")
            var mark: Long = watermark
            while (url != null) {
                val started = System.currentTimeMillis()
                val page = s.api.documents(url)
                s.storeListDocuments(page.results, started)
                page.results.mapNotNull { it.modified?.toEpochMilli() }.maxOrNull()?.let { m -> if (m > mark) mark = m }
                state = state.copy(deltaWatermark = mark)
                cache.upsertSyncState(state)
                report(s.id) { it.copy(done = it.done + page.results.size, total = page.count) }
                url = s.client.fixNext(page.next)
            }
        }

        // 3. membership of the synced lists and of other cached lists, then keep-offline views
        val synced = syncedLists(s)
        val others = s.cachedLists().filter { (k, _) -> synced.none { it.first == k } }
        val all = synced + others
        report(s.id) { it.copy(done = 0, total = all.size) }
        for ((key, params) in all) {
            try {
                s.refreshMembership(key, params)
                cache.clearSyncError(s.id, "query:$key")
            } catch (e: RequestError.Transport) {
                throw e
            } catch (e: Exception) {
                cache.upsertSyncError(SyncErrorEntity(s.id, "query:$key", e.message ?: e.javaClass.simpleName, System.currentTimeMillis()))
            }
            report(s.id) { it.copy(done = it.done + 1) }
        }
        val views = s.savedViews.first().associateBy { it.id }
        for (viewId in s.keptViewIds()) {
            val v = views[viewId] ?: continue
            val f = viewFilter(v)
            val ids = s.fetchIds(s.listParams(f))
            s.fillMissing(ids)
            s.replaceKeptForView(viewId, ids)
        }
        s.fillMissing(s.keptDocumentIds())
        return state.copy(lastReconcileAt = System.currentTimeMillis())
    }

    /** Pages through the default list once so every document row exists (both modes). */
    private suspend fun seed(s: ServerSession, state: SyncStateEntity): SyncStateEntity {
        if (state.seededAt != null) return state
        val f = defaultFilter()
        paginate(s, s.queryKey(f), s.listParams(f))
        return state.copy(seededAt = System.currentTimeMillis(), deltaWatermark = state.deltaWatermark ?: cache.newestModified(s.id))
    }

    private suspend fun paginate(s: ServerSession, key: String, params: List<Pair<String, String>>) {
        var page = 1
        while (true) {
            val docs = s.loadPage(key, params, page)
            report(s.id) { it.copy(done = it.done + docs.size) }
            if (docs.size < ServerSession.PAGE_SIZE) break
            page++
        }
    }

    /** Whole library: every list, notes, file metadata and full texts (spec 02 §5.1 fill). */
    private suspend fun fill(s: ServerSession, state: SyncStateEntity): SyncStateEntity = coroutineScope {
        for ((key, params) in syncedLists(s)) paginate(s, key, params)

        val docs = s.allCachedDocuments()
        val gate = Semaphore(4)
        report(s.id) { it.copy(done = 0, total = docs.size) }
        docs.map { d ->
            async {
                gate.withPermit {
                    if (d.notesCount > 0 && !s.hasCachedNotes(d.id)) runCatching { s.refreshNotes(d.id) }
                    if (s.cachedMetadata(d.currentVersionId) == null) runCatching { s.refreshMetadata(d.id, d.currentVersionId) }
                    report(s.id) { it.copy(done = it.done + 1) }
                }
            }
        }.awaitAll()

        // full texts in batches, newest first
        val missing = docs.filter { it.content == null }.map { it.id }
        report(s.id) { it.copy(done = 0, total = missing.size) }
        for (batch in missing.chunked(50)) {
            val url = s.api.documentsUrl(listOf("id__in" to batch.joinToString(",")), 1, batch.size, fields = "id,modified,versions,content")
            for (d in s.api.documents(url).results) d.content?.let { s.storeContent(d.id, it) }
            report(s.id) { it.copy(done = it.done + batch.size) }
        }
        state.copy(libraryCoverageAt = System.currentTimeMillis())
    }

    /** Archive files: kept-offline always, the whole library only when allowed (spec 02 §5.1 files). */
    private suspend fun files(s: ServerSession, conn: Connection) {
        val link = linkCost()
        val library = conn.offlineMode == OfflineMode.LIBRARY && (link == LinkCost.UNMETERED || conn.syncOverCellular)
        val kept = s.keptDocumentIds().toSet()
        val docs = s.allCachedDocuments().filter { library || it.id in kept }
        val todo = docs.filter { !s.hasFreshFile(it) }
        report(s.id) { it.copy(done = 0, total = todo.size) }
        for (d in todo) {
            if (contentRoot.usableSpace < MIN_FREE_BYTES) throw IllegalStateException("Low storage – downloads paused")
            val l = linkCost()
            if (l == LinkCost.OFFLINE || l == LinkCost.LOW_DATA) break
            if (d.id !in kept && l == LinkCost.METERED && !conn.syncOverCellular) continue // kept files still download
            s.documentFile(d, FileKind.ARCHIVE, TransferCategory.BACKGROUND)
            report(s.id) { it.copy(done = it.done + 1) }
        }
    }

    // ------------------------------------------------------------------ mode switch

    /** Switching to "recently viewed" drops library files that were only kept for the library (spec 01 §8.2). */
    suspend fun setOfflineMode(serverId: String, mode: OfflineMode) = withContext(Dispatchers.IO) {
        connections.update(serverId) { it.copy(offlineMode = mode) }
        if (mode == OfflineMode.RECENT) {
            for (f in cache.unkeptFiles(serverId)) File(File(contentRoot, serverId), "${f.versionId}-${f.kind.lowercase()}").delete()
            cache.deleteUnkeptFiles(serverId)
            cache.syncState(serverId)?.let { cache.upsertSyncState(it.copy(libraryCoverageAt = null)) }
        } else request(SyncTrigger.SETTINGS, setOf(serverId), full = true)
    }

    // ------------------------------------------------------------------ maintenance (spec 02 §5.5)

    private suspend fun maintenance(conns: List<Connection>) {
        val now = System.currentTimeMillis()
        cache.pruneDeleteLog(now - HOUR)
        for (c in conns) runCatching {
            val s = sessions.get(c)
            val protected = syncedLists(s).map { it.first }.toSet()
            val metas = cache.allMeta(c.id)
            // ad-hoc lists: keep the 20 most recently viewed
            metas.filter { it.queryKey !in protected }.sortedByDescending { it.viewedAt }.drop(MAX_ADHOC)
                .forEach { cache.dropQuery(c.id, it.queryKey) }
            // "recently viewed": shorten long lists nobody looked at for a week
            if (c.offlineMode == OfflineMode.RECENT) metas.filter { it.viewedAt < now - WEEK && it.totalCount > ServerSession.PAGE_SIZE }
                .forEach { cache.trimOrder(c.id, it.queryKey, ServerSession.PAGE_SIZE) }
            cache.deleteOrphans(c.id, now - HOUR)
        }.onFailure { AppLog.w(TAG, "maintenance failed for ${c.id}", it) }
        if (now - lastRepairAt > HOUR) {
            lastRepairAt = now
            runCatching { repairWalk(now) }.onFailure { AppLog.w(TAG, "repair walk failed", it) }
        }
    }

    /** Files without index row (older than 1 h) are deleted; index rows without file are dropped. */
    private suspend fun repairWalk(now: Long) {
        val rows = cache.allFiles()
        val indexed = rows.map { File(File(contentRoot, it.serverId), "${it.versionId}-${it.kind.lowercase()}").path }.toHashSet()
        contentRoot.listFiles()?.forEach { dir ->
            dir.listFiles()?.forEach { f -> if (f.path !in indexed && now - f.lastModified() > HOUR) f.delete() }
        }
        for (r in rows) {
            if (!File(File(contentRoot, r.serverId), "${r.versionId}-${r.kind.lowercase()}").exists()) cache.deleteFile(r.serverId, r.versionId, r.kind)
        }
    }

    companion object {
        private const val TAG = "SyncEngine"
        const val HOUR = 3_600_000L
        const val DAY = 24 * HOUR
        const val WEEK = 7 * DAY
        const val MAX_ADHOC = 20
        const val MIN_FREE_BYTES = 500L * 1024 * 1024
    }
}
