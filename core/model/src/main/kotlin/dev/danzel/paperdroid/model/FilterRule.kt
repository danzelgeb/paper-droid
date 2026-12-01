package dev.danzel.paperdroid.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Raw saved-view rule. `value` is normalized to a string (servers send "1" or 1). */
@Serializable(FilterRuleSerializer::class)
data class FilterRule(val ruleType: Int, val value: String?)

object FilterRuleSerializer : KSerializer<FilterRule> {
    override val descriptor = buildClassSerialDescriptor("FilterRule")
    override fun deserialize(decoder: Decoder): FilterRule {
        val o = (decoder as JsonDecoder).decodeJsonElement() as JsonObject
        val type = o["rule_type"].asIntOrNull ?: -1
        val v = o["value"]
        return FilterRule(type, if (v == null || v is JsonNull) null else (v as? JsonPrimitive)?.content ?: v.toString())
    }
    override fun serialize(encoder: Encoder, value: FilterRule) {
        (encoder as JsonEncoder).encodeJsonElement(buildJsonObject {
            put("rule_type", value.ruleType)
            if (value.value == null) put("value", JsonNull) else put("value", value.value)
        })
    }
}

enum class ValueKind { STRING, NUMBER, ID_OR_NULL, BOOL, DATE, JSON }

/** Spec 04 §2. */
enum class RuleType(val id: Int, val param: String, val kind: ValueKind, val multiple: Boolean = false) {
    TITLE(0, "title__icontains", ValueKind.STRING),
    CONTENT(1, "content__icontains", ValueKind.STRING),
    ASN(2, "archive_serial_number", ValueKind.NUMBER),
    CORRESPONDENT(3, "correspondent__id", ValueKind.ID_OR_NULL),
    DOCUMENT_TYPE(4, "document_type__id", ValueKind.ID_OR_NULL),
    IS_IN_INBOX(5, "is_in_inbox", ValueKind.BOOL),
    HAS_TAGS_ALL(6, "tags__id__all", ValueKind.NUMBER, true),
    HAS_ANY_TAG(7, "is_tagged", ValueKind.BOOL),
    CREATED_BEFORE(8, "created__date__lt", ValueKind.DATE),
    CREATED_AFTER(9, "created__date__gt", ValueKind.DATE),
    CREATED_YEAR(10, "created__year", ValueKind.NUMBER),
    CREATED_MONTH(11, "created__month", ValueKind.NUMBER),
    CREATED_DAY(12, "created__day", ValueKind.NUMBER),
    ADDED_BEFORE(13, "added__date__lt", ValueKind.DATE),
    ADDED_AFTER(14, "added__date__gt", ValueKind.DATE),
    MODIFIED_BEFORE(15, "modified__date__lt", ValueKind.DATE),
    MODIFIED_AFTER(16, "modified__date__gt", ValueKind.DATE),
    DOES_NOT_HAVE_TAG(17, "tags__id__none", ValueKind.NUMBER, true),
    ASN_ISNULL(18, "archive_serial_number__isnull", ValueKind.BOOL),
    TITLE_CONTENT(19, "title_content", ValueKind.STRING),
    FULLTEXT_QUERY(20, "query", ValueKind.STRING, true),
    FULLTEXT_MORELIKE(21, "more_like_id", ValueKind.NUMBER),
    HAS_TAGS_ANY(22, "tags__id__in", ValueKind.NUMBER, true),
    ASN_GT(23, "archive_serial_number__gt", ValueKind.NUMBER),
    ASN_LT(24, "archive_serial_number__lt", ValueKind.NUMBER),
    STORAGE_PATH(25, "storage_path__id", ValueKind.ID_OR_NULL),
    HAS_CORRESPONDENT_ANY(26, "correspondent__id__in", ValueKind.NUMBER, true),
    DOES_NOT_HAVE_CORRESPONDENT(27, "correspondent__id__none", ValueKind.NUMBER, true),
    HAS_DOCUMENT_TYPE_ANY(28, "document_type__id__in", ValueKind.NUMBER, true),
    DOES_NOT_HAVE_DOCUMENT_TYPE(29, "document_type__id__none", ValueKind.NUMBER, true),
    HAS_STORAGE_PATH_ANY(30, "storage_path__id__in", ValueKind.NUMBER, true),
    DOES_NOT_HAVE_STORAGE_PATH(31, "storage_path__id__none", ValueKind.NUMBER, true),
    OWNER(32, "owner__id", ValueKind.NUMBER),
    OWNER_ANY(33, "owner__id__in", ValueKind.NUMBER, true),
    OWNER_ISNULL(34, "owner__isnull", ValueKind.BOOL),
    OWNER_DOES_NOT_INCLUDE(35, "owner__id__none", ValueKind.NUMBER, true),
    CUSTOM_FIELDS_TEXT(36, "custom_fields__icontains", ValueKind.STRING),
    SHARED_BY_USER(37, "shared_by__id", ValueKind.NUMBER, true),
    HAS_CUSTOM_FIELDS_ALL(38, "custom_fields__id__all", ValueKind.NUMBER, true),
    HAS_CUSTOM_FIELDS_ANY(39, "custom_fields__id__in", ValueKind.NUMBER, true),
    DOES_NOT_HAVE_CUSTOM_FIELDS(40, "custom_fields__id__none", ValueKind.NUMBER, true),
    HAS_ANY_CUSTOM_FIELDS(41, "has_custom_fields", ValueKind.BOOL),
    CUSTOM_FIELDS_QUERY(42, "custom_field_query", ValueKind.JSON),
    CREATED_TO(43, "created__date__lte", ValueKind.DATE),
    CREATED_FROM(44, "created__date__gte", ValueKind.DATE),
    ADDED_TO(45, "added__date__lte", ValueKind.DATE),
    ADDED_FROM(46, "added__date__gte", ValueKind.DATE),
    MIME_TYPE(47, "mime_type", ValueKind.STRING),
    SIMPLE_TITLE(48, "title_search", ValueKind.STRING),
    SIMPLE_TEXT(49, "text", ValueKind.STRING),
    HAS_DUPLICATES(50, "has_duplicates", ValueKind.BOOL);

    companion object {
        private val byId = entries.associateBy { it.id }
        fun of(id: Int): RuleType? = byId[id]
    }
}

object RuleQuery {
    /**
     * Filter rules → query params (spec 04 §2/§2.1): multi-rules merge into one sorted, comma-separated
     * param; ID_OR_NULL null → `…__isnull=1`; bools 1/0; unknown types dropped.
     */
    fun toQuery(rules: List<FilterRule>): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        val multi = LinkedHashMap<RuleType, MutableList<String>>()
        for (r in rules) {
            val t = RuleType.of(r.ruleType) ?: continue
            if (t.multiple) {
                r.value?.let { multi.getOrPut(t) { mutableListOf() } += it }
                continue
            }
            when (t.kind) {
                ValueKind.ID_OR_NULL ->
                    if (r.value == null) out += t.param.replace("__id", "__isnull") to "1"
                    else out += t.param to r.value
                ValueKind.BOOL -> {
                    val b = r.value?.lowercase()?.let { it == "true" || it == "1" } ?: continue
                    out += t.param to if (b) "1" else "0"
                }
                else -> r.value?.let { out += t.param to it }
            }
        }
        for ((t, values) in multi) {
            val sorted = if (t.kind == ValueKind.NUMBER) {
                values.flatMap { it.split(',') }.map { it.trim() }.filter { it.isNotEmpty() }
                    .distinct().sortedWith(compareBy({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it }))
            } else values
            out += t.param to sorted.joinToString(",")
        }
        return out
    }
}
