package dev.danzel.paperdroid.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

enum class CfLogical { AND, OR }

enum class CfOp(val wire: String) {
    EXISTS("exists"), ISNULL("isnull"), EXACT("exact"), GT("gt"), GTE("gte"), LT("lt"), LTE("lte"),
    IN("in"), CONTAINS("contains"), ICONTAINS("icontains"), RANGE("range");

    companion object {
        fun of(s: String) = entries.firstOrNull { it.wire == s }

        /** Operators offered per field type (spec 04 §5 UI rules). */
        fun forType(t: CustomFieldType): List<CfOp> = when (t) {
            CustomFieldType.STRING, CustomFieldType.LONGTEXT, CustomFieldType.URL -> listOf(EXISTS, ISNULL, EXACT, ICONTAINS)
            CustomFieldType.INTEGER, CustomFieldType.FLOAT, CustomFieldType.MONETARY, CustomFieldType.DATE ->
                listOf(EXISTS, ISNULL, EXACT, GT, GTE, LT, LTE)
            CustomFieldType.BOOLEAN -> listOf(EXISTS, ISNULL, EXACT)
            CustomFieldType.SELECT -> listOf(EXISTS, ISNULL, EXACT, IN)
            CustomFieldType.DOCUMENTLINK -> listOf(EXISTS, ISNULL, CONTAINS)
            CustomFieldType.UNKNOWN -> listOf(EXISTS, ISNULL)
        }
    }
}

/** Tree: `["AND"|"OR", [children]]` or `[fieldId, "op", arg]` (spec 04 §5). `null` = any. */
sealed interface CustomFieldQuery {
    data class Op(val op: CfLogical, val children: List<CustomFieldQuery>) : CustomFieldQuery
    data class Expr(val field: Int, val op: String, val arg: JsonElement) : CustomFieldQuery

    fun toJson(): JsonElement = when (this) {
        is Op -> JsonArray(listOf(JsonPrimitive(op.name), JsonArray(children.map { it.toJson() })))
        is Expr -> JsonArray(listOf(JsonPrimitive(field), JsonPrimitive(op), arg))
    }

    fun toJsonString(): String = PaperlessJson.encodeToString(JsonElement.serializer(), toJson())

    companion object {
        fun parse(s: String): CustomFieldQuery? =
            runCatching { fromJson(PaperlessJson.parseToJsonElement(s)) }.getOrNull()

        fun fromJson(el: JsonElement): CustomFieldQuery? {
            val a = el as? JsonArray ?: return null
            return when (a.size) {
                2 -> {
                    val op = CfLogical.entries.firstOrNull { it.name == a[0].jsonPrimitive.content.uppercase() } ?: return null
                    val kids = (a[1] as? JsonArray)?.map { fromJson(it) ?: return null } ?: return null
                    Op(op, kids)
                }
                3 -> {
                    val field = a[0].asIntOrNull ?: return null
                    val op = (a[1] as? JsonPrimitive)?.content ?: return null
                    Expr(field, op, a[2])
                }
                else -> null
            }
        }
    }
}
