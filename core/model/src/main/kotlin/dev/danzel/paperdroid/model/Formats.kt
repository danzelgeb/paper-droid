package dev.danzel.paperdroid.model

import java.math.BigDecimal
import java.nio.charset.StandardCharsets

/** Monetary custom field wire format `^([A-Z]{3})?\d+(\.\d{1,2})?$` (spec 01 §4.3). */
data class Monetary(val currency: String?, val amount: BigDecimal) {
    fun encode(): String = (currency ?: "") + amount.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()

    companion object {
        private val RE = Regex("""^([A-Z]{3})?(-?\d+(?:\.\d+)?)$""")
        fun parse(s: String?): Monetary? {
            val m = RE.find(s?.trim() ?: return null) ?: return null
            return Monetary(m.groupValues[1].ifEmpty { null }, m.groupValues[2].toBigDecimal())
        }
    }
}

object ExportFileName {
    private val FORBIDDEN = Regex("""[/\\:*?"<>|\p{Cntrl}]""")
    private val EXT = mapOf(
        "application/pdf" to "pdf", "image/jpeg" to "jpg", "image/png" to "png", "image/tiff" to "tiff",
        "image/webp" to "webp", "image/gif" to "gif", "text/plain" to "txt", "text/csv" to "csv",
        "application/msword" to "doc",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
        "application/vnd.ms-excel" to "xls",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
        "application/vnd.oasis.opendocument.text" to "odt", "message/rfc822" to "eml",
    )

    fun extension(mime: String?, fallbackName: String?): String =
        EXT[mime?.lowercase()] ?: fallbackName?.substringAfterLast('.', "")?.takeIf { it.isNotEmpty() && it.length <= 5 } ?: "bin"

    /** `YYYY-MM-DD Korrespondent Titel.ext`, forbidden chars → `-`, ≤ 255 UTF-8 bytes. */
    fun build(doc: Document, correspondentName: String?, mime: String?, fallbackName: String? = doc.originalFileName): String {
        val ext = "." + extension(mime, fallbackName)
        val base = listOfNotNull(doc.created?.let(Dates::formatDate), correspondentName?.takeIf { it.isNotBlank() }, doc.title.takeIf { it.isNotBlank() })
            .joinToString(" ").replace(FORBIDDEN, "-").ifBlank { "document-${doc.id}" }
        var name = base
        while ((name + ext).toByteArray(StandardCharsets.UTF_8).size > 255) name = name.dropLast(1)
        return name + ext
    }
}
