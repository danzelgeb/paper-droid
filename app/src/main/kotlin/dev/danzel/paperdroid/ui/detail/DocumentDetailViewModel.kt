package dev.danzel.paperdroid.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.danzel.paperdroid.AppContainer
import dev.danzel.paperdroid.data.FileKind
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.describe
import dev.danzel.paperdroid.model.Document
import dev.danzel.paperdroid.model.DocumentMetadata
import dev.danzel.paperdroid.model.Note
import dev.danzel.paperdroid.model.ObjectPermissions
import dev.danzel.paperdroid.model.PermissionOp
import dev.danzel.paperdroid.model.PermissionResource
import dev.danzel.paperdroid.model.Permissions
import dev.danzel.paperdroid.model.ShareLink
import dev.danzel.paperdroid.model.Suggestions
import dev.danzel.paperdroid.network.RequestError
import dev.danzel.paperdroid.ui.common.Lookup
import dev.danzel.paperdroid.ui.common.lookup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant

sealed interface FileState {
    data object Idle : FileState
    data class Loading(val refreshing: Boolean) : FileState
    data class Ready(val file: File, val mime: String?, val checking: Boolean = false) : FileState
    data class Failed(val message: String) : FileState
}

data class Access(val canChange: Boolean, val canDelete: Boolean, val readOnlyReason: String?)

@OptIn(ExperimentalCoroutinesApi::class)
class DocumentDetailViewModel(private val c: AppContainer, val session: ServerSession, val id: Int) : ViewModel() {
    val doc: StateFlow<Document?> = session.observeDocument(id).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val lookup: StateFlow<Lookup> = session.lookup().stateIn(viewModelScope, SharingStarted.Eagerly, Lookup())
    val notes: StateFlow<List<Note>?> = session.observeNotes(id).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _file = MutableStateFlow<FileState>(FileState.Idle)
    val file: StateFlow<FileState> = _file.asStateFlow()
    val progress: StateFlow<Float?> = doc.filterNotNull().distinctUntilChangedBy { it.modified }
        .flatMapLatest { session.progress(it, kindFor(it)) }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _suggestions = MutableStateFlow<Suggestions?>(null)
    val suggestions = _suggestions.asStateFlow()
    private val _metadata = MutableStateFlow<DocumentMetadata?>(null)
    val metadata = _metadata.asStateFlow()
    private val _shareLinks = MutableStateFlow<List<ShareLink>?>(null)
    val shareLinks = _shareLinks.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()
    private val _missing = MutableStateFlow(false)
    /** Document doesn't exist (anymore) or no access. */
    val missing = _missing.asStateFlow()
    private val _deleted = MutableStateFlow(false)
    val deleted = _deleted.asStateFlow()

    private var fileJob: Job? = null

    init {
        refresh()
        // (re)load the file whenever the document's modified timestamp changes
        viewModelScope.launch { doc.filterNotNull().distinctUntilChangedBy { it.modified to it.currentVersionId }.collect { loadFile(it) } }
    }

    private fun kindFor(d: Document) = if (d.hasArchive) FileKind.ARCHIVE else FileKind.ORIGINAL

    /** Reload document, notes, suggestions (spec 01 §4.1 pull-to-refresh). */
    fun refresh() = viewModelScope.launch {
        _refreshing.value = true
        try {
            val d = session.refreshDocument(id)
            if (d == null) { _missing.value = true; return@launch }
            launch { runCatching { session.refreshNotes(id) } }
            launch { _suggestions.value = runCatching { session.api.suggestions(id) }.getOrNull() }
            if (_metadata.value != null) loadMetadata()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (doc.value == null) _missing.value = e is RequestError.Forbidden
            c.messages.error(e, "Aktualisieren fehlgeschlagen")
        } finally {
            _refreshing.value = false
        }
    }

    private fun loadFile(d: Document) {
        fileJob?.cancel()
        val prev = _file.value as? FileState.Ready
        fileJob = viewModelScope.launch {
            _file.value = prev?.copy(checking = true) ?: FileState.Loading(false)
            _file.value = try {
                val f = session.documentFile(d, kindFor(d))
                FileState.Ready(f, if (d.hasArchive) "application/pdf" else d.mimeType)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                prev?.copy(checking = false) ?: FileState.Failed(describe(e))
            }
        }
    }

