package dev.hyperears.runtime

import dev.hyperears.integration.EarbudIdentity
import dev.hyperears.integration.OppoEarbudAdapter
import dev.hyperears.integration.StandardEarbudAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeOwnedDashboardPolicyTest {
    private val redmi = EarbudIdentity("REDMI Buds 8 Lite", standardHeadset = true)

    @Test
    fun nativeOwnedStandardHeadsetRemainsVisibleWithoutPrivateControls() {
        val selected = requireNotNull(selectDashboardAdapter(redmi, true, emptySet(), null)?.create())
        assertEquals(StandardEarbudAdapter.ID, selected.id)
        assertTrue(retainNativeOwnedDashboardSession(selected))
        assertFalse(selected.privateProtocolRequired)
        assertFalse(selected.effectiveCapabilities().noiseControl)
    }

    @Test
    fun nativeOwnershipPreventsForcingACompetingPrivateTransport() {
        val selected = selectDashboardAdapter(redmi, true, emptySet(), OppoEarbudAdapter.ID)
        assertEquals(StandardEarbudAdapter.ID, selected?.id)
        val forced = requireNotNull(selectDashboardAdapter(redmi, false, emptySet(), OppoEarbudAdapter.ID)?.create())
        assertEquals(OppoEarbudAdapter.ID, forced.id)
        assertFalse(retainNativeOwnedDashboardSession(forced))
    }

    @Test
    fun nativeObserverRespectsDisabledStandardAndAppleReservation() {
        assertNull(selectDashboardAdapter(redmi, true, setOf(StandardEarbudAdapter.ID), null))
        assertNull(selectDashboardAdapter(EarbudIdentity("AirPods Pro", true), true, emptySet(), null))
    }
}
