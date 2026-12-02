package com.rangelreale.multimed.ui.home

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeoutOrNull

/** How Home answers a take request (the alarm's or the banner's Take, an overdue widget row). */
object TakeRequest {
    /** How long a loaded state without the medicine waits for one that lists it. */
    const val GRACE_MS = 3_000L

    /**
     * The medicine to open the take sheet for: waits for a loaded state, then up to [graceMs] for
     * one that lists [medicineId] (a change just made, e.g. a reactivation, may not show yet).
     * Null if it never does: the medicine is not active.
     */
    suspend fun await(states: Flow<HomeState>, medicineId: Long, graceMs: Long = GRACE_MS): TakeChoice? {
        val loaded = states.filter { it.loaded }
        loaded.first().choice(medicineId)?.let { return it }
        return withTimeoutOrNull(graceMs) { loaded.mapNotNull { it.choice(medicineId) }.first() }
    }

    private fun HomeState.choice(medicineId: Long) = choices.firstOrNull { it.medicine.id == medicineId }
}

/**
 * Shares Home's state while it is shown, and [stopTimeoutMs] longer. Once it stops, the state
 * goes back to not loaded: a stale one (from before a change on another tab) is never shown or
 * acted on.
 */
fun Flow<HomeState>.homeStateIn(scope: CoroutineScope, stopTimeoutMs: Long = 5_000): StateFlow<HomeState> =
    stateIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMs, replayExpirationMillis = 0), HomeState())
