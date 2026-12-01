package dev.danzel.paperdroid

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import dev.danzel.paperdroid.data.Connection
import dev.danzel.paperdroid.network.PaperlessApi
import dev.danzel.paperdroid.network.UploadRequest
import dev.danzel.paperdroid.ui.common.lookup
import dev.danzel.paperdroid.ui.upload.ContentUriBody
import dev.danzel.paperdroid.ui.upload.UploadItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Upload without UI (spec 05 §4, Android counterpart of the "Upload Document" App Intent) for
 * automation apps such as Tasker or Automate. Disabled unless the user opts in under Settings,
 * since any installed app could otherwise push files to the server.
 *
 * ```
 * action  dev.danzel.paperdroid.action.UPLOAD
 * data / EXTRA_STREAM   file URI (with read grant)          required
 * server                connection id, host or user@host    optional, default: active server
 * title                 string                               optional
 * document_type         id or name                           optional
 * correspondent         id or name                           optional
 * tags                  comma separated ids or names         optional
 * ```
 * Result: RESULT_OK with extra `task_id`, or RESULT_CANCELED with extra `error`; a toast either way.
 */
class IntentUploadActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        container.scope.launch {
            val result = runCatching { upload(intent) }
            runOnUiThread {
                result.fold(
                    onSuccess = { task ->
                        Toast.makeText(this@IntentUploadActivity, "Upload erfolgreich", Toast.LENGTH_SHORT).show()
                        setResult(RESULT_OK, Intent().putExtra("task_id", task))
                    },
                    onFailure = { e ->
                        val msg = when (e) {
                            is IllegalArgumentException -> e.message ?: "Ungültige Parameter"
                            is PaperlessApi.UploadTooLarge -> "Datei zu groß für den Server (HTTP 413)"
                            else -> describe(e)
                        }
                        Toast.makeText(this@IntentUploadActivity, "Upload fehlgeschlagen: $msg", Toast.LENGTH_LONG).show()
                        setResult(RESULT_CANCELED, Intent().putExtra("error", msg))
                    },
                )
                finish()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun Intent.stream(): Uri? =
        data ?: if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else getParcelableExtra(Intent.EXTRA_STREAM)

    private suspend fun upload(intent: Intent): String {
        val c = container
        require(c.settings.prefs.value.intentUpload) { "Upload per Intent ist in den Einstellungen deaktiviert" }
        val uri = requireNotNull(intent.stream()) { "Keine Datei übergeben" }
        val conns = c.connections.connections.first { it != null }.orEmpty()
        val conn = pickServer(conns, intent.getStringExtra("server"))
        require(!conn.needsAuth) { "Login abgelaufen, in der App neu anmelden" }
        val session = c.sessions.get(conn)
        runCatching { session.refreshElements() }
        val lookup = session.lookup().first()

        val item = UploadItem.from(this, uri)
        val uuid = session.upload(
            UploadRequest(
                fileName = item.name, mimeType = item.mime, body = ContentUriBody(contentResolver, item),
                title = intent.getStringExtra("title")?.trim()?.ifEmpty { null },
                documentType = intent.getStringExtra("document_type")?.let { resolve(it, lookup.documentTypes.map { d -> d.id to d.name }, "Dokumenttyp") },
                correspondent = intent.getStringExtra("correspondent")?.let { resolve(it, lookup.correspondents.map { d -> d.id to d.name }, "Korrespondent") },
                tags = intent.getStringExtra("tags")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
                    ?.map { resolve(it, lookup.tags.map { t -> t.id to t.name }, "Tag") }.orEmpty(),
            )
        )
        return uuid
    }

    private fun pickServer(conns: List<Connection>, query: String?): Connection {
        require(conns.isNotEmpty()) { "Nicht angemeldet – zuerst in der App anmelden" }
        if (query.isNullOrBlank()) return container.connections.active.value ?: conns.first()
        val q = query.trim()
        return conns.firstOrNull { it.id == q }
            ?: conns.firstOrNull { it.label.equals(q, true) }
            ?: conns.filter { it.url.host.equals(q, true) || it.displayName.equals(q, true) }.singleOrNull()
            ?: throw IllegalArgumentException("Server „$q“ nicht gefunden oder nicht eindeutig")
    }

    companion object {
        /** Exact name (case-insensitive) or numeric id; unknown values fail rather than being dropped silently. */
        fun resolve(value: String, items: List<Pair<Int, String>>, what: String): Int {
            val v = value.trim()
            v.toIntOrNull()?.let { id -> if (items.any { it.first == id }) return id }
            return items.firstOrNull { it.second.equals(v, true) }?.first
                ?: throw IllegalArgumentException("$what „$v“ nicht gefunden")
        }
    }
}
