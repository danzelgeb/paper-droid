package dev.danzel.paperdroid.data.sync

import dev.danzel.paperdroid.data.OfflineMode

/** Sync phases, always run in this order (spec 02 §5.1). */
enum class SyncPhase { ELEMENTS, RECONCILE, SEED, FILL, FILES }

enum class Credential { PRESENT, MISSING, UNREADABLE }

/** Cost of the current link (spec 02 §5.2). */
enum class LinkCost { UNMETERED, METERED, LOW_DATA, OFFLINE }

data class ServerSnapshot(
    val id: String,
    val credential: Credential,
    val mode: OfflineMode,
    val syncOverCellular: Boolean,
    val lastSweepAt: Long?,
    /** Whole-library fill older than 24 h (backstop, spec 02 §5.1). */
    val fillDue: Boolean = false,
)

sealed interface PlannedSync {
    val serverId: String
    data class MarkNeedsAuth(override val serverId: String) : PlannedSync
    data class Run(override val serverId: String, val phases: List<SyncPhase>) : PlannedSync
}

/** Pure planning of a sync round (spec 02 §5.2). */
object SyncPlan {
    const val THROTTLE_MS = 5 * 60_000L

    fun plan(
        servers: List<ServerSnapshot>,
        now: Long,
        link: LinkCost,
        forced: Set<String> = emptySet(),
        full: Boolean = false,
        throttleMs: Long = THROTTLE_MS,
    ): List<PlannedSync> {
        val out = mutableListOf<PlannedSync>()
        // never-synced servers first, then the oldest sweep
        val ordered = servers.sortedWith(compareBy<ServerSnapshot> { it.lastSweepAt != null }.thenBy { it.lastSweepAt ?: 0 })
        for (s in ordered) {
            when (s.credential) {
                Credential.MISSING -> { out += PlannedSync.MarkNeedsAuth(s.id); continue }
                Credential.UNREADABLE -> continue // device locked: try again next time
                Credential.PRESENT -> Unit
            }
            if (link == LinkCost.OFFLINE || link == LinkCost.LOW_DATA) continue
            val isForced = s.id in forced || s.lastSweepAt == null
            if (!isForced && s.lastSweepAt != null && now - s.lastSweepAt < throttleMs) continue
            val heavyAllowed = s.mode == OfflineMode.LIBRARY && (link == LinkCost.UNMETERED || s.syncOverCellular)
            val phases = buildList {
                add(SyncPhase.ELEMENTS); add(SyncPhase.RECONCILE); add(SyncPhase.SEED)
                if ((full || s.fillDue) && heavyAllowed) add(SyncPhase.FILL)
                // kept-offline files download on any connection; whole-library files only when heavy sync is allowed
                add(SyncPhase.FILES)
            }
            out += PlannedSync.Run(s.id, phases)
        }
        return out
    }
}
