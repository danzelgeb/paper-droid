package dev.danzel.paperdroid.network

import dev.danzel.paperdroid.model.Correspondent
import dev.danzel.paperdroid.model.CustomField
import dev.danzel.paperdroid.model.CustomFieldInstance
import dev.danzel.paperdroid.model.Dates
import dev.danzel.paperdroid.model.Document
import dev.danzel.paperdroid.model.DocumentMetadata
import dev.danzel.paperdroid.model.DocumentType
import dev.danzel.paperdroid.model.ListResponse
import dev.danzel.paperdroid.model.Note
import dev.danzel.paperdroid.model.Owner
import dev.danzel.paperdroid.model.PaperlessJson
import dev.danzel.paperdroid.model.PaperlessTask
import dev.danzel.paperdroid.model.Permissions
import dev.danzel.paperdroid.model.RemoteVersion
import dev.danzel.paperdroid.model.SavedView
import dev.danzel.paperdroid.model.ServerConfiguration
import dev.danzel.paperdroid.model.ShareLink
import dev.danzel.paperdroid.model.StoragePath
import dev.danzel.paperdroid.model.Suggestions
import dev.danzel.paperdroid.model.Tag
import dev.danzel.paperdroid.model.UiSettingsResponse
import dev.danzel.paperdroid.model.User
import dev.danzel.paperdroid.model.UserGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.time.Instant
import java.time.LocalDate

/** Master-data collections (spec 03 §4). */
enum class ElementKind(val path: String, val resource: String) {
    TAG("tags", "tag"), CORRESPONDENT("correspondents", "correspondent"), DOCUMENT_TYPE("document_types", "documenttype"),
    STORAGE_PATH("storage_paths", "storagepath"), SAVED_VIEW("saved_views", "savedview"),
    CUSTOM_FIELD("custom_fields", "customfield"), USER("users", "user"), GROUP("groups", "group"),
}

data class UploadRequest(
    val fileName: String,
    val mimeType: String,
    val body: RequestBody,
    val title: String? = null,
    val correspondent: Int? = null,
    val documentType: Int? = null,
    val storagePath: Int? = null,
    val created: LocalDate? = null,
    val asn: Int? = null,
    val tags: List<Int> = emptyList(),
    val customFields: List<CustomFieldInstance> = emptyList(),
    val owner: Owner = Owner.Unset,
    val permissions: Permissions? = null,
)

sealed interface DownloadResult {
    data object NotModified : DownloadResult
    data class Downloaded(val etag: String?, val bytes: Long, val mimeType: String?) : DownloadResult
}

class PaperlessApi(val client: PaperlessClient) {
    val features get() = client.features
    private val json = PaperlessJson

    // ------------------------------------------------------------------ paging

    suspend fun <T> page(url: HttpUrl, ser: KSerializer<T>, resource: String? = null): ListResponse<T> =
        client.get(url, ListResponse.serializer(ser), resource)

    /** Fetch all pages, following `next` (with scheme fix). */
    suspend fun <T> all(first: HttpUrl, ser: KSerializer<T>, resource: String? = null): List<T> {
        val out = mutableListOf<T>()
        var url: HttpUrl? = first
        val seen = mutableSetOf<HttpUrl>()
        while (url != null && seen.add(url)) {
            val p = page(url, ser, resource)
            out += p.results
            url = client.fixNext(p.next)
        }
        return out
    }

    // ------------------------------------------------------------------ ui settings & server

    suspend fun uiSettings(): UiSettingsResponse = client.get(client.api("ui_settings").build(), UiSettingsResponse.serializer(), "uisettings")

    /** GET → recursive merge → POST (spec 03 §5). */
    suspend fun updateUiSettings(patch: JsonObject) {
        val current = uiSettings()
        val merged = UiSettingsResponse.merge(current.settings, patch)
        client.sendNoContent(client.api("ui_settings").build(), "POST", buildJsonObject { put("settings", merged) })
    }