    fun retryFile() { doc.value?.let(::loadFile) }

    /** Original file for sharing (downloads on demand). */
    suspend fun fileForShare(original: Boolean): Pair<File, String?>? {
        val d = doc.value ?: return null
        val kind = if (original || !d.hasArchive) FileKind.ORIGINAL else FileKind.ARCHIVE
        return try {
            session.documentFile(d, kind) to (if (kind == FileKind.ARCHIVE) "application/pdf" else d.mimeType)
        } catch (e: Exception) {
            c.messages.error(e, "Download fehlgeschlagen"); null
        }
    }

    fun access(d: Document, l: Lookup): Access {
        val me = l.me
        val global = l.can(PermissionOp.CHANGE, PermissionResource.DOCUMENT)
        val obj = me == null || ObjectPermissions.canChange(me, d.owner, d.permissions, d.userCanChange)
        val reason = when {
            !global -> "Keine globale Berechtigung zum Ändern von Dokumenten"
            !obj -> "Gehört ${l.userName(d.owner)} – nur lesend"
            else -> null
        }
        val canDelete = l.can(PermissionOp.DELETE, PermissionResource.DOCUMENT) && (me == null || ObjectPermissions.canDelete(me, d.owner))
        return Access(global && obj, canDelete, reason)
    }

    // ------------------------------------------------------------------ writes

    /** PATCH the full document (spec 03 §3.3). Returns true on success. */
    suspend fun save(updated: Document, setPermissions: Permissions? = updated.permissions): Boolean = try {
        session.updateDocument(updated, setPermissions)
        true
    } catch (e: Exception) {
        c.messages.show(
            when (e) {
                is RequestError.Forbidden -> "Ändern nicht erlaubt"
                is RequestError.Transport -> "Nicht gespeichert – ${describe(e)}"
                else -> "Speichern fehlgeschlagen: ${describe(e)}"
            }
        )
        false
    }

    fun update(transform: (Document) -> Document) = viewModelScope.launch { doc.value?.let { save(transform(it)) } }

    fun delete() = viewModelScope.launch {
        try {
            session.deleteDocument(id)
            _deleted.value = true
        } catch (e: Exception) {
            c.messages.show(if (e is RequestError.Forbidden) "Löschen nicht erlaubt" else "Löschen fehlgeschlagen: ${describe(e)}")
        }
    }

    fun addNote(text: String) = viewModelScope.launch {
        try { session.addNote(id, text) } catch (e: Exception) { c.messages.error(e, "Notiz nicht gespeichert") }
    }

    fun deleteNote(noteId: Int) = viewModelScope.launch {
        try { session.deleteNote(id, noteId) } catch (e: Exception) { c.messages.error(e, "Notiz nicht gelöscht") }
    }

    fun loadMetadata() = viewModelScope.launch {
        try { _metadata.value = session.api.metadata(id) } catch (e: Exception) { c.messages.error(e, "Metadaten") }
    }

    fun loadShareLinks() = viewModelScope.launch {
        try { _shareLinks.value = session.api.shareLinks(id) } catch (e: Exception) { c.messages.error(e, "Share-Links") }
    }

    fun createShareLink(expiration: Instant?, archive: Boolean) = viewModelScope.launch {
        try {
            session.api.createShareLink(id, expiration, archive)
            _shareLinks.value = session.api.shareLinks(id)
        } catch (e: Exception) { c.messages.error(e, "Share-Link anlegen") }
    }

    fun deleteShareLink(linkId: Int) = viewModelScope.launch {
        try {
            session.api.deleteShareLink(linkId)
            _shareLinks.value = _shareLinks.value?.filterNot { it.id == linkId }
        } catch (e: Exception) { c.messages.error(e, "Share-Link löschen") }
    }

    fun toast(text: String) = c.messages.show(text)

    suspend fun nextAsn(): Int? = try { session.api.nextAsn() } catch (e: Exception) { c.messages.error(e, "Nächste ASN"); null }

    /** Another document with this ASN (spec 01 §4.2), null if free. */
    suspend fun asnOwner(asn: Int): Document? = runCatching { session.documentByAsn(asn) }.getOrNull()?.takeIf { it.id != id }

}
