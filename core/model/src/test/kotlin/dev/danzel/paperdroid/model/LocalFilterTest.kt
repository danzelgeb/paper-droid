package dev.danzel.paperdroid.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class LocalFilterTest {
    private val doc = Document(id = 1, title = "Stromrechnung März", correspondent = 3, tags = listOf(1, 2), created = LocalDate.of(2024, 3, 5), asn = 42)
    private fun m(vararg p: Pair<String, String>, inbox: Set<Int> = emptySet()) = LocalFilter.matches(doc, p.toList(), inbox, ZoneOffset.UTC)

    @Test fun matchesSimpleParams() {
        assertEquals(true, m("title__icontains" to "strom", "correspondent__id__in" to "3,4", "ordering" to "-created,id"))
        assertEquals(false, m("correspondent__id__none" to "3"))
        assertEquals(true, m("tags__id__all" to "1,2"))
        assertEquals(false, m("tags__id__all" to "1,5"))
        assertEquals(false, m("tags__id__none" to "2"))
        assertEquals(true, m("document_type__isnull" to "1"))
        assertEquals(true, m("archive_serial_number__gt" to "41"))
    }

    @Test fun inboxAndDates() {
        assertEquals(true, m("is_in_inbox" to "1", inbox = setOf(2)))
        assertEquals(false, m("is_in_inbox" to "1", inbox = setOf(9)))
        assertEquals(true, m("created__date__gt" to "2024-03-04"))
        assertEquals(false, m("created__date__lt" to "2024-03-05"))
        assertEquals(true, m("created__date__lte" to "2024-03-05"))
    }

    @Test fun serverOnlyParamsAreUndecided() {
        assertEquals(null, m("query" to "strom"))
        // a definite mismatch still wins over an undecidable param seen later
        assertEquals(false, m("query" to "strom", "correspondent__id" to "9"))
    }
}