    suspend fun config(): ServerConfiguration? = runCatching {
        client.get(client.api("config").build(), ListSerializer(ServerConfiguration.serializer()), "applicationconfiguration").firstOrNull()
    }.getOrElse { if (it is RequestError.Forbidden) null else throw it }

    suspend fun remoteVersion(): RemoteVersion = client.get(client.api("remote_version").build(), RemoteVersion.serializer())

    // ------------------------------------------------------------------ master data

    private fun listUrl(kind: ElementKind) = client.api(kind.path).addQueryParameter("page_size", "100000").build()

    suspend fun tags(): List<Tag> = Tag.flatten(all(listUrl(ElementKind.TAG), Tag.serializer(), "tag"))
    suspend fun correspondents() = all(listUrl(ElementKind.CORRESPONDENT), Correspondent.serializer(), "correspondent")
    suspend fun documentTypes() = all(listUrl(ElementKind.DOCUMENT_TYPE), DocumentType.serializer(), "documenttype")
    suspend fun storagePaths() = all(listUrl(ElementKind.STORAGE_PATH), StoragePath.serializer(), "storagepath")
    suspend fun savedViews() = all(listUrl(ElementKind.SAVED_VIEW), SavedView.serializer(), "savedview")
    suspend fun customFields() = all(listUrl(ElementKind.CUSTOM_FIELD), CustomField.serializer(), "customfield")
    suspend fun users() = all(listUrl(ElementKind.USER), User.serializer(), "user")
    suspend fun groups() = all(listUrl(ElementKind.GROUP), UserGroup.serializer(), "group")

    suspend fun <T> createElement(kind: ElementKind, body: JsonObject, ser: KSerializer<T>): T =
        client.send(client.api(kind.path).build(), "POST", body, ser, setOf(201, 200))

    suspend fun <T> updateElement(kind: ElementKind, id: Int, body: JsonObject, ser: KSerializer<T>): T =
        client.send(client.api(kind.path, "$id").build(), "PATCH", body, ser, setOf(200))

    suspend fun deleteElement(kind: ElementKind, id: Int) =
        client.sendNoContent(client.api(kind.path, "$id").build(), "DELETE", expected = setOf(204))

    // ------------------------------------------------------------------ documents

    fun documentsUrl(
        filter: List<Pair<String, String>>,
        page: Int = 1,
        pageSize: Int = 250,
        ordering: String? = null,
        fields: String? = null,
    ): HttpUrl = client.api("documents").apply {
        addQueryParameter("page", "$page")
        addQueryParameter("page_size", "$pageSize")
        if (fields != null) addQueryParameter("fields", fields)
        else {
            addQueryParameter("truncate_content", "true")
            addQueryParameter("full_perms", "true")
        }
        filter.forEach { (k, v) -> addQueryParameter(k, v) }
        ordering?.let { addQueryParameter("ordering", it) }
    }.build()

    suspend fun documents(url: HttpUrl): ListResponse<Document> = page(url, Document.serializer(), "document")

    suspend fun document(id: Int): Document? =
        client.getOrNull(client.api("documents", "$id").addQueryParameter("full_perms", "true").build(), Document.serializer())

    suspend fun documentsByIds(ids: List<Int>): List<Document> {
        if (ids.isEmpty()) return emptyList()
        if (!features.documentIdFilter) return ids.mapNotNull { document(it) }
        return documents(documentsUrl(listOf("id__in" to ids.joinToString(",")), pageSize = ids.size)).results
    }

    suspend fun documentByAsn(asn: Int): Document? =
        documents(documentsUrl(listOf("archive_serial_number" to "$asn"), pageSize = 1)).results.firstOrNull()

    suspend fun updateDocument(doc: Document, setPermissions: Permissions?): Document =
        client.send(
            client.api("documents", "${doc.id}").addQueryParameter("full_perms", "true").build(),
            "PATCH", Bodies.documentPatch(doc, setPermissions), Document.serializer(), setOf(200),
        )

    suspend fun deleteDocument(id: Int) = client.sendNoContent(client.api("documents", "$id").build(), "DELETE", expected = setOf(204))

