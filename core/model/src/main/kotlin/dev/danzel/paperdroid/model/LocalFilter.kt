package dev.danzel.paperdroid.model

import java.time.LocalDate
import java.time.ZoneId

/**
 * Evaluates document-list query params against one cached document (spec 02 §4.3), so an edited
 * document leaves lists it no longer matches without a reload. Returns null when a param can only
 * be decided by the server (full-text, content, custom-field queries …).
 */
object LocalFilter {
    private val IGNORED = setOf("ordering", "page", "page_size", "truncate_content", "full_perms", "fields")

    fun matches(doc: Document, params: List<Pair<String, String>>, inboxTags: Set<Int>, zone: ZoneId = ZoneId.systemDefault()): Boolean? {
        var undecided = false
        for ((k, v) in params) {
            if (k in IGNORED) continue
            when (test(doc, k, v, inboxTags, zone)) {
                false -> return false // a definite mismatch wins over undecidable params
                null -> undecided = true
                true -> Unit
            }
        }
        return if (undecided) null else true
    }

    private fun ids(v: String) = v.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    private fun bool(v: String) = v == "1" || v.equals("true", true)
    private fun date(v: String) = runCatching { LocalDate.parse(v) }.getOrNull()

    private fun test(d: Document, k: String, v: String, inbox: Set<Int>, zone: ZoneId): Boolean? {
        val added = d.added?.atZone(zone)?.toLocalDate()
        val modified = d.modified?.atZone(zone)?.toLocalDate()
        return when (k) {
            "title__icontains", "title_search" -> d.title.contains(v, ignoreCase = true)
            "archive_serial_number" -> d.asn == v.toIntOrNull()
            "archive_serial_number__gt" -> d.asn != null && d.asn > (v.toIntOrNull() ?: return null)
            "archive_serial_number__lt" -> d.asn != null && d.asn < (v.toIntOrNull() ?: return null)
            "archive_serial_number__isnull" -> (d.asn == null) == bool(v)
            "correspondent__id" -> d.correspondent == v.toIntOrNull()
            "correspondent__isnull" -> (d.correspondent == null) == bool(v)
            "correspondent__id__in" -> d.correspondent in ids(v)
            "correspondent__id__none" -> d.correspondent !in ids(v)
            "document_type__id" -> d.documentType == v.toIntOrNull()
            "document_type__isnull" -> (d.documentType == null) == bool(v)
            "document_type__id__in" -> d.documentType in ids(v)
            "document_type__id__none" -> d.documentType !in ids(v)
            "storage_path__id" -> d.storagePath == v.toIntOrNull()
            "storage_path__isnull" -> (d.storagePath == null) == bool(v)
            "storage_path__id__in" -> d.storagePath in ids(v)
            "storage_path__id__none" -> d.storagePath !in ids(v)
            "owner__id" -> d.owner == v.toIntOrNull()
            "owner__isnull" -> (d.owner == null) == bool(v)
            "owner__id__in" -> d.owner in ids(v)
            "owner__id__none" -> d.owner !in ids(v)
            "tags__id__all" -> d.tags.containsAll(ids(v))
            "tags__id__in" -> d.tags.any { it in ids(v) }
            "tags__id__none" -> d.tags.none { it in ids(v) }
            "is_tagged" -> d.tags.isNotEmpty() == bool(v)
            "is_in_inbox" -> d.tags.any { it in inbox } == bool(v)
            "mime_type" -> d.mimeType == v
            "created__date__lt" -> cmp(d.created, v) { it < 0 }
            "created__date__gt" -> cmp(d.created, v) { it > 0 }
            "created__date__lte" -> cmp(d.created, v) { it <= 0 }
            "created__date__gte" -> cmp(d.created, v) { it >= 0 }
            "added__date__lt" -> cmp(added, v) { it < 0 }
            "added__date__gt" -> cmp(added, v) { it > 0 }
            "added__date__lte" -> cmp(added, v) { it <= 0 }
            "added__date__gte" -> cmp(added, v) { it >= 0 }
            "modified__date__lt" -> cmp(modified, v) { it < 0 }
            "modified__date__gt" -> cmp(modified, v) { it > 0 }
            "created__year" -> d.created?.year == v.toIntOrNull()
            "created__month" -> d.created?.monthValue == v.toIntOrNull()
            "created__day" -> d.created?.dayOfMonth == v.toIntOrNull()
            "has_custom_fields" -> d.customFields.isNotEmpty() == bool(v)
            "custom_fields__id__all" -> d.customFields.map { it.field }.containsAll(ids(v))
            "custom_fields__id__in" -> d.customFields.any { it.field in ids(v) }
            "custom_fields__id__none" -> d.customFields.none { it.field in ids(v) }
            else -> null
        }
    }

    private inline fun cmp(date: LocalDate?, v: String, ok: (Int) -> Boolean): Boolean? {
        val ref = date(v) ?: return null
        return date != null && ok(date.compareTo(ref))
    }
}
