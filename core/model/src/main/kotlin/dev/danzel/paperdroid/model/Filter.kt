package dev.danzel.paperdroid.model

import java.time.LocalDate

sealed interface FilterItem {
    data object Any : FilterItem
    data object NotAssigned : FilterItem
    data class AnyOf(val ids: List<Int>) : FilterItem
    data class NoneOf(val ids: List<Int>) : FilterItem
}

sealed interface TagFilter {
    data object Any : TagFilter
    data object NotAssigned : TagFilter
    data class AnyOf(val ids: List<Int>) : TagFilter
    data class AllOf(val include: List<Int>, val exclude: List<Int>) : TagFilter
}

enum class SearchMode { TITLE, CONTENT, TITLE_CONTENT, ADVANCED }

sealed interface AsnFilter {
    data object Any : AsnFilter
    data object IsNull : AsnFilter
    data object IsNotNull : AsnFilter
    data class EqualTo(val n: Int) : AsnFilter
    data class GreaterThan(val n: Int) : AsnFilter
    data class LessThan(val n: Int) : AsnFilter
}

enum class DateUnit { WEEK, MONTH, YEAR }

sealed interface DateRange {
    data class Within(val n: Int, val unit: DateUnit) : DateRange
    data object CurrentYear : DateRange
    data object CurrentMonth : DateRange
    data object Today : DateRange
    data object Yesterday : DateRange
    data object PreviousWeek : DateRange
    data object PreviousMonth : DateRange
    data object PreviousQuarter : DateRange
    data object PreviousYear : DateRange

    val needsPreviousIntervalsGate: Boolean
        get() = this is PreviousWeek || this is PreviousMonth || this is PreviousQuarter || this is PreviousYear

    /** Encoding inside a full-text `query` (spec 04 §3 step 3). */
    fun encode(): String = when (this) {
        is Within -> "[$n ${unit.name.lowercase()} to now]"
        else -> "\"${keyword}\""
    }

    private val keyword: String
        get() = when (this) {
            CurrentYear -> "this year"; CurrentMonth -> "this month"; Today -> "today"; Yesterday -> "yesterday"
            PreviousWeek -> "previous week"; PreviousMonth -> "previous month"
            PreviousQuarter -> "previous quarter"; PreviousYear -> "previous year"
            is Within -> error("unreachable")
        }

    companion object {
        private val WITHIN = Regex("""^\[\s*(-?\d+)\s+(week|month|year)s?\s+to\s+now\s*]$""", RegexOption.IGNORE_CASE)
        private val KEYWORDS = mapOf(
            "this year" to CurrentYear, "this month" to CurrentMonth, "today" to Today, "yesterday" to Yesterday,
            "previous week" to PreviousWeek, "previous month" to PreviousMonth,
            "previous quarter" to PreviousQuarter, "previous year" to PreviousYear,
        )

        fun parse(s: String): DateRange? {
            val t = s.trim()
            WITHIN.find(t)?.let { m ->
                return Within(m.groupValues[1].toInt(), DateUnit.valueOf(m.groupValues[2].uppercase()))
            }
            return KEYWORDS[t.removeSurrounding("\"").lowercase()]
        }
    }
}

sealed interface DateFilter {
    data object Any : DateFilter
    data class Between(val start: LocalDate?, val end: LocalDate?) : DateFilter
    data class Range(val range: DateRange) : DateFilter
}

enum class DuplicatesFilter { ANY, WITH, WITHOUT }

