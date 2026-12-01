package dev.danzel.paperdroid

import dev.danzel.paperdroid.network.PaperlessApi
import dev.danzel.paperdroid.network.RequestError
import dev.danzel.paperdroid.network.ServerMessages
import dev.danzel.paperdroid.network.TransportKind
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/** Central snackbar/toast bus (spec 02 ErrorController), dedupes identical consecutive messages. */
class Messages {
    private val _flow = MutableSharedFlow<String>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val flow: SharedFlow<String> = _flow
    private var last: Pair<String, Long>? = null

    fun show(text: String) {
        val now = System.currentTimeMillis()
        if (last?.first == text && now - last!!.second < 3000) return
        last = text to now
        _flow.tryEmit(text)
    }

    fun error(e: Throwable, action: String? = null) = show(listOfNotNull(action, describe(e)).joinToString(": "))
}


/** Human-readable error text (spec 01 §10). */
fun describe(e: Throwable): String = when (e) {
    is RequestError.Transport -> when (e.kind) {
        TransportKind.OFFLINE -> "Gerät ist offline"
        TransportKind.HOST_NOT_FOUND -> "Server nicht gefunden (DNS)"
        TransportKind.TIMEOUT -> "Server antwortet nicht (Timeout)"
        TransportKind.CONNECTION_LOST -> "Verbindung abgebrochen"
        TransportKind.CONNECTION_REFUSED -> "Verbindung abgelehnt – läuft der Server?"
        TransportKind.TLS -> "TLS-/Zertifikatsfehler"
        TransportKind.LOCAL_NETWORK_DENIED -> "Zugriff auf lokales Netzwerk verweigert"
        TransportKind.OTHER -> "Netzwerkfehler: ${e.cause?.message ?: ""}"
    }
    is RequestError.Unauthorized -> "Anmeldung abgelaufen – bitte neu anmelden"
    is RequestError.Forbidden -> "Keine Berechtigung" + (ServerMessages.extract(e.body)?.let { ": $it" } ?: "")
    is RequestError.UnsupportedVersion -> "Server-/API-Version nicht unterstützt"
    is RequestError.UnexpectedStatus -> "Serverfehler ${e.code}" + (e.detail?.let { ": $it" } ?: "")
    is RequestError.InvalidResponse -> "Ungültige Serverantwort"
    is PaperlessApi.UploadTooLarge -> "Datei zu groß für den Server"
    else -> e.message ?: e.javaClass.simpleName
}