    suspend fun nextAsn(): Int {
        if (features.nextAsnEndpoint) return client.text(client.api("documents", "next_asn").build()).trim().toInt()
        val d = documents(documentsUrl(emptyList(), pageSize = 1, ordering = "-archive_serial_number")).results.firstOrNull()
        return (d?.asn ?: 0) + 1
    }

    suspend fun metadata(id: Int): DocumentMetadata = client.get(client.api("documents", "$id", "metadata").build(), DocumentMetadata.serializer())
    suspend fun suggestions(id: Int): Suggestions = client.get(client.api("documents", "$id", "suggestions").build(), Suggestions.serializer())

    // notes (spec 03 §3.6)
    private val notesSer = ListSerializer(Note.serializer())
    suspend fun notes(id: Int): List<Note> = client.get(client.api("documents", "$id", "notes").build(), notesSer)
    suspend fun addNote(id: Int, text: String): List<Note> =
        client.send(client.api("documents", "$id", "notes").build(), "POST", buildJsonObject { put("note", text) }, notesSer)
    suspend fun deleteNote(id: Int, noteId: Int): List<Note> =
        client.decode(
            client.text(client.api("documents", "$id", "notes").addQueryParameter("id", "$noteId").build(), "DELETE", expected = setOf(200)),
            notesSer, client.baseUrl,
        )

    // share links (spec 03 §3.11)
    suspend fun shareLinks(id: Int): List<ShareLink> = client.get(client.api("documents", "$id", "share_links").build(), ListSerializer(ShareLink.serializer()))
    suspend fun createShareLink(id: Int, expiration: Instant?, archive: Boolean): ShareLink =
        client.send(client.api("share_links").build(), "POST", buildJsonObject {
            put("document", id)
            if (expiration == null) put("expiration", JsonNull) else put("expiration", Dates.formatTimestamp(expiration))
            put("file_version", if (archive) "archive" else "original")
        }, ShareLink.serializer(), setOf(201, 200))
    suspend fun deleteShareLink(linkId: Int) = client.sendNoContent(client.api("share_links", "$linkId").build(), "DELETE", expected = setOf(204))
    /** [base] overrides the server URL, e.g. a dedicated share subdomain. */
    fun shareLinkUrl(slug: String, base: HttpUrl? = null): HttpUrl = ServerUrl.web(base ?: client.baseUrl, "share", slug)

    // files (spec 03 §3.7)
    fun thumbnailUrl(doc: Document): HttpUrl = client.api("documents", "${doc.id}", "thumb").apply {
        if (doc.hasVersions) addQueryParameter("version", "${doc.currentVersionId}")
    }.build()

    fun fileUrl(doc: Document, original: Boolean, preview: Boolean = true): HttpUrl =
        client.api("documents", "${doc.id}", if (preview) "preview" else "download").apply {
            if (original || !doc.hasArchive) addQueryParameter("original", "true")
            if (doc.hasVersions) addQueryParameter("version", "${doc.currentVersionId}")
        }.build()

