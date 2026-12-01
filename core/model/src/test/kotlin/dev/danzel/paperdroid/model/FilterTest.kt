package dev.danzel.paperdroid.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FilterTest {
    private val legacy = ServerFeatures(Version(2, 14, 0), 9)
    private val tantivy = ServerFeatures(Version(3, 2, 0), 10)

    @Test fun specExampleQuery() {
        val s = FilterState(
            tags = TagFilter.AllOf(listOf(5, 1), listOf(9)),
            correspondent = FilterItem.AnyOf(listOf(8, 7)),
            searchText = "strom",
            sorting = Sorting(SortField.CREATED, true),
        )
        val q = RuleQuery.toQuery(s.rules(legacy))
        assertEquals(
            listOf(
                "title__icontains" to "strom",
                "tags__id__all" to "1,5", "tags__id__none" to "9", "correspondent__id__in" to "7,8",
            ).toSet(),
            q.toSet(),
        )
        assertEquals("-created,id", s.sorting.ordering())
    }

    @Test fun nullIdBecomesIsnull() {
        val q = RuleQuery.toQuery(FilterState(correspondent = FilterItem.NotAssigned).rules(legacy))
        assertEquals(listOf("correspondent__isnull" to "1"), q)
    }

    @Test fun tantivyUsesSimpleSearch() {
        val r = FilterState(searchText = "abc", searchMode = SearchMode.TITLE_CONTENT).rules(tantivy)
        assertEquals(listOf(FilterRule(49, "abc")), r)
        val r2 = FilterState(searchText = "abc", searchMode = SearchMode.TITLE_CONTENT).rules(legacy)
        assertEquals(listOf(FilterRule(19, "abc")), r2)
    }

    @Test fun tantivyFoldsTextIntoQueryWithRelativeDates() {
        val s = FilterState(
            searchText = "rechnung", searchMode = SearchMode.TITLE_CONTENT,
            created = DateFilter.Range(DateRange.Within(-1, DateUnit.WEEK)),
            added = DateFilter.Range(DateRange.CurrentMonth),
        )
        assertEquals(listOf(FilterRule(20, "rechnung,created:[-1 week to now],added:\"this month\"")), s.rules(tantivy))
    }

    @Test fun modifiedBetweenShiftsDays() {
        val s = FilterState(modified = DateFilter.Between(LocalDate.of(2024, 3, 1), LocalDate.of(2024, 3, 31)))
        val r = s.rules(legacy)
        assertTrue(FilterRule(16, "2024-02-29") in r)
        assertTrue(FilterRule(15, "2024-04-01") in r)
        assertEquals(s.modified, FilterState.fromRules(r).modified)
    }

    @Test fun roundTripKeepsUnknownRules() {
        val rules = listOf(
            FilterRule(6, "1"), FilterRule(6, "5"), FilterRule(17, "9"), FilterRule(26, "7"),
            FilterRule(99, "x"), FilterRule(5, "true"), FilterRule(44, "2024-01-01"), FilterRule(43, "2024-12-31"),
            FilterRule(18, "false"), FilterRule(34, "true"), FilterRule(42, """["AND",[[4,"gte",100]]]"""),
        )
        val s = FilterState.fromRules(rules)
        assertEquals(TagFilter.AllOf(listOf(1, 5), listOf(9)), s.tags)
        assertEquals(AsnFilter.IsNotNull, s.asn)
        assertEquals(FilterItem.NotAssigned, s.owner)
        assertEquals(listOf(FilterRule(99, "x"), FilterRule(5, "true")), s.remaining)
        val again = FilterState.fromRules(s.rules(legacy))
        assertTrue(s.sameFilter(again))
    }

    @Test fun advancedQueryParsesDates() {
        val s = FilterState.fromRules(listOf(FilterRule(20, "foo bar,created:[-3 month to now],modified:\"previous year\"")))
        assertEquals(SearchMode.ADVANCED, s.searchMode)
        assertEquals("foo bar", s.searchText)
        assertEquals(DateFilter.Range(DateRange.Within(-3, DateUnit.MONTH)), s.created)
        assertEquals(DateFilter.Range(DateRange.PreviousYear), s.modified)
    }

    @Test fun searchTextDropsMoreLike() {
        val s = FilterState(searchText = "x", remaining = listOf(FilterRule(21, "5")))
        assertTrue(s.rules(legacy).none { it.ruleType == 21 })
    }

    @Test fun tantivyFallsBackToLegacyWithIndexRuleInRemaining() {
        val s = FilterState(remaining = listOf(FilterRule(21, "5")))
        assertEquals(listOf(FilterRule(21, "5")), s.rules(tantivy))
        val s2 = s.copy(searchText = "abc", searchMode = SearchMode.TITLE, remaining = listOf(FilterRule(20, "q")))
        // remaining index rule → legacy encoding
        assertTrue(FilterRule(0, "abc") in s2.rules(tantivy))
    }

    @Test fun duplicatesGated() {
        val s = FilterState(duplicates = DuplicatesFilter.WITH)
        assertTrue(s.rules(legacy).isEmpty())
        assertEquals(listOf(FilterRule(50, "true")), s.rules(tantivy))
    }

    @Test fun filterRuleDecodesNumbers() {
        val rules = PaperlessJson.decodeFromString<List<FilterRule>>("""[{"rule_type":6,"value":1},{"rule_type":3,"value":null}]""")
        assertEquals(listOf(FilterRule(6, "1"), FilterRule(3, null)), rules)
        assertEquals("""[{"rule_type":6,"value":"1"},{"rule_type":3,"value":null}]""", PaperlessJson.encodeToString(rules))
    }

    @Test fun customFieldQueryRoundTrip() {
        val json = """["AND",[[4,"gte",100],["OR",[[9,"exists","true"],[11,"icontains","abo"]]]]]"""
        val q = CustomFieldQuery.parse(json)!!
        assertEquals(json, q.toJsonString())
        assertNull(CustomFieldQuery.parse("garbage"))
    }

    @Test fun activeCount() {
        assertEquals(0, FilterState().activeCount)
        assertEquals(2, FilterState(searchText = "a", created = DateFilter.Range(DateRange.Today), added = DateFilter.Range(DateRange.Today)).activeCount)
    }
}
