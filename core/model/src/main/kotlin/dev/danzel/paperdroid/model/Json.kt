package dev.danzel.paperdroid.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Shared JSON config: tolerant to unknown fields and wrong-typed enum-ish values (spec 03 §10). */
val PaperlessJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = true
    isLenient = true
}

object Dates {
    /** Accepts ISO-8601 with/without fraction, with/without offset, or plain YYYY-MM-DD (local midnight). */
    fun parseTimestamp(s: String): Instant? = runCatching { OffsetDateTime.parse(s).toInstant() }.getOrNull()
        ?: runCatching { Instant.parse(s) }.getOrNull()
        ?: runCatching { LocalDateTime.parse(s).atZone(ZoneId.systemDefault()).toInstant() }.getOrNull()
        ?: parseDate(s)?.atStartOfDay(ZoneId.systemDefault())?.toInstant()

    /** `created` is date-only: always the first 10 chars. */
    fun parseDate(s: String): LocalDate? =
        if (s.length < 10) null else runCatching { LocalDate.parse(s.substring(0, 10)) }.getOrNull()

    fun formatDate(d: LocalDate): String = d.format(DateTimeFormatter.ISO_LOCAL_DATE)
    fun formatTimestamp(i: Instant): String = DateTimeFormatter.ISO_INSTANT.format(i)
}

object InstantSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): Instant {
        val s = decoder.decodeString()
        return Dates.parseTimestamp(s) ?: throw IllegalArgumentException("Invalid timestamp: $s")
    }
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(Dates.formatTimestamp(value))
}

object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): LocalDate {
        val s = decoder.decodeString()
        return Dates.parseDate(s) ?: throw IllegalArgumentException("Invalid date: $s")
    }
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(Dates.formatDate(value))
}

// Small JsonElement helpers used across the model.
internal val JsonElement?.asIntOrNull: Int?
    get() = (this as? JsonPrimitive)?.let { it.intOrNull ?: it.content.trim().toIntOrNull() }

internal val JsonElement?.asStringOrNull: String?
    get() = (this as? JsonPrimitive)?.takeIf { this !is JsonNull }?.content

internal val JsonElement?.asBoolOrNull: Boolean?
    get() = (this as? JsonPrimitive)?.let { it.booleanOrNull ?: it.content.toBooleanStrictOrNull() }

internal fun JsonElement?.asArrayOrNull(): JsonArray? = this as? JsonArray
