package dev.danzel.paperdroid.ui.upload

import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.str
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.danzel.paperdroid.AppContainer
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.describe
import dev.danzel.paperdroid.model.CustomFieldInstance
import dev.danzel.paperdroid.model.Owner
import dev.danzel.paperdroid.model.Permissions
import dev.danzel.paperdroid.network.PaperlessApi
import dev.danzel.paperdroid.network.UploadRequest
import dev.danzel.paperdroid.ui.common.Lookup
import dev.danzel.paperdroid.ui.common.lookup
import dev.danzel.paperdroid.ui.tasks.TaskTracker
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

data class UploadForm(
    val title: String = "",
    val correspondent: Int? = null,
    val documentType: Int? = null,
    val storagePath: Int? = null,
    val tags: List<Int> = emptyList(),
    val created: LocalDate? = null,
    val asn: Int? = null,
    val customFields: List<CustomFieldInstance> = emptyList(),
    val owner: Owner = Owner.Unset,
    val permissions: Permissions? = null,
)

/** Upload form (spec 01 §5.2); multiple files are uploaded one after another. */
class UploadViewModel(private val c: AppContainer, val session: ServerSession, val items: List<UploadItem>) : ViewModel() {
    val lookup: StateFlow<Lookup> = session.lookup().stateIn(viewModelScope, SharingStarted.Eagerly, Lookup())
    private val tracker = TaskTracker.of(session, c.scope, c.messages)

    var index by mutableStateOf(0)
        private set
    var useFileName by mutableStateOf(c.settings.prefs.value.useFileNameAsTitle)
        private set
    var form by mutableStateOf(initialForm(0))
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var success by mutableStateOf(false)
        private set
    var finished by mutableStateOf(false)
        private set

    init {
        // Share-intent path may target a server that was not active: refresh its master data briefly (spec 05 §3).
        viewModelScope.launch { runCatching { session.refreshElements() } }
    }

    val current get() = items.getOrNull(index)
    val features get() = session.client.features

    private fun initialForm(i: Int, carry: UploadForm? = null): UploadForm {
        val item = items.getOrNull(i)
        val title = if (c.settings.prefs.value.useFileNameAsTitle) item?.baseName ?: "" else ""
        return carry?.copy(title = title, asn = null)
            ?: UploadForm(title = title, tags = c.connections.connections.value?.firstOrNull { it.id == session.id }?.defaultUploadTags.orEmpty())
    }

    fun toggleUseFileName(on: Boolean) {
        useFileName = on
        c.settings.update { it.copy(useFileNameAsTitle = on) }
        form = form.copy(title = if (on) current?.baseName ?: "" else "")
    }

    fun upload() {
        val item = current ?: return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                val f = form
                val uuid = session.upload(
                    UploadRequest(
                        fileName = item.name, mimeType = item.mime, body = ContentUriBody(c.app.contentResolver, item),
                        title = f.title.trim().ifEmpty { null }, correspondent = f.correspondent, documentType = f.documentType,
                        storagePath = f.storagePath, created = f.created, asn = f.asn, tags = f.tags,
                        customFields = f.customFields, owner = f.owner, permissions = f.permissions,
                    )
                )
                tracker.track(uuid)
                success = true
                kotlinx.coroutines.delay(900)
                success = false
                next(f)
            } catch (e: Exception) {
                error = if (e is PaperlessApi.UploadTooLarge) str(R.string.upload_too_large_413) else describe(e)
            } finally {
                busy = false
            }
        }
    }

    fun skip() = next(form)

    private fun next(carry: UploadForm) {
        if (index + 1 >= items.size) { finished = true; return }
        index++
        form = initialForm(index, carry)
    }

    suspend fun nextAsn(): Int? = runCatching { session.api.nextAsn() }.getOrNull()
}
