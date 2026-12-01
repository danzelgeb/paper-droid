package dev.danzel.paperdroid.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate

class DeepLinkTest {
    @Test fun document() {
        assertEquals(DeepLink.Document(123, "tags", null), DeepLink.parse("x-paperless://v1/document/123?edit=tags"))
        assertEquals(DeepLink.Document(5, "", "anna@paper.example.com:8000"), DeepLink.parse("x-paperless://v1/document/5?edit=yes&server=anna%40paper.example.com%3A8000"))
        assertEquals(DeepLink.Document(5, null, null), DeepLink.parse("x-paperless://v1/document/5?edit=no"))
        assertThrows(DeepLinkError::class.java) { DeepLink.parse("x-paperless://v1/document/abc") }
        assertThrows(DeepLinkError::class.java) { DeepLink.parse("x-paperless://v1/document/1?edit=Tags") }
        assertThrows(DeepLinkError::class.java) { DeepLink.parse("x-paperless://v2/scan") }
        assertThrows(DeepLinkError::class.java) { DeepLink.parse("x-paperless://v1/foo") }
    }

    @Test fun setFilter() {
        val l = DeepLink.parse("x-paperless://v1/set_filter?tags=1,2,!3&tag_mode=all&correspondent=!4,!5&search=strom&search_mode=title&asn=not_null&date_created=within_3m&date_added_from=2024-01-01&sort_field=asn&sort_order=asc") as DeepLink.SetFilter
        val s = l.apply(FilterState(savedView = 9))
        assertEquals(TagFilter.AllOf(listOf(1, 2), listOf(3)), s.tags)
        assertEquals(FilterItem.NoneOf(listOf(4, 5)), s.correspondent)
        assertEquals("strom", s.searchText)
        assertEquals(SearchMode.TITLE, s.searchMode)
        assertEquals(AsnFilter.IsNotNull, s.asn)
        assertEquals(DateFilter.Range(DateRange.Within(-3, DateUnit.MONTH)), s.created)
        assertEquals(DateFilter.Between(LocalDate.of(2024, 1, 1), null), s.added)
        assertEquals(Sorting(SortField.ASN, false), s.sorting)
        assertEquals(null, s.savedView)
    }

    @Test fun setFilterErrors() {
        assertThrows(DeepLinkError::class.java) { DeepLink.parse("x-paperless://v1/set_filter?tags=1,!3") }
        assertThrows(DeepLinkError::class.java) { DeepLink.parse("x-paperless://v1/set_filter?correspondent=1,!3") }
        assertThrows(DeepLinkError::class.java) { DeepLink.parse("x-paperless://v1/set_filter?asn=x") }
        assertThrows(DeepLinkError::class.java) { DeepLink.parse("x-paperless://v1/set_filter?date_created_from=2024-13-01") }
        assertThrows(DeepLinkError::class.java) { DeepLink.parse("x-paperless://v1/set_filter?sort_order=up") }
    }

    @Test fun others() {
        assertEquals(DeepLink.OpenFilter("tags", null), DeepLink.parse("x-paperless://v1/open_filter/tags"))
        assertEquals(DeepLink.Scan(null), DeepLink.parse("x-paperless://v1/scan"))
        assertEquals(DeepLink.ClearFilter(null), DeepLink.parse("x-paperless://v1/clear_filter"))
    }
}
