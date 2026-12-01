package dev.danzel.paperdroid.network

import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException

enum class TransportKind { OFFLINE, HOST_NOT_FOUND, TIMEOUT, CONNECTION_LOST, CONNECTION_REFUSED, TLS, LOCAL_NETWORK_DENIED, OTHER }

/** Error classification (spec 02 §3.8). */
sealed class RequestError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class InvalidRequest(msg: String) : RequestError(msg)
    class InvalidResponse(msg: String, cause: Throwable? = null) : RequestError(msg, cause)
    class Unauthorized(val body: String?) : RequestError("Unauthorized")
    class Forbidden(val body: String?, val resource: String? = null) : RequestError("Forbidden${resource?.let { " ($it)" } ?: ""}")
    class UnsupportedVersion : RequestError("Unsupported API version")
    class UnexpectedStatus(val code: Int, val body: String?) : RequestError("HTTP $code") {
        val detail: String? get() = ServerMessages.extract(body)
    }
    class Transport(val kind: TransportKind, cause: Throwable) : RequestError("${kind.name}: ${cause.message}", cause)

    companion object {
        fun classify(e: IOException, deviceOnline: Boolean = true): Transport {
            val kind = when {
                !deviceOnline -> TransportKind.OFFLINE
                e is UnknownHostException -> TransportKind.HOST_NOT_FOUND
                e is SocketTimeoutException -> TransportKind.TIMEOUT
                e is SSLException || e.cause is CertificateException -> TransportKind.TLS
                e is ConnectException && e.message?.contains("EPERM") == true -> TransportKind.LOCAL_NETWORK_DENIED
                e is ConnectException || e is NoRouteToHostException -> TransportKind.CONNECTION_REFUSED
                e is EOFException || e is SocketException || e.message?.contains("unexpected end of stream") == true ||
                    e.javaClass.simpleName == "StreamResetException" -> TransportKind.CONNECTION_LOST
                e is InterruptedIOException -> TransportKind.TIMEOUT
                else -> TransportKind.OTHER
            }
            return Transport(kind, e)
        }
    }
}

object ServerMessages {
    /** Pull a human message from `{"detail":…}`, `{"non_field_errors":[…]}` or `{field:[…]}`. */
    fun extract(body: String?): String? {
        if (body.isNullOrBlank()) return null
        val el = runCatching { dev.danzel.paperdroid.model.PaperlessJson.parseToJsonElement(body) }.getOrNull()
            ?: return body.take(300)
        val obj = el as? kotlinx.serialization.json.JsonObject ?: return body.take(300)
        fun flat(e: kotlinx.serialization.json.JsonElement?): String? = when (e) {
            is kotlinx.serialization.json.JsonPrimitive -> e.content
            is kotlinx.serialization.json.JsonArray -> e.mapNotNull(::flat).joinToString("; ")
            is kotlinx.serialization.json.JsonObject -> e.entries.joinToString("; ") { "${it.key}: ${flat(it.value)}" }
            else -> null
        }
        obj["detail"]?.let { return flat(it) }
        obj["non_field_errors"]?.let { return flat(it) }
        return flat(obj)
    }
}
