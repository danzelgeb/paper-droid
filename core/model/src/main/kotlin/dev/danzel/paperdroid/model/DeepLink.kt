package dev.danzel.paperdroid.model

import java.net.URI
import java.net.URLDecoder
import java.time.LocalDate

/** `x-paperless://v1/...` deep links (spec 05 §2). */
sealed interface DeepLink {
    val server: String?

    /** [edit]: null = close sheet / none, "" = full edit (legacy), otherwise field name. */
    data class Document(val id: Int, val edit: String?, override val server: String?) : DeepLink
    data class Scan(override val server: String?) : DeepLink
    data class ClearFilter(override val server: String?) : DeepLink
    data class OpenFilter(val setting: String, override val server: String?) : DeepLink
    data class CloseFilter(override val server: String?) : DeepLink
    data class SetFilter(val params: Map<String, String>, override val server: String?) : DeepLink {
        /** Apply onto [base]; omitted/empty params leave fields unchanged. Throws [DeepLinkError]. */
        fun apply(base: FilterState): FilterState {
            var s = base
            fun p(k: String) = params[k]?.takeIf { it.isNotBlank() }

            p("tags")?.let { v ->
                val mode = p("tag_mode") ?: "any"
                if (mode != "any" && mode != "all") throw DeepLinkError("Ungültiger tag_mode: $mode")
                s = s.copy(tags = when (v) {
                    "any" -> TagFilter.Any
                    "none" -> TagFilter.NotAssigned
                    else -> {
                        val parts = v.split(',').map(String::trim).filter(String::isNotEmpty)
                        val inc = parts.filterNot { it.startsWith("!") }.map { it.toIntOrNull() ?: throw DeepLinkError("Ungültige Tag-ID: $it") }
                        val exc = parts.filter { it.startsWith("!") }.map { it.drop(1).toIntOrNull() ?: throw DeepLinkError("Ungültige Tag-ID: $it") }
                        if (mode == "any" && exc.isNotEmpty()) throw DeepLinkError("Ausgeschlossene Tags nur mit tag_mode=all")
                        if (mode == "all") TagFilter.AllOf(inc, exc) else TagFilter.AnyOf(inc)
                    }
                })
            }
            fun item(k: String): FilterItem? = p(k)?.let { v ->
                when (v) {
                    "any" -> FilterItem.Any
                    "none" -> FilterItem.NotAssigned
                    else -> {
                        val parts = v.split(',').map(String::trim).filter(String::isNotEmpty)
                        val neg = parts.count { it.startsWith("!") }
                        if (neg != 0 && neg != parts.size) throw DeepLinkError("Ein- und Ausschluss gemischt in $k")
                        val ids = parts.map { it.removePrefix("!").toIntOrNull() ?: throw DeepLinkError("Ungültige ID in $k: $it") }
                        if (neg > 0) FilterItem.NoneOf(ids) else FilterItem.AnyOf(ids)
                    }
                }
            }
            item("correspondent")?.let { s = s.copy(correspondent = it) }
            item("document_type")?.let { s = s.copy(documentType = it) }
            item("storage_path")?.let { s = s.copy(storagePath = it) }
            item("owner")?.let { s = s.copy(owner = it) }

            params["search"]?.let { s = s.copy(searchText = it) }
            p("search_mode")?.let { m ->
                s = s.copy(searchMode = when (m) {
                    "title" -> SearchMode.TITLE; "content" -> SearchMode.CONTENT; "title_content" -> SearchMode.TITLE_CONTENT
                    "advanced" -> SearchMode.ADVANCED; else -> throw DeepLinkError("Ungültiger search_mode: $m")
                })
            }

            val asn = p("asn")
            if (asn != null) s = s.copy(asn = when (asn) {
                "any" -> AsnFilter.Any; "null" -> AsnFilter.IsNull; "not_null" -> AsnFilter.IsNotNull
                else -> AsnFilter.EqualTo(asn.toIntOrNull() ?: throw DeepLinkError("Ungültige ASN: $asn"))
            }) else {
                p("asn_gt")?.let { s = s.copy(asn = AsnFilter.GreaterThan(it.toIntOrNull() ?: throw DeepLinkError("Ungültige ASN: $it"))) }
                p("asn_lt")?.let { s = s.copy(asn = AsnFilter.LessThan(it.toIntOrNull() ?: throw DeepLinkError("Ungültige ASN: $it"))) }
            }

            fun date(field: String, cur: DateFilter): DateFilter {
                var d = cur
                p("date_$field")?.let { v ->
                    d = when (v) {
                        "any" -> DateFilter.Any
                        "within_1w" -> DateFilter.Range(DateRange.Within(-1, DateUnit.WEEK))
                        "within_1m" -> DateFilter.Range(DateRange.Within(-1, DateUnit.MONTH))
                        "within_3m" -> DateFilter.Range(DateRange.Within(-3, DateUnit.MONTH))
                        "within_1y" -> DateFilter.Range(DateRange.Within(-1, DateUnit.YEAR))
                        else -> throw DeepLinkError("Ungültiges Datum: $v")
                    }
                }
                fun parse(v: String) = runCatching { LocalDate.parse(v) }.getOrNull() ?: throw DeepLinkError("Ungültiges Datum: $v")
                val from = p("date_${field}_from")?.let(::parse)
                val to = p("date_${field}_to")?.let(::parse)
                if (from != null || to != null) {
                    val b = d as? DateFilter.Between ?: DateFilter.Between(null, null)
                    d = DateFilter.Between(from ?: b.start, to ?: b.end)
                }
                return d
            }
            s = s.copy(created = date("created", s.created), added = date("added", s.added), modified = date("modified", s.modified))

            p("sort_field")?.let { f ->
                val raw = when (f) { "asn" -> SortField.ASN.raw; "correspondent" -> SortField.CORRESPONDENT.raw; "document_type" -> SortField.DOCUMENT_TYPE.raw; "storage_path" -> SortField.STORAGE_PATH.raw; else -> f }
                if (!Regex("^[a-z_0-9]+$").matches(raw)) throw DeepLinkError("Ungültige Sortierung: $f")
                s = s.copy(sorting = s.sorting.copy(field = SortField(raw)))
            }
            p("sort_order")?.let { o ->
                s = s.copy(sorting = s.sorting.copy(descending = when (o) {
                    "asc", "ascending" -> false; "desc", "descending" -> true; else -> throw DeepLinkError("Ungültige Sortierung: $o")
                }))
            }
            return s.copy(savedView = null)
        }
    }