    /**
     * Download into [dest] (via temp file) with optional `If-None-Match` (spec 02 §5.6).
     * ETag (without W/ and quotes) = checksum.
     */
    suspend fun download(
        url: HttpUrl, dest: File, etag: String? = null,
        category: TransferCategory = TransferCategory.DOCUMENTS,
        onProgress: (read: Long, total: Long) -> Unit = { _, _ -> },
    ): DownloadResult = withContext(Dispatchers.IO) {
        val headers = etag?.let { mapOf("If-None-Match" to "\"$it\"") } ?: emptyMap()
        client.raw(url, headers = headers, category = category, json = false).use { r ->
            if (r.code == 304) return@withContext DownloadResult.NotModified
            if (r.code != 200) {
                val body = r.body.string()
                throw when (r.code) {
                    401 -> RequestError.Unauthorized(body)
                    403 -> RequestError.Forbidden(body, "document")
                    else -> RequestError.UnexpectedStatus(r.code, body)
                }
            }
            val total = r.body.contentLength()
            val tmp = File(dest.parentFile, dest.name + ".part")
            dest.parentFile?.mkdirs()
            var read = 0L
            r.body.byteStream().use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        onProgress(read, total)
                    }
                }
            }
            if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
            val tag = r.header("ETag")?.removePrefix("W/")?.trim('"')
            DownloadResult.Downloaded(tag, read, r.header("Content-Type")?.substringBefore(';'))
        }
    }


    // upload (spec 03 §3.5)
    suspend fun upload(req: UploadRequest): String {
        val text = "text/plain".toMediaType()
        val mp = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
            fun part(name: String, value: String) = addFormDataPart(name, null, value.toRequestBody(text))
            req.title?.takeIf { it.isNotBlank() }?.let { part("title", it) }
            req.correspondent?.let { part("correspondent", "$it") }
            req.documentType?.let { part("document_type", "$it") }
            req.storagePath?.let { part("storage_path", "$it") }
            req.created?.let { part("created", Dates.formatDate(it)) }
            req.asn?.let { part("archive_serial_number", "$it") }
            req.tags.forEach { part("tags", "$it") }
            if (req.customFields.isNotEmpty() && features.customFieldsOnCreate) {
                val obj = JsonObject(req.customFields.associate { "${it.field}" to (it.value ?: JsonNull) })
                part("custom_fields", obj.toString())
            }
            when (val o = req.owner) {
                is Owner.User -> part("owner", "${o.id}")
                else -> Unit
            }
            addFormDataPart("document", req.fileName, req.body)
        }.build()
        val resp = try {
            client.text(client.api("documents", "post_document").build(), "POST", mp, expected = setOf(200))
        } catch (e: RequestError.UnexpectedStatus) {
            if (e.code == 413) throw UploadTooLarge() else throw e
        }
        return runCatching { json.decodeFromString(String.serializer(), resp) }.getOrDefault(resp.trim().trim('"'))
    }

    class UploadTooLarge : Exception("File too large")

    // trash (spec 03 §3.12)
    suspend fun trash(): List<Document> = all(client.api("trash").addQueryParameter("page_size", "100000").build(), Document.serializer())
    suspend fun trashAction(action: String, ids: List<Int>?) = client.sendNoContent(client.api("trash").build(), "POST", buildJsonObject {
        put("action", action)
        if (ids != null) put("documents", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
    }, setOf(200))

    // ------------------------------------------------------------------ tasks (spec 03 §9)

    suspend fun tasks(): List<PaperlessTask> {
        val url = client.api("tasks").apply {
            addQueryParameter("task_name", "consume_file")
            addQueryParameter("task_type", "consume_file")
            addQueryParameter("acknowledged", "false")
            addQueryParameter("page_size", "100")
        }.build()
        val el = json.parseToJsonElement(client.text(url, resource = "paperlesstask"))
        val arr = when (el) {
            is JsonArray -> el
            is JsonObject -> el["results"] as? JsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return arr.mapNotNull(PaperlessTask::parse)
    }

    suspend fun task(id: Int): PaperlessTask? {
        val r = client.raw(client.api("tasks", "$id").build())
        return r.use {
            if (it.code == 404) null
            else if (it.code != 200) throw RequestError.UnexpectedStatus(it.code, it.body.string())
            else PaperlessTask.parse(json.parseToJsonElement(it.body.string()))
        }
    }

    /** Find tasks by Celery UUID (returned from upload). */
    suspend fun taskByUuid(uuid: String): PaperlessTask? {
        val url = client.api("tasks").addQueryParameter("task_id", uuid).build()
        val el = json.parseToJsonElement(client.text(url))
        val arr = (el as? JsonArray) ?: ((el as? JsonObject)?.get("results") as? JsonArray) ?: return null
        return arr.mapNotNull(PaperlessTask::parse).firstOrNull { it.taskId == uuid }
    }

    suspend fun acknowledgeTasks(ids: List<Int>) {
        val path = if (features.taskAcknowledgeEndpoint) arrayOf("tasks", "acknowledge") else arrayOf("acknowledge_tasks")
        client.sendNoContent(client.api(*path).build(), "POST", buildJsonObject {
            put("tasks", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
        }, setOf(200))
    }
}

/** Request bodies per spec 03 §3.3 / §4. */
object Bodies {
    private fun JsonObjectBuilder.putNullable(k: String, v: Int?) = put(k, v?.let(::JsonPrimitive) ?: JsonNull)

    fun permissions(p: Permissions): JsonElement = PaperlessJson.encodeToJsonElement(p)

    fun documentPatch(d: Document, setPermissions: Permissions?): JsonObject = buildJsonObject {
        put("id", d.id)
        put("title", d.title)
        putNullable("archive_serial_number", d.asn)
        putNullable("document_type", d.documentType)
        putNullable("correspondent", d.correspondent)
        put("created", d.created?.let { JsonPrimitive(Dates.formatDate(it)) } ?: JsonNull)
        put("tags", buildJsonArray { d.tags.forEach { add(JsonPrimitive(it)) } })
        putNullable("storage_path", d.storagePath)
        putNullable("owner", d.owner)
        d.pageCount?.let { put("page_count", it) }
        put("custom_fields", buildJsonArray {
            d.customFields.forEach { cf -> add(buildJsonObject { put("field", cf.field); put("value", cf.value ?: JsonNull) }) }
        })
        if (setPermissions != null) put("set_permissions", permissions(setPermissions))
    }

    private fun JsonObjectBuilder.ownerAndPerms(owner: Owner, perms: Permissions?) {
        when (owner) {
            Owner.Unset -> Unit
            Owner.None -> put("owner", JsonNull)
            is Owner.User -> put("owner", owner.id)
        }
        perms?.let { put("set_permissions", permissions(it)) }
    }

    private fun JsonObjectBuilder.matching(name: String, match: String, algo: Int, insensitive: Boolean) {
        put("name", name); put("match", match); put("matching_algorithm", algo); put("is_insensitive", insensitive)
    }

    fun tag(t: Tag, create: Boolean, owner: Owner = Owner.Unset, perms: Permissions? = null) = buildJsonObject {
        if (!create) put("id", t.id)
        put("is_inbox_tag", t.isInboxTag)
        matching(t.name, t.match, t.matchingAlgorithm, t.isInsensitive)
        put("slug", t.slug)
        put("color", t.color)
        putNullable("parent", t.parent)
        if (create) ownerAndPerms(owner, perms)
    }

    fun correspondent(c: Correspondent, create: Boolean, owner: Owner = Owner.Unset, perms: Permissions? = null) = buildJsonObject {
        if (!create) put("id", c.id)
        matching(c.name, c.match, c.matchingAlgorithm, c.isInsensitive)
        if (create) ownerAndPerms(owner, perms)
    }

    fun documentType(c: DocumentType, create: Boolean, owner: Owner = Owner.Unset, perms: Permissions? = null) = buildJsonObject {
        if (!create) put("id", c.id)
        matching(c.name, c.match, c.matchingAlgorithm, c.isInsensitive)
        if (create) ownerAndPerms(owner, perms)
    }

    fun storagePath(c: StoragePath, create: Boolean, owner: Owner = Owner.Unset, perms: Permissions? = null) = buildJsonObject {
        if (!create) put("id", c.id)
        matching(c.name, c.match, c.matchingAlgorithm, c.isInsensitive)
        put("path", c.path)
        if (create) ownerAndPerms(owner, perms)
    }

    fun savedView(v: SavedView, create: Boolean, owner: Owner = Owner.Unset, perms: Permissions? = null) = buildJsonObject {
        if (!create) put("id", v.id)
        put("name", v.name)
        put("show_on_dashboard", v.showOnDashboard ?: false)
        put("show_in_sidebar", v.showInSidebar ?: false)
        put("sort_field", v.sortField?.let(::JsonPrimitive) ?: JsonNull)
        put("sort_reverse", v.sortReverse)
        put("filter_rules", PaperlessJson.encodeToJsonElement(v.filterRules))
        if (create) ownerAndPerms(owner, perms)
        else {
            putNullable("owner", v.owner)
            perms?.let { put("set_permissions", permissions(it)) }
        }
    }
}