@JvmInline
value class SortField(val raw: String) {
    companion object {
        val ASN = SortField("archive_serial_number")
        val CORRESPONDENT = SortField("correspondent__name")
        val TITLE = SortField("title")
        val DOCUMENT_TYPE = SortField("document_type__name")
        val CREATED = SortField("created")
        val ADDED = SortField("added")
        val MODIFIED = SortField("modified")
        val STORAGE_PATH = SortField("storage_path__name")
        val OWNER = SortField("owner")
        val NOTES = SortField("notes")
        val PAGE_COUNT = SortField("page_count")
        val SCORE = SortField("score")
        val KNOWN = listOf(ASN, CORRESPONDENT, TITLE, DOCUMENT_TYPE, CREATED, ADDED, MODIFIED, STORAGE_PATH, OWNER, NOTES, PAGE_COUNT, SCORE)
        fun customField(id: Int) = SortField("custom_field_$id")
    }

    val customFieldId: Int? get() = raw.removePrefix("custom_field_").takeIf { raw.startsWith("custom_field_") }?.toIntOrNull()
}

data class Sorting(val field: SortField = SortField.ASN, val descending: Boolean = true) {
    /** `ordering` param; [stable] appends `,id` as tie-breaker (spec 04 §6). */
    fun ordering(stable: Boolean = true): String {
        val prefix = if (descending) "-" else ""
        val tail = if (stable && field.raw != "id") ",id" else ""
        return prefix + field.raw + tail
    }
}

