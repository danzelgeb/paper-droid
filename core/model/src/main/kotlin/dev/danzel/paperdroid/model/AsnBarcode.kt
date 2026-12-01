package dev.danzel.paperdroid.model

/** Barcode text → ASN (spec 05 §6). All patterns must match the whole string. */
object AsnBarcode {
    private val plain = Regex("(?:ASN)?(\\d+)")

    fun parse(text: String, prefix: String?, host: String?): Int? {
        val t = text.trim()
        val patterns = buildList {
            add(plain)
            prefix?.takeIf { it.isNotEmpty() }?.let { add(Regex("${Regex.escape(it)}(\\d+)")) }
            host?.takeIf { it.isNotEmpty() }?.let { add(Regex("(?:https?://)?${Regex.escape(it)}(?::\\d+)?/asn/(\\d+)/?", RegexOption.IGNORE_CASE)) }
        }
        return patterns.firstNotNullOfOrNull { it.matchEntire(t)?.groupValues?.get(1)?.toIntOrNull() }
    }
}
