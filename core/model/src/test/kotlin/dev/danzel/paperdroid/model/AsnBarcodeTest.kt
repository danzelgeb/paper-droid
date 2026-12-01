package dev.danzel.paperdroid.model

import org.junit.Assert.assertEquals
import org.junit.Test

class AsnBarcodeTest {
    @Test fun patterns() {
        assertEquals(123, AsnBarcode.parse("ASN123", null, null))
        assertEquals(42, AsnBarcode.parse("00042", null, null))
        assertEquals(null, AsnBarcode.parse("ASN12X", null, null))
        assertEquals(7, AsnBarcode.parse("P.D-7", "P.D-", null))
        assertEquals(null, AsnBarcode.parse("PXD-7", "P.D-", null))
        assertEquals(9, AsnBarcode.parse("https://paper.example.com/asn/9/", null, "paper.example.com"))
        assertEquals(9, AsnBarcode.parse("paper.example.com/asn/9", null, "paper.example.com"))
        assertEquals(3, AsnBarcode.parse("http://paper.example.com:8000/asn/3", null, "paper.example.com"))
        assertEquals(null, AsnBarcode.parse("https://evil.com/asn/9", null, "paper.example.com"))
    }
}
