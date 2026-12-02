package com.rangelreale.multimed.ui.home

import com.rangelreale.multimed.data.Medicine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TakeRequestTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val gamma = Medicine(id = 7, name = "Gamma", doseText = "1 pill", activeSince = 0)

    @After
    fun stop() = scope.cancel()

    private fun stateWith(vararg medicines: Medicine) =
        HomeState(loaded = true, hasMedicines = true, choices = medicines.map { TakeChoice(it) })

    @Test
    fun opensAMedicineReactivatedWhileHomeWasNotShown() = runBlocking {
        val active = MutableStateFlow(emptyList<Medicine>())
        val states = active.map { stateWith(*it.toTypedArray()) }.homeStateIn(scope, stopTimeoutMs = 50)
        // Home shown: its state is loaded, without Gamma.
        val shown = scope.launch { states.collect {} }
        states.first { it.loaded }
        shown.cancel()
        // Another tab: Home stops collecting, and Gamma is reactivated there.
        delay(300)
        active.value = listOf(gamma)
        // The widget row's Take comes back to Home: the sheet opens for Gamma.
        assertEquals(gamma.id, TakeRequest.await(states, gamma.id, graceMs = 1_000)?.medicine?.id)
    }

    @Test
    fun opensAMedicineListedOnlyByALaterState() = runBlocking {
        val states = MutableStateFlow(stateWith())
        scope.launch {
            delay(100)
            states.value = stateWith(gamma)
        }
        assertEquals(gamma.id, TakeRequest.await(states, gamma.id, graceMs = 1_000)?.medicine?.id)
    }

    @Test
    fun givesUpOnAMedicineThatCannotBeTaken() = runBlocking {
        val states = MutableStateFlow(stateWith())
        assertNull(TakeRequest.await(states, gamma.id, graceMs = 100))
    }
}
