package dev.danzel.paperdroid.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import java.time.Instant
import java.time.LocalDate

@Serializable
data class CustomFieldInstance(val field: Int, val value: JsonElement? = null)

@Serializable
data class DocumentVersion(
    val id: Int,
    @Serializable(InstantSerializer::class) val added: Instant? = null,
    @SerialName("version_label") val versionLabel: String? = null,
    val checksum: String? = null,
    @SerialName("is_root") val isRoot: Boolean? = null,
)

@Serializable
data class DuplicateRef(val id: Int, val title: String = "", @SerialName("deleted_at") val deletedAt: String? = null)

@Serializable
data class Document(
    val id: Int,
    val title: String = "",
    @SerialName("archive_serial_number") val asn: Int? = null,
    @SerialName("document_type") val documentType: Int? = null,
    val correspondent: Int? = null,
    @Serializable(LocalDateSerializer::class) val created: LocalDate? = null,
    val tags: List<Int> = emptyList(),
    @Serializable(InstantSerializer::class) val added: Instant? = null,
    @Serializable(InstantSerializer::class) val modified: Instant? = null,
    @SerialName("original_file_name") val originalFileName: String? = null,
    @SerialName("archived_file_name") val archivedFileName: String? = null,
    @SerialName("mime_type") val mimeType: String? = null,
    @SerialName("storage_path") val storagePath: Int? = null,
    val owner: Int? = null,
    @SerialName("page_count") val pageCount: Int? = null,
    /** Raw, shape depends on server version (spec 03 §3.6). Use [notesCount] / [inlineNotes]. */
    val notes: JsonElement? = null,
    @SerialName("custom_fields") val customFields: List<CustomFieldInstance> = emptyList(),
    val versions: List<DocumentVersion>? = null,
    @SerialName("duplicate_documents") val duplicateDocuments: List<DuplicateRef>? = null,
    val permissions: Permissions? = null,
    @SerialName("user_can_change") val userCanChange: Boolean? = null,
    val content: String? = null,
) {
    val notesCount: Int get() = (notes as? JsonArray)?.size ?: 0

    /** Full note objects if the server embeds them (≥ 2.15), else null. */
    val inlineNotes: List<Note>?
        get() {
            val arr = notes as? JsonArray ?: return null
            if (arr.isEmpty()) return emptyList()
            if (arr.any { it !is JsonObject || it.containsKey("document") || !it.containsKey("note") }) return null
            return runCatching { arr.map { PaperlessJson.decodeFromJsonElement<Note>(it) } }.getOrNull()
        }

    /** Current version = highest version id, else document id (spec 03 §3.1). */
    val currentVersionId: Int get() = versions?.maxOfOrNull { it.id } ?: id
    val hasVersions: Boolean get() = !versions.isNullOrEmpty()
    val hasArchive: Boolean get() = archivedFileName != null
}

@Serializable
data class NoteUser(val id: Int, val username: String = "")

@Serializable
data class Note(
    val id: Int,
    val note: String = "",
    @Serializable(InstantSerializer::class) val created: Instant? = null,
    /** May be object, bare id or null depending on API version. */
    @SerialName("user") val userRaw: JsonElement? = null,
) {
    val userId: Int?
        get() = when (val u = userRaw) {
            is JsonObject -> u["id"].asIntOrNull
            is JsonPrimitive -> u.asIntOrNull
            else -> null
        }
    val username: String? get() = (userRaw as? JsonObject)?.get("username").asStringOrNull
}

@Serializable
data class MetadataEntry(val namespace: String = "", val prefix: String = "", val key: String = "", val value: String = "")

@Serializable
data class DocumentMetadata(
    @SerialName("original_checksum") val originalChecksum: String? = null,
    @SerialName("original_size") val originalSize: Long? = null,
    @SerialName("original_mime_type") val originalMimeType: String? = null,
    @SerialName("media_filename") val mediaFilename: String? = null,
    @SerialName("has_archive_version") val hasArchiveVersion: Boolean = false,
    @SerialName("original_metadata") val originalMetadata: List<MetadataEntry>? = null,
    @SerialName("archive_checksum") val archiveChecksum: String? = null,
    @SerialName("archive_media_filename") val archiveMediaFilename: String? = null,
    @SerialName("original_filename") val originalFilename: String? = null,
    @SerialName("archive_size") val archiveSize: Long? = null,
    @SerialName("archive_metadata") val archiveMetadata: List<MetadataEntry>? = null,
    val lang: String? = null,
)

@Serializable
data class Suggestions(
    val correspondents: List<Int> = emptyList(),
    val tags: List<Int> = emptyList(),
    @SerialName("document_types") val documentTypes: List<Int> = emptyList(),
    @SerialName("storage_paths") val storagePaths: List<Int> = emptyList(),
    val dates: List<String> = emptyList(),
) {
    val parsedDates: List<LocalDate> get() = dates.mapNotNull(Dates::parseDate)
}

@Serializable
data class ShareLink(
    val id: Int,
    @Serializable(InstantSerializer::class) val created: Instant? = null,
    @Serializable(InstantSerializer::class) val expiration: Instant? = null,
    val slug: String = "",
    val document: Int = 0,
    @SerialName("file_version") val fileVersion: String = "archive",
)

@Serializable
data class RemoteVersion(val version: String? = null, @SerialName("update_available") val updateAvailable: Boolean = false) {
    val cleanVersion: String? get() = version?.removePrefix("v")
}