data class FilterState(
    val correspondent: FilterItem = FilterItem.Any,
    val documentType: FilterItem = FilterItem.Any,
    val storagePath: FilterItem = FilterItem.Any,
    val owner: FilterItem = FilterItem.Any,
    val tags: TagFilter = TagFilter.Any,
    val searchText: String = "",
    val searchMode: SearchMode = SearchMode.TITLE,
    val asn: AsnFilter = AsnFilter.Any,
    val created: DateFilter = DateFilter.Any,
    val added: DateFilter = DateFilter.Any,
    val modified: DateFilter = DateFilter.Any,
    val customField: CustomFieldQuery? = null,
    val duplicates: DuplicatesFilter = DuplicatesFilter.ANY,
    val sorting: Sorting = Sorting(),
    val savedView: Int? = null,
    val remaining: List<FilterRule> = emptyList(),
) {
    val activeCount: Int
        get() = listOf(
            correspondent != FilterItem.Any, documentType != FilterItem.Any, storagePath != FilterItem.Any,
            owner != FilterItem.Any, tags != TagFilter.Any, searchText.isNotBlank(), asn != AsnFilter.Any,
            created != DateFilter.Any || added != DateFilter.Any || modified != DateFilter.Any,
            customField != null, duplicates != DuplicatesFilter.ANY,
        ).count { it }

    val isFiltering: Boolean get() = activeCount > 0 || remaining.isNotEmpty()

    /** Clear filters, keep sorting/search mode. */
    fun cleared() = FilterState(sorting = sorting, searchMode = searchMode)

    /** Canonical form for equality checks ("saved view modified?", cache keys). */
    fun normalized(): FilterState {
        fun FilterItem.n() = when (this) {
            is FilterItem.AnyOf -> FilterItem.AnyOf(ids.distinct().sorted())
            is FilterItem.NoneOf -> FilterItem.NoneOf(ids.distinct().sorted())
            else -> this
        }
        val t = when (val t = tags) {
            is TagFilter.AnyOf -> TagFilter.AnyOf(t.ids.distinct().sorted())
            is TagFilter.AllOf -> TagFilter.AllOf(t.include.distinct().sorted(), t.exclude.distinct().sorted())
            else -> t
        }
        return copy(
            correspondent = correspondent.n(), documentType = documentType.n(), storagePath = storagePath.n(),
            owner = owner.n(), tags = t, searchText = searchText.trim(),
            remaining = remaining.sortedWith(compareBy({ it.ruleType }, { it.value })),
        )
    }

    /** Compare filter content ignoring savedView marker. */
    fun sameFilter(other: FilterState) = normalized().copy(savedView = null) == other.normalized().copy(savedView = null)

    // ---------------------------------------------------------------- state → rules (spec 04 §3)

    fun rules(features: ServerFeatures): List<FilterRule> {
        val out = mutableListOf<FilterRule>()
        val text = searchText.trim()
        val rem = if (text.isNotEmpty()) remaining.filter { it.ruleType != RuleType.FULLTEXT_MORELIKE.id } else remaining
        out += rem

        val indexRules = setOf(RuleType.FULLTEXT_QUERY.id, RuleType.FULLTEXT_MORELIKE.id, RuleType.SIMPLE_TITLE.id, RuleType.SIMPLE_TEXT.id)
        val tantivy = features.tantivySimpleSearch && rem.none { it.ruleType in indexRules }

        val relRanges = buildList {
            (created as? DateFilter.Range)?.let { add("created" to it.range) }
            (added as? DateFilter.Range)?.let { add("added" to it.range) }
            (modified as? DateFilter.Range)?.let { add("modified" to it.range) }
        }
        val fold = tantivy && relRanges.isNotEmpty() && text.isNotEmpty() && searchMode != SearchMode.ADVANCED

        if (text.isNotEmpty() && searchMode != SearchMode.ADVANCED && !fold) {
            val type = when (searchMode) {
                SearchMode.TITLE -> if (tantivy) RuleType.SIMPLE_TITLE else RuleType.TITLE
                SearchMode.TITLE_CONTENT -> if (tantivy) RuleType.SIMPLE_TEXT else RuleType.TITLE_CONTENT
                else -> RuleType.CONTENT
            }
            out += FilterRule(type.id, text)
        }

        val components = buildList {
            if (text.isNotEmpty() && (searchMode == SearchMode.ADVANCED || fold)) add(text)
            relRanges.forEach { (f, r) -> add("$f:${r.encode()}") }
        }
        if (components.isNotEmpty()) out += FilterRule(RuleType.FULLTEXT_QUERY.id, components.joinToString(","))

        fun item(f: FilterItem, nullType: RuleType, anyType: RuleType, noneType: RuleType) {
            when (f) {
                FilterItem.Any -> Unit
                FilterItem.NotAssigned -> out += FilterRule(nullType.id, null)
                is FilterItem.AnyOf -> f.ids.forEach { out += FilterRule(anyType.id, "$it") }
                is FilterItem.NoneOf -> f.ids.forEach { out += FilterRule(noneType.id, "$it") }
            }
        }
        item(correspondent, RuleType.CORRESPONDENT, RuleType.HAS_CORRESPONDENT_ANY, RuleType.DOES_NOT_HAVE_CORRESPONDENT)
        item(documentType, RuleType.DOCUMENT_TYPE, RuleType.HAS_DOCUMENT_TYPE_ANY, RuleType.DOES_NOT_HAVE_DOCUMENT_TYPE)
        item(storagePath, RuleType.STORAGE_PATH, RuleType.HAS_STORAGE_PATH_ANY, RuleType.DOES_NOT_HAVE_STORAGE_PATH)

        when (val t = tags) {
            TagFilter.Any -> Unit
            TagFilter.NotAssigned -> out += FilterRule(RuleType.HAS_ANY_TAG.id, "false")
            is TagFilter.AllOf -> {
                t.include.forEach { out += FilterRule(RuleType.HAS_TAGS_ALL.id, "$it") }
                t.exclude.forEach { out += FilterRule(RuleType.DOES_NOT_HAVE_TAG.id, "$it") }
            }
            is TagFilter.AnyOf -> t.ids.forEach { out += FilterRule(RuleType.HAS_TAGS_ANY.id, "$it") }
        }

        when (val o = owner) {
            FilterItem.Any -> Unit
            FilterItem.NotAssigned -> out += FilterRule(RuleType.OWNER_ISNULL.id, "true")
            is FilterItem.AnyOf -> o.ids.forEach { out += FilterRule(RuleType.OWNER_ANY.id, "$it") }
            is FilterItem.NoneOf -> o.ids.forEach { out += FilterRule(RuleType.OWNER_DOES_NOT_INCLUDE.id, "$it") }
        }

        customField?.let { out += FilterRule(RuleType.CUSTOM_FIELDS_QUERY.id, it.toJsonString()) }

        when (val a = asn) {
            AsnFilter.Any -> Unit
            AsnFilter.IsNull -> out += FilterRule(RuleType.ASN_ISNULL.id, "true")
            AsnFilter.IsNotNull -> out += FilterRule(RuleType.ASN_ISNULL.id, "false")
            is AsnFilter.EqualTo -> out += FilterRule(RuleType.ASN.id, "${a.n}")
            is AsnFilter.GreaterThan -> out += FilterRule(RuleType.ASN_GT.id, "${a.n}")
            is AsnFilter.LessThan -> out += FilterRule(RuleType.ASN_LT.id, "${a.n}")
        }

        if (features.hasDuplicatesFilter) when (duplicates) {
            DuplicatesFilter.ANY -> Unit
            DuplicatesFilter.WITH -> out += FilterRule(RuleType.HAS_DUPLICATES.id, "true")
            DuplicatesFilter.WITHOUT -> out += FilterRule(RuleType.HAS_DUPLICATES.id, "false")
        }

        (created as? DateFilter.Between)?.let { b ->
            b.start?.let { out += FilterRule(RuleType.CREATED_FROM.id, Dates.formatDate(it)) }
            b.end?.let { out += FilterRule(RuleType.CREATED_TO.id, Dates.formatDate(it)) }
        }
        (added as? DateFilter.Between)?.let { b ->
            b.start?.let { out += FilterRule(RuleType.ADDED_FROM.id, Dates.formatDate(it)) }
            b.end?.let { out += FilterRule(RuleType.ADDED_TO.id, Dates.formatDate(it)) }
        }
        (modified as? DateFilter.Between)?.let { b ->
            b.start?.let { out += FilterRule(RuleType.MODIFIED_AFTER.id, Dates.formatDate(it.minusDays(1))) }
            b.end?.let { out += FilterRule(RuleType.MODIFIED_BEFORE.id, Dates.formatDate(it.plusDays(1))) }
        }
        return out
    }

    companion object {
        // ------------------------------------------------------------ rules → state (spec 04 §4)

        fun fromRules(
            rules: List<FilterRule>,
            sortField: String? = null,
            sortReverse: Boolean = true,
            savedView: Int? = null,
            base: FilterState = FilterState(),
        ): FilterState {
            var s = base.copy(
                correspondent = FilterItem.Any, documentType = FilterItem.Any, storagePath = FilterItem.Any,
                owner = FilterItem.Any, tags = TagFilter.Any, searchText = "", asn = AsnFilter.Any,
                created = DateFilter.Any, added = DateFilter.Any, modified = DateFilter.Any,
                customField = null, duplicates = DuplicatesFilter.ANY, savedView = savedView, remaining = emptyList(),
            )
            if (sortField != null) s = s.copy(sorting = Sorting(SortField(sortField), sortReverse))
            val remaining = mutableListOf<FilterRule>()

            fun ids(v: String?): List<Int>? = v?.split(',')?.map { it.trim().toIntOrNull() ?: return null }
            fun bool(v: String?) = v?.lowercase()?.let { it == "true" || it == "1" }
            fun date(v: String?) = v?.let(Dates::parseDate)

            fun addAny(cur: FilterItem, add: List<Int>) = FilterItem.AnyOf(((cur as? FilterItem.AnyOf)?.ids ?: emptyList()) + add)
            fun addNone(cur: FilterItem, add: List<Int>) = FilterItem.NoneOf(((cur as? FilterItem.NoneOf)?.ids ?: emptyList()) + add)
            fun between(cur: DateFilter, start: LocalDate? = null, end: LocalDate? = null): DateFilter {
                val b = cur as? DateFilter.Between ?: DateFilter.Between(null, null)
                return DateFilter.Between(start ?: b.start, end ?: b.end)
            }

            for (r in rules) {
                val type = RuleType.of(r.ruleType)
                val v = r.value
                val handled: Boolean = when (type) {
                    RuleType.TITLE, RuleType.SIMPLE_TITLE -> { s = s.copy(searchText = v ?: "", searchMode = SearchMode.TITLE); true }
                    RuleType.TITLE_CONTENT, RuleType.SIMPLE_TEXT -> { s = s.copy(searchText = v ?: "", searchMode = SearchMode.TITLE_CONTENT); true }
                    RuleType.CONTENT -> { s = s.copy(searchText = v ?: "", searchMode = SearchMode.CONTENT); true }
                    RuleType.FULLTEXT_QUERY -> {
                        val parsed = FullTextQuery.parse(v ?: "")
                        parsed.created?.let { s = s.copy(created = DateFilter.Range(it)) }
                        parsed.added?.let { s = s.copy(added = DateFilter.Range(it)) }
                        parsed.modified?.let { s = s.copy(modified = DateFilter.Range(it)) }
                        if (parsed.text.isNotBlank()) s = s.copy(searchText = parsed.text, searchMode = SearchMode.ADVANCED)
                        true
                    }
                    RuleType.CORRESPONDENT, RuleType.DOCUMENT_TYPE, RuleType.STORAGE_PATH -> {
                        val item = if (v == null) FilterItem.NotAssigned else ids(v)?.let { FilterItem.AnyOf(it) }
                        if (item == null) false else {
                            s = when (type) {
                                RuleType.CORRESPONDENT -> s.copy(correspondent = item)
                                RuleType.DOCUMENT_TYPE -> s.copy(documentType = item)
                                else -> s.copy(storagePath = item)
                            }; true
                        }
                    }
                    RuleType.HAS_CORRESPONDENT_ANY -> ids(v)?.let { s = s.copy(correspondent = addAny(s.correspondent, it)) } != null
                    RuleType.DOES_NOT_HAVE_CORRESPONDENT -> ids(v)?.let { s = s.copy(correspondent = addNone(s.correspondent, it)) } != null
                    RuleType.HAS_DOCUMENT_TYPE_ANY -> ids(v)?.let { s = s.copy(documentType = addAny(s.documentType, it)) } != null
                    RuleType.DOES_NOT_HAVE_DOCUMENT_TYPE -> ids(v)?.let { s = s.copy(documentType = addNone(s.documentType, it)) } != null
                    RuleType.HAS_STORAGE_PATH_ANY -> ids(v)?.let { s = s.copy(storagePath = addAny(s.storagePath, it)) } != null
                    RuleType.DOES_NOT_HAVE_STORAGE_PATH -> ids(v)?.let { s = s.copy(storagePath = addNone(s.storagePath, it)) } != null
                    RuleType.OWNER, RuleType.OWNER_ANY -> ids(v)?.let { s = s.copy(owner = addAny(s.owner, it)) } != null
                    RuleType.OWNER_DOES_NOT_INCLUDE -> ids(v)?.let { s = s.copy(owner = addNone(s.owner, it)) } != null
                    RuleType.OWNER_ISNULL -> if (bool(v) == true) { s = s.copy(owner = FilterItem.NotAssigned); true } else false
                    RuleType.HAS_TAGS_ALL, RuleType.DOES_NOT_HAVE_TAG -> ids(v)?.let { list ->
                        val cur = s.tags as? TagFilter.AllOf ?: TagFilter.AllOf(emptyList(), emptyList())
                        s = s.copy(
                            tags = if (type == RuleType.HAS_TAGS_ALL) cur.copy(include = cur.include + list)
                            else cur.copy(exclude = cur.exclude + list)
                        )
                    } != null
                    RuleType.HAS_TAGS_ANY -> ids(v)?.let { list ->
                        s = s.copy(tags = TagFilter.AnyOf(((s.tags as? TagFilter.AnyOf)?.ids ?: emptyList()) + list))
                    } != null
                    RuleType.HAS_ANY_TAG -> if (bool(v) == false) { s = s.copy(tags = TagFilter.NotAssigned); true } else false
                    RuleType.CUSTOM_FIELDS_QUERY -> v?.let(CustomFieldQuery::parse)?.let { s = s.copy(customField = it) } != null
                    RuleType.ASN -> v?.trim()?.toIntOrNull()?.let { s = s.copy(asn = AsnFilter.EqualTo(it)) } != null
                    RuleType.ASN_GT -> v?.trim()?.toIntOrNull()?.let { s = s.copy(asn = AsnFilter.GreaterThan(it)) } != null
                    RuleType.ASN_LT -> v?.trim()?.toIntOrNull()?.let { s = s.copy(asn = AsnFilter.LessThan(it)) } != null
                    RuleType.ASN_ISNULL -> bool(v)?.let { s = s.copy(asn = if (it) AsnFilter.IsNull else AsnFilter.IsNotNull) } != null
                    RuleType.CREATED_FROM -> date(v)?.let { s = s.copy(created = between(s.created, start = it)) } != null
                    RuleType.CREATED_TO -> date(v)?.let { s = s.copy(created = between(s.created, end = it)) } != null
                    RuleType.ADDED_FROM -> date(v)?.let { s = s.copy(added = between(s.added, start = it)) } != null
                    RuleType.ADDED_TO -> date(v)?.let { s = s.copy(added = between(s.added, end = it)) } != null
                    RuleType.MODIFIED_AFTER -> date(v)?.let { s = s.copy(modified = between(s.modified, start = it.plusDays(1))) } != null
                    RuleType.MODIFIED_BEFORE -> date(v)?.let { s = s.copy(modified = between(s.modified, end = it.minusDays(1))) } != null
                    RuleType.HAS_DUPLICATES -> bool(v)?.let { s = s.copy(duplicates = if (it) DuplicatesFilter.WITH else DuplicatesFilter.WITHOUT) } != null
                    else -> false
                }
                if (!handled) remaining += r
            }
            return s.copy(remaining = remaining)
        }
    }
}

