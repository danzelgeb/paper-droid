package dev.danzel.paperdroid.ui.documents

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.danzel.paperdroid.AppContainer
import dev.danzel.paperdroid.data.ListSnapshot
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.describe
import dev.danzel.paperdroid.model.Document
import dev.danzel.paperdroid.model.FilterState
import dev.danzel.paperdroid.model.ObjectPermissions
import dev.danzel.paperdroid.model.SavedView
import dev.danzel.paperdroid.model.SortField
import dev.danzel.paperdroid.model.Sorting
import dev.danzel.paperdroid.network.Bodies
import dev.danzel.paperdroid.network.ElementKind
import dev.danzel.paperdroid.network.RequestError
import dev.danzel.paperdroid.ui.common.Lookup
import dev.danzel.paperdroid.ui.common.lookup
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoadState(val refreshing: Boolean = false, val loadingMore: Boolean = false, val error: Throwable? = null)

/** UI state of the document list for one server (spec 01 §3). */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class DocumentListViewModel(private val c: AppContainer, val session: ServerSession) : ViewModel() {
    private val prefs = c.settings.prefs.value

    private val _filter = MutableStateFlow(FilterState(sorting = prefs.defaultSorting, searchMode = prefs.searchMode))
    val filter: StateFlow<FilterState> = _filter.asStateFlow()

    /** Raw search text (debounced into [filter]). */
    private val _search = MutableStateFlow("")
    val search: StateFlow<String> = _search.asStateFlow()

    val lookup: StateFlow<Lookup> = session.lookup().stateIn(viewModelScope, SharingStarted.Eagerly, Lookup())

    private val key = _filter.map { session.queryKey(it) }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, session.queryKey(_filter.value))

    val snapshot: StateFlow<ListSnapshot?> = key.flatMapLatest { session.observeList(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _load = MutableStateFlow(LoadState())
    val load: StateFlow<LoadState> = _load.asStateFlow()

    val network = c.network.status
    val lastError = session.lastError

    private var loadJob: Job? = null

    /** Filter sheet currently open (hoisted so deep links can open/close it). */
    val openChip = MutableStateFlow<dev.danzel.paperdroid.FilterChip?>(null)

    init {
        viewModelScope.launch { _search.debounce(500).distinctUntilChanged().collect { t -> _filter.update { it.copy(searchText = t) } } }
        viewModelScope.launch { key.collect { refresh() } }
        // retry after connectivity/VPN changes (spec 01 §10)
        viewModelScope.launch { c.network.changes.drop(1).collect { if (_load.value.error != null) refresh(); refreshElements() } }
        // react to changed default sort/search mode immediately
        viewModelScope.launch {
            c.settings.prefs.drop(1).collect { p ->
                if (_filter.value.savedView == null) _filter.update { it.copy(sorting = p.defaultSorting, searchMode = p.searchMode) }
            }
        }
        refreshElements()
        viewModelScope.launch {
            c.filterCommands.collect { cmd ->
                when (cmd) {
                    dev.danzel.paperdroid.FilterCommand.Clear -> resetFilter()
                    dev.danzel.paperdroid.FilterCommand.Close -> openChip.value = null
                    is dev.danzel.paperdroid.FilterCommand.Open -> openChip.value = cmd.chip
                    is dev.danzel.paperdroid.FilterCommand.Set -> try {
                        val next = cmd.link.apply(_filter.value)
                        _search.value = next.searchText
                        _filter.value = next
                    } catch (e: Exception) { c.messages.show("Ungültiger Deep Link: ${e.message}") }
                }
            }
        }
    }

    fun refreshElements() = viewModelScope.launch { runCatching { session.refreshElements() } }

    /** Reload first page (pull-to-refresh forces elements too). */
    fun refresh(force: Boolean = false) {
        loadJob?.cancel()
        val f = _filter.value
        loadJob = viewModelScope.launch {
            _load.value = LoadState(refreshing = true)
            if (force) runCatching { session.refreshElements() }
            _load.value = try {
                session.loadPage(f, 1)
                LoadState()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                LoadState(error = e)
            }
        }
    }

    /** Infinite scroll: load the page containing the first missing position. */
    fun loadMore() {
        val snap = snapshot.value ?: return
        val total = snap.total ?: return
        if (_load.value.refreshing || _load.value.loadingMore) return
        val firstMissing = snap.items.indexOfFirst { it == null }.takeIf { it >= 0 } ?: snap.items.size
        if (firstMissing >= total) return
        val page = firstMissing / ServerSession.PAGE_SIZE + 1
        val f = _filter.value
        loadJob = viewModelScope.launch {
            _load.update { it.copy(loadingMore = true) }
            try {
                session.loadPage(f, page)
                _load.value = LoadState()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _load.value = LoadState(error = e)
            }
        }
    }

    // ------------------------------------------------------------------ filter

    fun setSearch(t: String) { _search.value = t }

    fun setFilter(f: FilterState) { _filter.value = f }
    fun updateFilter(f: (FilterState) -> FilterState) = _filter.update(f)

    fun resetFilter() {
        _search.value = ""
        _filter.update { it.cleared().copy(savedView = it.savedView) }
    }

    fun selectView(view: SavedView?) {
        _search.value = ""
        val p = c.settings.prefs.value
        _filter.value = if (view == null) FilterState(sorting = p.defaultSorting, searchMode = p.searchMode)
        else viewState(view)
        if (view != null) _search.value = _filter.value.searchText
    }

    private fun viewState(v: SavedView) = FilterState.fromRules(
        v.filterRules, v.sortField ?: SortField.CREATED.raw, v.sortReverse, v.id,
        base = FilterState(searchMode = c.settings.prefs.value.searchMode),
    )

    val activeView: SavedView? get() = _filter.value.savedView?.let { id -> lookup.value.savedViews.firstOrNull { it.id == id } }

    /** Saved view active and filter differs from its stored rules (spec 01 §3.4). */
    fun isViewModified(f: FilterState, l: Lookup): Boolean {
        val v = f.savedView?.let { id -> l.savedViews.firstOrNull { it.id == id } } ?: return false
        return !viewState(v).copy(searchMode = f.searchMode).sameFilter(f) ||
            viewState(v).sorting != f.sorting
    }

    fun canChangeView(v: SavedView, l: Lookup): Boolean {
        val me = l.me ?: return true
        return l.can(dev.danzel.paperdroid.model.PermissionOp.CHANGE, dev.danzel.paperdroid.model.PermissionResource.SAVED_VIEW) &&
            (v.userCanChange ?: ObjectPermissions.canChange(me, v.owner, v.permissions))
    }

    fun saveView() {
        val v = activeView ?: return
        val f = _filter.value
        viewModelScope.launch {
            try {
                val body = v.copy(filterRules = f.rules(session.client.features), sortField = f.sorting.field.raw, sortReverse = f.sorting.descending)
                val saved = session.api.updateElement(ElementKind.SAVED_VIEW, v.id, Bodies.savedView(body, create = false), SavedView.serializer())
                session.cacheElement(ElementKind.SAVED_VIEW, SavedView.serializer(), saved, saved.id, saved.name)
                c.messages.show("Ansicht gespeichert")
            } catch (e: Exception) { c.messages.error(e, "Speichern fehlgeschlagen") }
        }
    }

    fun saveAsView(name: String, showInSidebar: Boolean, showOnDashboard: Boolean) {
        val f = _filter.value
        viewModelScope.launch {
            try {
                val body = SavedView(
                    0, name, showOnDashboard, showInSidebar, f.sorting.field.raw, f.sorting.descending, f.rules(session.client.features),
                )
                val saved = session.api.createElement(ElementKind.SAVED_VIEW, Bodies.savedView(body, create = true), SavedView.serializer())
                session.cacheElement(ElementKind.SAVED_VIEW, SavedView.serializer(), saved, saved.id, saved.name)
                _filter.update { it.copy(savedView = saved.id) }
                c.messages.show("Ansicht „$name“ angelegt")
            } catch (e: Exception) { c.messages.error(e, "Speichern fehlgeschlagen") }
        }
    }

    fun discardViewChanges() { activeView?.let(::selectView) }

    // ------------------------------------------------------------------ cell actions

    fun delete(doc: Document) = viewModelScope.launch {
        try { session.deleteDocument(doc.id) } catch (e: Exception) {
            c.messages.show(if (e is RequestError.Forbidden) "Löschen nicht erlaubt: ${doc.title}" else "Löschen fehlgeschlagen: ${describe(e)}")
        }
    }

    fun removeInboxTags(doc: Document) = viewModelScope.launch {
        try { session.removeInboxTags(doc, lookup.value.tags) } catch (e: Exception) {
            c.messages.show(if (e is RequestError.Forbidden) "Ändern nicht erlaubt: ${doc.title}" else "Inbox-Tags entfernen fehlgeschlagen: ${describe(e)}")
        }
    }

    fun hasInboxTags(doc: Document, l: Lookup) = doc.tags.any { l.tagMap[it]?.isInboxTag == true }

}
