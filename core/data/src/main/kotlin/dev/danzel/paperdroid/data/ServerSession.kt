package dev.danzel.paperdroid.data


import dev.danzel.paperdroid.data.db.AppDatabase
import dev.danzel.paperdroid.data.db.DocumentEntity
import dev.danzel.paperdroid.data.db.ElementEntity
import dev.danzel.paperdroid.data.db.FileEntity
import dev.danzel.paperdroid.data.db.KeptOfflineEntity
import dev.danzel.paperdroid.data.db.KeptOfflineViewEntity
import dev.danzel.paperdroid.data.db.NotesEntity
import dev.danzel.paperdroid.data.db.SingletonEntity
import dev.danzel.paperdroid.model.Correspondent
import dev.danzel.paperdroid.model.CustomField
import dev.danzel.paperdroid.model.Document
import dev.danzel.paperdroid.model.DocumentMetadata
import dev.danzel.paperdroid.model.LocalFilter
import dev.danzel.paperdroid.model.DocumentType
import dev.danzel.paperdroid.model.FilterState
import dev.danzel.paperdroid.model.Note
import dev.danzel.paperdroid.model.PaperlessJson
import dev.danzel.paperdroid.model.PermissionOp
import dev.danzel.paperdroid.model.PermissionResource
import dev.danzel.paperdroid.model.Permissions
import dev.danzel.paperdroid.model.RuleQuery
import dev.danzel.paperdroid.model.SavedView
import dev.danzel.paperdroid.model.ServerConfiguration
import dev.danzel.paperdroid.model.StoragePath
import dev.danzel.paperdroid.model.Tag
import dev.danzel.paperdroid.model.UiSettingsResponse
import dev.danzel.paperdroid.model.User
import dev.danzel.paperdroid.model.UserGroup
import dev.danzel.paperdroid.model.UserPermissions
import dev.danzel.paperdroid.network.ConnectionConfig
import dev.danzel.paperdroid.network.DownloadResult
import dev.danzel.paperdroid.network.ElementKind
import dev.danzel.paperdroid.network.HttpClients
import dev.danzel.paperdroid.network.KnownVersions
import dev.danzel.paperdroid.network.PaperlessApi
import dev.danzel.paperdroid.network.PaperlessClient
import dev.danzel.paperdroid.network.RequestError
import dev.danzel.paperdroid.network.TransferCategory
import dev.danzel.paperdroid.network.TransferListener
import dev.danzel.paperdroid.network.UploadRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import okhttp3.OkHttpClient
import java.io.File
import javax.net.ssl.X509KeyManager

/** Snapshot of a cached document list: [items] aligned to positions (null = placeholder). */
data class ListSnapshot(val items: List<Document?>, val total: Int?, val filledAt: Long?) {
    val loadedCount get() = items.count { it != null }
    val complete get() = total != null && items.size >= total && items.none { it == null }
}

enum class FileKind { ARCHIVE, ORIGINAL }

/**
 * Everything for one server: API client + caching repository (spec 02 §1/§4). Reads come from the
 * Room cache (UI observes it), network results are written into it. Writes go to the server first.
 */
