package dev.danzel.paperdroid.data.sync

import dev.danzel.paperdroid.data.OfflineMode
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncPlanTest {
    private fun srv(id: String, sweep: Long?, cred: Credential = Credential.PRESENT, mode: OfflineMode = OfflineMode.RECENT, cell: Boolean = false) =
        ServerSnapshot(id, cred, mode, cell, sweep)

    @Test fun credentialsAndThrottle() {
        val now = 1_000_000L
        val plan = SyncPlan.plan(
            listOf(srv("a", now - 1000), srv("b", null), srv("c", now - 10 * 60_000), srv("d", 0, Credential.MISSING), srv("e", 0, Credential.UNREADABLE)),
            now, LinkCost.UNMETERED,
        )
        // "a" throttled, "e" skipped, never-synced "b" first
        assertEquals(listOf("b", "d", "c"), plan.map { it.serverId })
        assertEquals(PlannedSync.MarkNeedsAuth("d"), plan[1])
    }

    @Test fun forcedBypassesThrottle() {
        val plan = SyncPlan.plan(listOf(srv("a", 999)), 1000, LinkCost.METERED, forced = setOf("a"))
        assertEquals(1, plan.size)
    }

    @Test fun lowDataAndOfflinePause() {
        assertEquals(emptyList<PlannedSync>(), SyncPlan.plan(listOf(srv("a", null)), 0, LinkCost.LOW_DATA))
        assertEquals(emptyList<PlannedSync>(), SyncPlan.plan(listOf(srv("a", null)), 0, LinkCost.OFFLINE))
    }

    @Test fun fillOnlyForLibraryOnSuitableLink() {
        fun phases(mode: OfflineMode, link: LinkCost, cell: Boolean) =
            (SyncPlan.plan(listOf(srv("a", null, mode = mode, cell = cell)), 0, link, full = true).single() as PlannedSync.Run).phases
        assertEquals(true, SyncPhase.FILL in phases(OfflineMode.LIBRARY, LinkCost.UNMETERED, false))
        assertEquals(false, SyncPhase.FILL in phases(OfflineMode.LIBRARY, LinkCost.METERED, false))
        assertEquals(true, SyncPhase.FILL in phases(OfflineMode.LIBRARY, LinkCost.METERED, true))
        assertEquals(false, SyncPhase.FILL in phases(OfflineMode.RECENT, LinkCost.UNMETERED, false))
    }
}