    companion object {
        val EDIT_FIELDS = setOf("title", "tags", "asn", "correspondent", "documentType", "date", "storagePath", "owner", "customFields", "notes")
        private val FILTER_SETTINGS = setOf("tags", "correspondent", "documentType", "storagePath", "asn", "date", "customField")

        fun parse(url: String): DeepLink {
            val uri = runCatching { URI(url) }.getOrElse { throw DeepLinkError("Ungültiges Format") }
            if (uri.scheme != "x-paperless") throw DeepLinkError("Ungültiges Format")
            if (uri.host != "v1") throw DeepLinkError("Nicht unterstützte Version: ${uri.host}")
            val segs = (uri.rawPath ?: "").split('/').filter { it.isNotEmpty() }
            val params = (uri.rawQuery ?: "").split('&').filter { it.isNotEmpty() }.associate {
                val k = it.substringBefore('=')
                URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
            }
            val server = params["server"]?.takeIf { it.isNotBlank() }
            return when (segs.firstOrNull()) {
                "document" -> {
                    val id = segs.getOrNull(1)?.toIntOrNull() ?: throw DeepLinkError("Fehlende oder ungültige Dokument-ID")
                    val edit = when (val e = params["edit"]) {
                        null, "false", "0", "no" -> null
                        "true", "1", "yes" -> ""
                        in EDIT_FIELDS -> e
                        else -> throw DeepLinkError("Ungültiger edit-Wert: $e")
                    }
                    Document(id, edit, server)
                }
                "scan" -> Scan(server)
                "clear_filter" -> ClearFilter(server)
                "close_filter" -> CloseFilter(server)
                "open_filter" -> {
                    val setting = segs.getOrNull(1)?.takeIf { it in FILTER_SETTINGS } ?: throw DeepLinkError("Ungültiger Filter: ${segs.getOrNull(1)}")
                    OpenFilter(setting, server)
                }
                "set_filter" -> SetFilter(params - "server", server).also { it.apply(FilterState()) } // validate eagerly
                else -> throw DeepLinkError("Unbekannte Ressource: ${segs.firstOrNull()}")
            }
        }
    }
}

class DeepLinkError(message: String) : Exception(message)