/** Parses `created:…`, `added:…`, `modified:…` components out of a full-text query (spec 04 §4). */
data class FullTextQuery(val text: String, val created: DateRange?, val added: DateRange?, val modified: DateRange?) {
    companion object {
        fun parse(q: String): FullTextQuery {
            val tokens = tokenize(q)
            var created: DateRange? = null
            var added: DateRange? = null
            var modified: DateRange? = null
            val rest = mutableListOf<String>()
            for (t in tokens) {
                val i = t.indexOf(':')
                val key = if (i > 0) t.substring(0, i).lowercase() else null
                val range = if (key in setOf("created", "added", "modified")) DateRange.parse(t.substring(i + 1)) else null
                when {
                    range != null && key == "created" && created == null -> created = range
                    range != null && key == "added" && added == null -> added = range
                    range != null && key == "modified" && modified == null -> modified = range
                    else -> rest += t
                }
            }
            val text = if (created == null && added == null && modified == null) q.trim() else rest.joinToString(" ")
            return FullTextQuery(text, created, added, modified)
        }

        /** Split on commas/whitespace, keeping `[...]` and `"..."` together. */
        internal fun tokenize(q: String): List<String> {
            val out = mutableListOf<String>()
            val sb = StringBuilder()
            var depth = 0
            var quoted = false
            for (c in q) {
                when {
                    c == '"' -> { quoted = !quoted; sb.append(c) }
                    !quoted && c == '[' -> { depth++; sb.append(c) }
                    !quoted && c == ']' -> { depth = maxOf(0, depth - 1); sb.append(c) }
                    !quoted && depth == 0 && (c == ',' || c.isWhitespace()) -> {
                        if (sb.isNotEmpty()) out += sb.toString(); sb.clear()
                    }
                    else -> sb.append(c)
                }
            }
            if (sb.isNotEmpty()) out += sb.toString()
            return out
        }
    }
}