class ServerSession(
    val connection: Connection,
    token: String?,
    baseHttp: OkHttpClient,
    keyManager: X509KeyManager?,
    private val db: AppDatabase,
    private val contentRoot: File,
    private val network: NetworkMonitor,
    private val connections: ConnectionManager,
    private val scope: CoroutineScope,
    transfer: TransferListener? = null,
    private val fileBudgetBytes: Long = 500L * 1024 * 1024,
) {
    val id: String = connection.id
    private val cache = db.cache()
    private val json = PaperlessJson

    val http: OkHttpClient = HttpClients.forConnection(baseHttp, keyManager, null).newBuilder().addInterceptor(AppLog.httpInterceptor).build()

    val client = PaperlessClient(
        ConnectionConfig(connection.url, token, connection.extraHeaders.map { it.key to it.value }),
        http,
        KnownVersions(connection.apiVersion, connection.backendVersion),
        isOnline = { network.isOnline },
        transfer = transfer,
        onVersionsChanged = { v ->
            scope.launch { connections.update(id) { it.copy(apiVersion = v.api, backendVersion = v.backend) } }
        },
        onUnauthorized = { scope.launch { connections.update(id) { it.copy(needsAuth = true) } } },
    )
    val api = PaperlessApi(client)

    // ------------------------------------------------------------------ master data (observed)

    private fun <T> elements(kind: ElementKind, ser: KSerializer<T>): Flow<List<T>> =
        cache.observeElements(id, kind.name)
            .map { rows -> rows.sortedBy { it.name.lowercase() }.mapNotNull { runCatching { json.decodeFromString(ser, it.data) }.getOrNull() } }
            .flowOn(Dispatchers.Default)

    val tags = elements(ElementKind.TAG, Tag.serializer())
    val correspondents = elements(ElementKind.CORRESPONDENT, Correspondent.serializer())
    val documentTypes = elements(ElementKind.DOCUMENT_TYPE, DocumentType.serializer())
    val storagePaths = elements(ElementKind.STORAGE_PATH, StoragePath.serializer())
    val savedViews = elements(ElementKind.SAVED_VIEW, SavedView.serializer())
    val customFields = elements(ElementKind.CUSTOM_FIELD, CustomField.serializer())
    val users = elements(ElementKind.USER, User.serializer())
    val groups = elements(ElementKind.GROUP, UserGroup.serializer())

    val uiSettings: Flow<UiSettingsResponse?> = cache.observeSingleton(id, "ui_settings").distinctUntilChanged()
        .map { s -> s?.let { runCatching { json.decodeFromString(UiSettingsResponse.serializer(), it) }.getOrNull() } }
        .flowOn(Dispatchers.Default)

    /** Offline / not loaded yet → assume permissions (spec 03 §7). */
    val permissions: Flow<UserPermissions> = uiSettings.map { it?.userPermissions ?: UserPermissions.ALL }

    val serverConfig: Flow<ServerConfiguration?> = cache.observeSingleton(id, "config")
        .map { s -> s?.let { runCatching { json.decodeFromString(ServerConfiguration.serializer(), it) }.getOrNull() } }

    private val _lastError = MutableStateFlow<Throwable?>(null)
    /** Last failure of a background refresh (for the connection banner). */
    val lastError: StateFlow<Throwable?> = _lastError

    private val elementsMutex = Mutex()

    /** Sync phase "elements" (spec 02 §5.1): UI settings, then every collection the user may view. */
    suspend fun refreshElements() = elementsMutex.withLock {
        try {
            val ui = api.uiSettings()
            cache.upsertSingleton(SingletonEntity(id, "ui_settings", json.encodeToString(UiSettingsResponse.serializer(), ui)))
            if (ui.user != connection.user) connections.update(id) { it.copy(user = ui.user, needsAuth = false) }
            val perms = ui.userPermissions
            suspend fun <T> load(kind: ElementKind, res: PermissionResource, ser: KSerializer<T>, fetch: suspend () -> List<T>, idOf: (T) -> Int, nameOf: (T) -> String) {
                if (!perms.test(PermissionOp.VIEW, res)) return
                val list = try { fetch() } catch (e: RequestError.Forbidden) { return }
                cache.replaceElements(id, kind.name, list.map { ElementEntity(id, kind.name, idOf(it), nameOf(it), json.encodeToString(ser, it)) })
            }
            load(ElementKind.TAG, PermissionResource.TAG, Tag.serializer(), api::tags, { it.id }, { it.name })
            load(ElementKind.CORRESPONDENT, PermissionResource.CORRESPONDENT, Correspondent.serializer(), api::correspondents, { it.id }, { it.name })
            load(ElementKind.DOCUMENT_TYPE, PermissionResource.DOCUMENT_TYPE, DocumentType.serializer(), api::documentTypes, { it.id }, { it.name })
            load(ElementKind.STORAGE_PATH, PermissionResource.STORAGE_PATH, StoragePath.serializer(), api::storagePaths, { it.id }, { it.name })
            load(ElementKind.SAVED_VIEW, PermissionResource.SAVED_VIEW, SavedView.serializer(), api::savedViews, { it.id }, { it.name })
            load(ElementKind.CUSTOM_FIELD, PermissionResource.CUSTOM_FIELD, CustomField.serializer(), api::customFields, { it.id }, { it.name })
            load(ElementKind.USER, PermissionResource.USER, User.serializer(), api::users, { it.id }, { it.username })
            load(ElementKind.GROUP, PermissionResource.GROUP, UserGroup.serializer(), api::groups, { it.id }, { it.name })
            runCatching { api.config() }.getOrNull()?.let {
                cache.upsertSingleton(SingletonEntity(id, "config", json.encodeToString(ServerConfiguration.serializer(), it)))
            }
            _lastError.value = null
        } catch (e: Exception) {
            _lastError.value = e
            throw e
        }
    }

    /** Write-through helper for master data after a successful server write. */
    suspend fun <T> cacheElement(kind: ElementKind, ser: KSerializer<T>, item: T, itemId: Int, name: String) =
        runCatching { cache.upsertElements(listOf(ElementEntity(id, kind.name, itemId, name, json.encodeToString(ser, item)))) }

    suspend fun uncacheElement(kind: ElementKind, itemId: Int) = runCatching { cache.deleteElement(id, kind.name, itemId) }

    suspend fun cacheUiSettings(ui: UiSettingsResponse) =
        cache.upsertSingleton(SingletonEntity(id, "ui_settings", json.encodeToString(UiSettingsResponse.serializer(), ui)))

    // ------------------------------------------------------------------ document lists

    /** Canonical query key: encoded params (sorted) + ordering (spec 02 §4.2). */
    fun queryParams(filter: FilterState): List<Pair<String, String>> = RuleQuery.toQuery(filter.rules(client.features))

    fun queryKey(filter: FilterState): String =
        (queryParams(filter).sortedWith(compareBy({ it.first }, { it.second })) + ("ordering" to filter.sorting.ordering()))
            .joinToString("&") { "${it.first}=${it.second}" }

    private val paramsSer = ListSerializer(ListSerializer(String.serializer()))
    fun encodeParams(params: List<Pair<String, String>>): String = json.encodeToString(paramsSer, params.map { listOf(it.first, it.second) })
    fun decodeParams(s: String): List<Pair<String, String>>? =
        runCatching { json.decodeFromString(paramsSer, s).map { it[0] to it[1] } }.getOrNull()?.takeIf { s.isNotEmpty() }

    /** Params stored with a list: filter params plus `ordering`. */
    fun listParams(filter: FilterState) = queryParams(filter) + ("ordering" to filter.sorting.ordering())

    /** Remembers that the user looked at a list (ad-hoc cleanup keeps the 20 most recent, spec 02 §5.5). */
    suspend fun markViewed(key: String) = runCatching { cache.markViewed(id, key, System.currentTimeMillis()) }

    fun observeList(key: String): Flow<ListSnapshot> =
        combine(cache.observeQuery(id, key), cache.observeMeta(id, key)) { rows, meta ->
            val size = rows.maxOfOrNull { it.position + 1 } ?: 0
            val arr = arrayOfNulls<Document>(size)
            for (r in rows) arr[r.position] = r.data?.let { decodeDoc(it) }
            ListSnapshot(arr.toList(), meta?.totalCount, meta?.filledAt)
        }.flowOn(Dispatchers.Default)

    private fun decodeDoc(s: String) = runCatching { json.decodeFromString(Document.serializer(), s) }.getOrNull()
    private fun entity(d: Document, detail: Boolean) = DocumentEntity(
        id, d.id, d.title, d.asn, d.modified?.toEpochMilli(), if (detail) System.currentTimeMillis() else null,
        json.encodeToString(Document.serializer(), if (detail) d else d.copy(content = null)),
    )

    /** Fetch one page (1-based) of a list and write it into the cache. Returns the page's documents. */
    suspend fun loadPage(filter: FilterState, page: Int, pageSize: Int = PAGE_SIZE): List<Document> =
        loadPage(queryKey(filter), listParams(filter), page, pageSize)

    /** Same as above for a stored list (params incl. `ordering`). */
    suspend fun loadPage(key: String, params: List<Pair<String, String>>, page: Int, pageSize: Int = PAGE_SIZE): List<Document> {
        val started = System.currentTimeMillis()
        val ordering = params.firstOrNull { it.first == "ordering" }?.second
        val url = api.documentsUrl(params.filter { it.first != "ordering" }, page, pageSize, ordering)
        val resp = api.documents(url)
        cache.writePage(
            id, key, (page - 1) * pageSize, listEntities(resp.results), resp.count, System.currentTimeMillis(), page == 1,
            encodeParams(params), started,
        )
        return resp.results
    }

    /** Ordered ids of a list (`fields=id`), all pages (membership sweep, spec 02 §5.1). */
    suspend fun fetchIds(params: List<Pair<String, String>>): List<Int> {
        val ordering = params.firstOrNull { it.first == "ordering" }?.second ?: "id"
        val url = api.documentsUrl(params.filter { it.first != "ordering" }, 1, ID_PAGE_SIZE, ordering, fields = "id")
        return api.all(url, Document.serializer(), "document").map { it.id }
    }

    /** Rewrites a list's order from the server's id list; missing rows show as placeholders until filled. */
    suspend fun refreshMembership(key: String, params: List<Pair<String, String>>) {
        val started = System.currentTimeMillis()
        val ids = fetchIds(params)
        cache.replaceOrder(id, key, ids, System.currentTimeMillis(), encodeParams(params), started)
    }

    /** Fills missing document rows of a list by id batches. */
    suspend fun fillMissing(ids: List<Int>) {
        val have = ids.chunked(500).flatMap { cache.documents(id, it).map { e -> e.id } }.toSet()
        for (batch in ids.filter { it !in have }.chunked(100)) {
            val started = System.currentTimeMillis()
            val docs = api.documentsByIds(batch)
            val deleted = cache.deletedSince(id, started).toSet()
            cache.upsertDocuments(listEntities(docs.filter { it.id !in deleted }))
        }
    }

    /** Writes list-level documents fetched outside a list (delta sweep); deleted ones stay deleted. */
    suspend fun storeListDocuments(docs: List<Document>, fetchStartedAt: Long) {
        val deleted = cache.deletedSince(id, fetchStartedAt).toSet()
        cache.upsertDocuments(listEntities(docs.filter { it.id !in deleted }))
    }

    /** List rows come without content: keep full text fetched earlier while the document is unchanged. */
    private suspend fun listEntities(docs: List<Document>): List<DocumentEntity> {
        val existing = docs.map { it.id }.chunked(500).flatMap { cache.documents(id, it) }.associateBy { it.id }
        return docs.map { d ->
            val old = existing[d.id]
            val oldDoc = old?.data?.let(::decodeDoc)
            val keep = if (oldDoc?.content != null && oldDoc.modified == d.modified) d.copy(content = oldDoc.content) else d.copy(content = null)
            DocumentEntity(id, d.id, d.title, d.asn, d.modified?.toEpochMilli(), old?.detailFetchedAt, json.encodeToString(Document.serializer(), keep))
        }
    }

    suspend fun allCachedDocuments(): List<Document> = withContext(Dispatchers.Default) { cache.allDocuments(id).mapNotNull { decodeDoc(it.data) } }

    /** Lists this server has cached, with their stored params. */
    suspend fun cachedLists(): List<Pair<String, List<Pair<String, String>>>> =
        cache.allMeta(id).mapNotNull { m -> decodeParams(m.paramsJson)?.let { m.queryKey to it } }

    // ------------------------------------------------------------------ single documents

    fun observeDocument(docId: Int): Flow<Document?> = cache.observeDocument(id, docId).map { it?.data?.let(::decodeDoc) }.flowOn(Dispatchers.Default)

    suspend fun cachedDocument(docId: Int): Document? = cache.document(id, docId)?.data?.let(::decodeDoc)

    /** Full fetch; 404 removes it from the cache. */
    suspend fun refreshDocument(docId: Int): Document? {
        val d = api.document(docId)
        if (d == null) cache.deleteDocument(id, docId)
        else {
            cache.upsertDocuments(listOf(entity(d, true)))
            d.inlineNotes?.let { saveNotes(docId, it) }
        }
        return d
    }

    suspend fun documentByAsn(asn: Int): Document? = api.documentByAsn(asn)?.also { cache.upsertDocuments(listEntities(listOf(it))) }

    suspend fun updateDocument(doc: Document, setPermissions: Permissions? = doc.permissions): Document {
        val updated = api.updateDocument(doc, setPermissions)
        runCatching {
            cache.upsertDocuments(listOf(entity(updated, true)))
            dropFromNonMatchingLists(updated)
        }.onFailure { AppLog.w(TAG, "cache update failed", it) }
        return updated
    }

    /** Local filter evaluation (spec 02 §4.3): an edited document leaves lists it no longer matches. */
    private suspend fun dropFromNonMatchingLists(doc: Document) {
        val inbox = inboxTagIds()
        for (key in cache.queriesContaining(id, doc.id)) {
            val params = cache.meta(id, key)?.paramsJson?.let(::decodeParams) ?: continue
            if (LocalFilter.matches(doc, params, inbox) == false) cache.removeFromQuery(id, key, doc.id)
        }
    }

    private suspend fun inboxTagIds(): Set<Int> = runCatching {
        tags.first().filter { it.isInboxTag }.map { it.id }.toSet()
    }.getOrDefault(emptySet())

    suspend fun deleteDocument(docId: Int) {
        api.deleteDocument(docId)
        runCatching { cache.deleteDocument(id, docId, logAt = System.currentTimeMillis()) }
    }

    suspend fun removeInboxTags(doc: Document, allTags: List<Tag>): Document {
        val inbox = allTags.filter { it.isInboxTag }.map { it.id }.toSet()
        return updateDocument(doc.copy(tags = doc.tags.filterNot { it in inbox }))
    }

    // ------------------------------------------------------------------ notes

    private val notesSer = ListSerializer(Note.serializer())
    fun observeNotes(docId: Int): Flow<List<Note>?> = cache.observeNotes(id, docId).map { s -> s?.let { runCatching { json.decodeFromString(notesSer, it) }.getOrNull() } }
    private suspend fun saveNotes(docId: Int, notes: List<Note>) = runCatching { cache.upsertNotes(NotesEntity(id, docId, json.encodeToString(notesSer, notes))) }
    suspend fun refreshNotes(docId: Int) = api.notes(docId).also { saveNotes(docId, it) }
    suspend fun addNote(docId: Int, text: String) = api.addNote(docId, text).also { saveNotes(docId, it) }
    suspend fun deleteNote(docId: Int, noteId: Int) = api.deleteNote(docId, noteId).also { saveNotes(docId, it) }

    // ------------------------------------------------------------------ file metadata (cached per version)

    private fun metadataKey(versionId: Int) = "metadata:$versionId"
    suspend fun cachedMetadata(versionId: Int): DocumentMetadata? = cache.singleton(id, metadataKey(versionId))
        ?.let { runCatching { json.decodeFromString(DocumentMetadata.serializer(), it) }.getOrNull() }
    suspend fun refreshMetadata(docId: Int, versionId: Int): DocumentMetadata = api.metadata(docId).also { m ->
        runCatching { cache.upsertSingleton(SingletonEntity(id, metadataKey(versionId), json.encodeToString(DocumentMetadata.serializer(), m))) }
    }

    /** Merges full text into the cached row (content fill, spec 02 §5.1). */
    suspend fun storeContent(docId: Int, content: String) {
        val row = cache.document(id, docId) ?: return
        val d = decodeDoc(row.data) ?: return
        cache.upsertDocuments(listOf(row.copy(data = json.encodeToString(Document.serializer(), d.copy(content = content)))))
    }

    suspend fun hasCachedNotes(docId: Int): Boolean = cache.notes(id, docId) != null

    // ------------------------------------------------------------------ keep offline (spec 01 §9)

    val keptIds: Flow<Set<Int>> = cache.observeKeptIds(id).map { it.toSet() }
    val keptViews: Flow<Set<Int>> = cache.observeKeptViews(id).map { it.toSet() }
    val fileDocIds: Flow<Set<Int>> = cache.observeFileDocIds(id).map { it.toSet() }

    fun observeKeptList(): Flow<ListSnapshot> = cache.observeKeptDocuments(id).map { rows ->
        val docs = rows.mapNotNull { r -> r.data?.let(::decodeDoc) }
        ListSnapshot(docs, docs.size, System.currentTimeMillis())
    }.flowOn(Dispatchers.Default)

    suspend fun keep(docId: Int, keep: Boolean) {
        if (keep) cache.insertKept(listOf(KeptOfflineEntity(id, docId, 0))) else cache.unkeepSingle(id, docId)
    }

    suspend fun keepView(viewId: Int, keep: Boolean) {
        if (keep) cache.keepView(KeptOfflineViewEntity(id, viewId)) else cache.unkeepView(id, viewId)
    }

    suspend fun keptDocumentIds(): List<Int> = cache.keptIds(id)
    suspend fun keptViewIds(): List<Int> = cache.keptViews(id)
    suspend fun replaceKeptForView(viewId: Int, ids: List<Int>) = cache.replaceKeptForView(id, viewId, ids)

    // ------------------------------------------------------------------ files (spec 02 §5.5/§5.6)

    private val downloads = mutableMapOf<String, CompletableDeferred<File>>()
    private val downloadsLock = Mutex()
    private val progressFlows = mutableMapOf<String, MutableStateFlow<Float?>>()

    fun fileFor(versionId: Int, kind: FileKind) = File(File(contentRoot, id), "$versionId-${kind.name.lowercase()}")

    /** Download progress 0..1 for an in-flight file (null = indeterminate / none). */
    fun progress(doc: Document, kind: FileKind): StateFlow<Float?> = progressFlow(doc, kind)

    private fun progressFlow(doc: Document, kind: FileKind): MutableStateFlow<Float?> =
        synchronized(progressFlows) { progressFlows.getOrPut(key(doc, kind)) { MutableStateFlow(null) } }

    private fun key(doc: Document, kind: FileKind) = "${doc.currentVersionId}-$kind-${doc.modified?.toEpochMilli()}"

    /** Returns a cached file if fresh, otherwise downloads (conditional on checksum). Shared per (file, modified). */
    suspend fun documentFile(doc: Document, kind: FileKind, category: TransferCategory = TransferCategory.DOCUMENTS): File {
        val effective = if (kind == FileKind.ARCHIVE && !doc.hasArchive) FileKind.ORIGINAL else kind
        val k = key(doc, effective)
        val (deferred, owner) = downloadsLock.withLock {
            downloads[k]?.let { it to false } ?: CompletableDeferred<File>().also { downloads[k] = it }.let { it to true }
        }
        if (!owner) return deferred.await()
        try {
            val f = fetchFile(doc, effective, category)
            deferred.complete(f)
            return f
        } catch (e: Throwable) {
            deferred.completeExceptionally(e)
            throw e
        } finally {
            downloadsLock.withLock { downloads.remove(k) }
        }
    }

    /** Cache hit check without network (spec 02 §5.6). */
    suspend fun hasFreshFile(doc: Document, kind: FileKind = FileKind.ARCHIVE): Boolean {
        val effective = if (kind == FileKind.ARCHIVE && !doc.hasArchive) FileKind.ORIGINAL else kind
        val row = cache.file(id, doc.currentVersionId, effective.name) ?: return false
        val m = doc.modified?.toEpochMilli() ?: return false
        return (row.modified ?: 0) >= m && fileFor(doc.currentVersionId, effective).exists()
    }

    private suspend fun fetchFile(doc: Document, kind: FileKind, category: TransferCategory): File = withContext(Dispatchers.IO) {
        val v = doc.currentVersionId
        val dest = fileFor(v, kind)
        val row = cache.file(id, v, kind.name)
        val now = System.currentTimeMillis()
        val docModified = doc.modified?.toEpochMilli()
        if (row != null && dest.exists() && docModified != null && (row.modified ?: 0) >= docModified) {
            if (now - row.lastAccessedAt > 60_000) cache.touchFile(id, v, kind.name, now)
            return@withContext dest
        }
        val progress = progressFlow(doc, kind)
        val result = api.download(
            api.fileUrl(doc, original = kind == FileKind.ORIGINAL),
            dest,
            etag = row?.checksum?.takeIf { dest.exists() },
            category = category,
        ) { read, total -> progress.value = if (total > 0) read.toFloat() / total else null }
        progress.value = null
        when (result) {
            DownloadResult.NotModified -> cache.upsertFile(row!!.copy(modified = docModified, storedAt = now, lastAccessedAt = now))
            is DownloadResult.Downloaded -> {
                // file first, then index row (spec 02 §5.5)
                cache.upsertFile(FileEntity(id, v, kind.name, doc.id, result.bytes, docModified, result.etag, now, now))
                evict()
            }
        }
        dest
    }

    /**
     * LRU eviction over all servers' budgeted files (kept-offline and whole-library files are exempt),
     * sparing files used in the last 5 minutes.
     */
    private suspend fun evict() {
        val candidates = cache.evictableFilesLru()
        var total = candidates.sumOf { it.size }
        if (total <= fileBudgetBytes) return
        val cutoff = System.currentTimeMillis() - 5 * 60_000
        for (f in candidates) {
            if (total <= fileBudgetBytes) break
            if (f.lastAccessedAt > cutoff) continue
            File(File(contentRoot, f.serverId), "${f.versionId}-${f.kind.lowercase()}").delete()
            cache.deleteFile(f.serverId, f.versionId, f.kind)
            total -= f.size
        }
    }

    // ------------------------------------------------------------------ upload

    suspend fun upload(req: UploadRequest): String = api.upload(req)

    companion object {
        const val PAGE_SIZE = 250
        const val ID_PAGE_SIZE = 25_000
        private const val TAG = "ServerSession"
    }
}
