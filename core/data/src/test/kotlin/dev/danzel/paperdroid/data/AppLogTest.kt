package dev.danzel.paperdroid.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLogTest {
    @Test fun masksHostsAndTokens() {
        assertEquals("GET https://***/api/documents/", AppLog.mask("GET https://paperless.example.com:8443/api/documents/"))
        assertEquals("Authorization: ***", AppLog.mask("Authorization: abcdef"))
        assertEquals("token=*** rest", AppLog.mask("token=s3cr3t rest"))
        assertEquals("key *** end", AppLog.mask("key 0123456789abcdef0123456789abcdef01234567 end"))
    }
}
