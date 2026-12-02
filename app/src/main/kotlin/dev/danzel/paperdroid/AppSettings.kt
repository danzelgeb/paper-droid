package dev.danzel.paperdroid

import android.content.Context
import dev.danzel.paperdroid.model.SearchMode
import dev.danzel.paperdroid.model.SortField
import dev.danzel.paperdroid.model.Sorting
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class FilterChip { TAGS, CORRESPONDENT, DOCUMENT_TYPE, STORAGE_PATH, OWNER, ASN, DATE, CUSTOM_FIELDS, DUPLICATES, SORT }

data class Prefs(
    val sortField: SortField = SortField.ADDED,
    val sortDescending: Boolean = true,
    val searchMode: SearchMode = SearchMode.TITLE_CONTENT,
    val confirmDelete: Boolean = true,
    val biometricLock: Boolean = false,
    val hideDetailBar: Boolean = false,
    val useFileNameAsTitle: Boolean = false,
    val welcomeSeen: Boolean = false,
    val intentUpload: Boolean = false,
    val filterChips: List<FilterChip> = FilterChip.entries,
    /** Version whose release notes were seen; null on a fresh install. */
    val lastSeenVersion: String? = null,
) {
    val defaultSorting get() = Sorting(sortField, sortDescending)
}

/** App-wide preferences (spec 01 §8.1), immediately effective via [prefs]. */
class AppSettings(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _prefs = MutableStateFlow(read())
    val prefs: StateFlow<Prefs> = _prefs.asStateFlow()

    private fun read() = Prefs(
        sortField = SortField(sp.getString("sort_field", null) ?: SortField.ADDED.raw),
        sortDescending = sp.getBoolean("sort_desc", true),
        searchMode = runCatching { SearchMode.valueOf(sp.getString("search_mode", "")!!) }.getOrDefault(SearchMode.TITLE_CONTENT),
        confirmDelete = sp.getBoolean("confirm_delete", true),
        biometricLock = sp.getBoolean("biometric_lock", false),
        hideDetailBar = sp.getBoolean("hide_detail_bar", false),
        useFileNameAsTitle = sp.getBoolean("filename_title", false),
        welcomeSeen = sp.getBoolean("welcome_seen", false),
        intentUpload = sp.getBoolean("intent_upload", false),
        filterChips = sp.getString("filter_chips", null)?.split(',')?.mapNotNull { n -> FilterChip.entries.firstOrNull { it.name == n } }
            ?: FilterChip.entries,
        lastSeenVersion = sp.getString("last_seen_version", null),
    )

    /** Per-server base URL for share links; blank = use the server URL. */
    fun shareBase(serverId: String): String = sp.getString("share_base_$serverId", "")!!
    fun setShareBase(serverId: String, value: String) = sp.edit().putString("share_base_$serverId", value.trim()).apply()

    fun update(f: (Prefs) -> Prefs) {
        val p = f(_prefs.value)
        sp.edit()
            .putString("sort_field", p.sortField.raw)
            .putBoolean("sort_desc", p.sortDescending)
            .putString("search_mode", p.searchMode.name)
            .putBoolean("confirm_delete", p.confirmDelete)
            .putBoolean("biometric_lock", p.biometricLock)
            .putBoolean("hide_detail_bar", p.hideDetailBar)
            .putBoolean("filename_title", p.useFileNameAsTitle)
            .putBoolean("welcome_seen", p.welcomeSeen)
            .putBoolean("intent_upload", p.intentUpload)
            .putString("filter_chips", p.filterChips.joinToString(",") { it.name })
            .putString("last_seen_version", p.lastSeenVersion)
            .apply()
        _prefs.value = p
    }
}
