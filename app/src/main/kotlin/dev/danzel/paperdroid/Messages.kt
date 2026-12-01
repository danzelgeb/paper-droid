package dev.danzel.paperdroid

import dev.danzel.paperdroid.network.PaperlessApi
import dev.danzel.paperdroid.network.RequestError
import dev.danzel.paperdroid.network.ServerMessages
import dev.danzel.paperdroid.network.TransportKind
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/** A snackbar message, optionally with a link to the matching help page (spec 01 §10). */
data class Message(val text: String, val helpUrl: String? = null)

/** Central snackbar/toast bus (spec 02 ErrorController), dedupes identical consecutive messages. */
class Messages {
    private val _flow = MutableSharedFlow<Message>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val flow: SharedFlow<Message> = _flow
    private var last: Pair<String, Long>? = null

    fun show(text: String, helpUrl: String? = null) {
        val now = System.currentTimeMillis()
        if (last?.first == text && now - last!!.second < 3000) return
        last = text to now
        _flow.tryEmit(Message(text, helpUrl))
    }

    fun error(e: Throwable, action: String? = null) = show(
        listOfNotNull(action, describe(e)).joinToString(": ").also { dev.danzel.paperdroid.data.AppLog.w("UI", action ?: "error", e) },
        helpUrl(e),
    )

}

/** Help pages for errors users can fix themselves (spec 01 §10). */
object Help {
    private const val BASE = "https://github.com/danzelgeb/paper-droid#"
    const val PERMISSIONS = BASE + "minimum-permissions"
    const val CERTIFICATES = BASE + "certificates-and-mtls"
    const val LOCAL_NETWORK = BASE + "local-network-and-vpn"
    const val VERSION = BASE + "supported-versions"
    const val TROUBLESHOOTING = BASE + "-troubleshooting"
}

fun helpUrl(e: Throwable): String? = when (e) {
    is RequestError.Forbidden -> Help.PERMISSIONS
    is RequestError.UnsupportedVersion -> Help.VERSION
    is RequestError.Transport -> when (e.kind) {
        TransportKind.TLS -> Help.CERTIFICATES
        TransportKind.LOCAL_NETWORK_DENIED, TransportKind.HOST_NOT_FOUND, TransportKind.CONNECTION_REFUSED -> Help.LOCAL_NETWORK
        else -> null
    }
    else -> null
}

/** Human-readable error text (spec 01 §10). */
fun describe(e: Throwable): String = when (e) {
    is RequestError.Transport -> when (e.kind) {
        TransportKind.OFFLINE -> str(R.string.err_offline)
        TransportKind.HOST_NOT_FOUND -> str(R.string.err_host_not_found)
        TransportKind.TIMEOUT -> str(R.string.err_timeout)
        TransportKind.CONNECTION_LOST -> str(R.string.err_connection_lost)
        TransportKind.CONNECTION_REFUSED -> str(R.string.err_connection_refused)
        TransportKind.TLS -> str(R.string.err_tls)
        TransportKind.LOCAL_NETWORK_DENIED -> str(R.string.err_local_network)
        TransportKind.OTHER -> str(R.string.err_network_other, e.cause?.message ?: "")
    }
    is RequestError.Unauthorized -> str(R.string.err_unauthorized)
    is RequestError.Forbidden -> str(R.string.err_forbidden) + (ServerMessages.extract(e.body)?.let { ": $it" } ?: "")
    is RequestError.UnsupportedVersion -> str(R.string.err_unsupported_version)
    is RequestError.UnexpectedStatus -> str(R.string.err_server_status, e.code) + (e.detail?.let { ": $it" } ?: "")
    is RequestError.InvalidResponse -> str(R.string.err_invalid_response)
    is PaperlessApi.UploadTooLarge -> str(R.string.err_upload_too_large)
    is dev.danzel.paperdroid.model.DeepLinkError -> str(R.string.err_deep_link, e.message ?: "")
    else -> e.message ?: e.javaClass.simpleName
}
