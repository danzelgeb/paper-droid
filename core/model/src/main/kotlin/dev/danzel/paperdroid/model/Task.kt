package dev.danzel.paperdroid.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.Instant

enum class TaskStatus {
    PENDING, STARTED, SUCCESS, FAILURE, RETRY, REVOKED, UNKNOWN;

    val isActive get() = this == PENDING || this == STARTED || this == RETRY

    companion object {
        fun of(s: String?): TaskStatus = entries.firstOrNull { it.name.equals(s, ignoreCase = true) } ?: UNKNOWN
    }
}

/** Unified task model for API < 10 (flat) and ≥ 10 (result_data) shapes (spec 03 §9). */
data class PaperlessTask(
    val id: Int,
    val taskId: String,
    val fileName: String?,
    val status: TaskStatus,
    val created: Instant?,
    val done: Instant?,
    val result: String?,
    val acknowledged: Boolean,
    val relatedDocument: Int?,
    val duplicateOf: Int?,
) {
    companion object {
        private val DUPLICATE = Regex("""^(.*): Not consuming (.*): It is a duplicate of (.*) \(#(\d+)\)\.?$""")

        fun parse(el: JsonElement): PaperlessTask? {
            val o = el as? JsonObject ?: return null
            val id = o["id"].asIntOrNull ?: return null
            val result = o["result"].asStringOrNull
            val rd = o["result_data"] as? JsonObject
            val related = o["related_document"].asIntOrNull
                ?: (o["related_document_ids"] as? JsonArray)?.firstNotNullOfOrNull { it.asIntOrNull }
                ?: rd?.get("document_id").asIntOrNull
            val dupFromResult = result?.let { DUPLICATE.find(it.trim())?.groupValues?.get(4)?.toIntOrNull() }
            return PaperlessTask(
                id = id,
                taskId = o["task_id"].asStringOrNull ?: "",
                fileName = o["task_file_name"].asStringOrNull ?: (o["input_data"] as? JsonObject)?.get("filename").asStringOrNull,
                status = TaskStatus.of(o["status"].asStringOrNull),
                created = o["date_created"].asStringOrNull?.let(Dates::parseTimestamp),
                done = o["date_done"].asStringOrNull?.let(Dates::parseTimestamp),
                result = result ?: rd?.get("error_message").asStringOrNull ?: rd?.get("reason").asStringOrNull,
                acknowledged = o["acknowledged"].isTrue(),
                relatedDocument = related,
                duplicateOf = rd?.get("duplicate_of").asIntOrNull ?: dupFromResult,
            )
        }
    }
}
