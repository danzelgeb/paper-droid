package dev.danzel.paperdroid.data

import android.content.Context
import dev.danzel.paperdroid.network.TransferCategory
import dev.danzel.paperdroid.network.TransferListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Transferred bytes per category since [since] (spec 01 §8.2), persisted every few seconds. */
class TransferStats(context: Context, scope: CoroutineScope) : TransferListener {
    private val sp = context.getSharedPreferences("transfer_stats", Context.MODE_PRIVATE)
    private val _bytes = MutableStateFlow(TransferCategory.entries.associateWith { sp.getLong(it.name, 0) })
    val bytes: StateFlow<Map<TransferCategory, Long>> = _bytes.asStateFlow()
    val since: Long get() = sp.getLong("since", 0).takeIf { it > 0 } ?: System.currentTimeMillis().also { sp.edit().putLong("since", it).apply() }
    @Volatile private var dirty = false

    init {
        scope.launch {
            while (true) {
                delay(5_000)
                if (dirty) flush()
            }
        }
    }

    override fun onBytes(category: TransferCategory, bytes: Long) {
        _bytes.update { it + (category to (it[category] ?: 0) + bytes) }
        dirty = true
    }

    private fun flush() {
        dirty = false
        sp.edit().apply { _bytes.value.forEach { (k, v) -> putLong(k.name, v) } }.apply()
    }

    fun reset() {
        _bytes.value = TransferCategory.entries.associateWith { 0L }
        sp.edit().clear().putLong("since", System.currentTimeMillis()).apply()
    }
}
