package dev.danzel.paperdroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class IntentUploadResolveTest {
    private val items = listOf(1 to "Rechnung", 2 to "Vertrag", 42 to "2024")

    @Test fun resolve() {
        assertEquals(1, IntentUploadActivity.resolve("rechnung", items, "Tag"))
        assertEquals(2, IntentUploadActivity.resolve(" 2 ", items, "Tag"))
        assertEquals(42, IntentUploadActivity.resolve("2024", items, "Tag")) // not an id → falls back to name
        assertThrows(IllegalArgumentException::class.java) { IntentUploadActivity.resolve("Brief", items, "Tag") }
    }
}
