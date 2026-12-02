package dev.danzel.paperdroid

import dev.danzel.paperdroid.ui.settings.isNewer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionTest {
    @Test fun compares() {
        assertTrue(isNewer("v1.0.2", "1.0.1"))
        assertTrue(isNewer("v1.10.0", "1.9.9"))
        assertTrue(isNewer("v2", "1.9.9"))
        assertFalse(isNewer("v1.0.1", "1.0.1"))
        assertFalse(isNewer("v1.0.0", "1.0.1"))
        assertFalse(isNewer("v1.0", "1.0.0"))
    }
}
