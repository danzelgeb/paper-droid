package dev.danzel.paperdroid.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** Common shape of tags, correspondents, document types, storage paths. */
interface MatchingElement {
    val id: Int
    val name: String
    val match: String
    val matchingAlgorithm: Int
    val isInsensitive: Boolean
    val documentCount: Int?
    val owner: Int?
    val permissions: Permissions?
    val userCanChange: Boolean?
}

@Serializable
data class Tag(
    override val id: Int,
    override val name: String = "",
    val slug: String = "",
    val color: String = "#a6cee3",
    @SerialName("is_inbox_tag") val isInboxTag: Boolean = false,
    override val match: String = "",
    @SerialName("matching_algorithm") override val matchingAlgorithm: Int = 0,
    @SerialName("is_insensitive") override val isInsensitive: Boolean = true,
    val parent: Int? = null,
    val children: List<Tag>? = null,
    @SerialName("document_count") override val documentCount: Int? = null,
    override val owner: Int? = null,
    override val permissions: Permissions? = null,
    @SerialName("user_can_change") override val userCanChange: Boolean? = null,
) : MatchingElement {
    /** Text color per spec: luminance < 0.53 → white else black. */
    val textIsWhite: Boolean get() = luminance(color) < 0.53

    companion object {
        /** Flatten nested `children` recursively and dedupe by id (spec 03 §4.1). */
        fun flatten(tags: List<Tag>): List<Tag> {
            val out = LinkedHashMap<Int, Tag>()
            fun visit(t: Tag) {
                out.putIfAbsent(t.id, t.copy(children = null))
                t.children?.forEach(::visit)
            }
            tags.forEach(::visit)
            return out.values.toList()
        }

        fun luminance(hex: String): Double {
            val h = hex.removePrefix("#")
            if (h.length != 6) return 1.0
            val v = h.toLongOrNull(16) ?: return 1.0
            val r = ((v shr 16) and 0xff) / 255.0
            val g = ((v shr 8) and 0xff) / 255.0
            val b = (v and 0xff) / 255.0
            return 0.2126 * r + 0.7152 * g + 0.0722 * b
        }
    }
}

@Serializable
data class Correspondent(
    override val id: Int,
    override val name: String = "",
    val slug: String = "",
    override val match: String = "",
    @SerialName("matching_algorithm") override val matchingAlgorithm: Int = 0,
    @SerialName("is_insensitive") override val isInsensitive: Boolean = true,
    @SerialName("document_count") override val documentCount: Int? = null,
    @SerialName("last_correspondence") val lastCorrespondence: String? = null,
    override val owner: Int? = null,
    override val permissions: Permissions? = null,
    @SerialName("user_can_change") override val userCanChange: Boolean? = null,
) : MatchingElement

@Serializable
data class DocumentType(
    override val id: Int,
    override val name: String = "",
    val slug: String = "",
    override val match: String = "",
    @SerialName("matching_algorithm") override val matchingAlgorithm: Int = 0,
    @SerialName("is_insensitive") override val isInsensitive: Boolean = true,
    @SerialName("document_count") override val documentCount: Int? = null,
    override val owner: Int? = null,
    override val permissions: Permissions? = null,
    @SerialName("user_can_change") override val userCanChange: Boolean? = null,
) : MatchingElement

@Serializable
data class StoragePath(
    override val id: Int,
    override val name: String = "",
    val slug: String = "",
    val path: String = "",
    override val match: String = "",
    @SerialName("matching_algorithm") override val matchingAlgorithm: Int = 0,
    @SerialName("is_insensitive") override val isInsensitive: Boolean = true,
    @SerialName("document_count") override val documentCount: Int? = null,
    override val owner: Int? = null,
    override val permissions: Permissions? = null,
    @SerialName("user_can_change") override val userCanChange: Boolean? = null,
) : MatchingElement

@Serializable
data class SelectOption(val id: String, val label: String = "")

@Serializable
data class CustomField(
    val id: Int,
    val name: String = "",
    @SerialName("data_type") val dataTypeRaw: String = "",
    @SerialName("extra_data") val extraData: JsonElement? = null,
    @SerialName("document_count") val documentCount: Int? = null,
) {
    val dataType: CustomFieldType get() = CustomFieldType.of(dataTypeRaw)

    /** Null entries are skipped (spec 03 §4.5). */
    val selectOptions: List<SelectOption>
        get() {
            val arr = (extraData as? kotlinx.serialization.json.JsonObject)?.get("select_options").asArrayOrNull()
                ?: return emptyList()
            return arr.mapNotNull { el ->
                when (el) {
                    is kotlinx.serialization.json.JsonObject -> {
                        val id = el["id"].asStringOrNull ?: return@mapNotNull null
                        SelectOption(id, el["label"].asStringOrNull ?: id)
                    }
                    // very old servers: plain strings, value = index
                    is kotlinx.serialization.json.JsonPrimitive -> null
                    else -> null
                }
            }
        }

    val defaultCurrency: String?
        get() = (extraData as? kotlinx.serialization.json.JsonObject)?.get("default_currency").asStringOrNull
            ?.takeIf { it.isNotBlank() }
}

enum class CustomFieldType(val wire: String) {
    STRING("string"), LONGTEXT("longtext"), URL("url"), DATE("date"), BOOLEAN("boolean"),
    INTEGER("integer"), FLOAT("float"), MONETARY("monetary"), SELECT("select"),
    DOCUMENTLINK("documentlink"), UNKNOWN("");

    companion object {
        fun of(s: String): CustomFieldType = entries.firstOrNull { it.wire == s && it != UNKNOWN } ?: UNKNOWN
    }
}

@Serializable
data class SavedView(
    val id: Int,
    val name: String = "",
    @SerialName("show_on_dashboard") val showOnDashboard: Boolean? = null,
    @SerialName("show_in_sidebar") val showInSidebar: Boolean? = null,
    @SerialName("sort_field") val sortField: String? = null,
    @SerialName("sort_reverse") val sortReverse: Boolean = false,
    @SerialName("filter_rules") val filterRules: List<FilterRule> = emptyList(),
    val owner: Int? = null,
    val permissions: Permissions? = null,
    @SerialName("user_can_change") val userCanChange: Boolean? = null,
)
