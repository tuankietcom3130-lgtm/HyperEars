package dev.hyperears.runtime

import dev.hyperears.integration.EarbudIdentity
import dev.hyperears.integration.OppoEarbudAdapter
import dev.hyperears.integration.RedmiBuds8LiteAdapter
import dev.hyperears.integration.StandardEarbudAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeOwnedDashboardPolicyTest {
    private val redmi = EarbudIdentity("Xiaomi Buds 5 Pro", standardHeadset = true)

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
    fun exactRedmiModelOwnsOnlyItsPrivateDashboardCandidate() {
        val exact = EarbudIdentity("REDMI Buds 8 Lite", standardHeadset = true)
        val selected = requireNotNull(selectDashboardAdapter(exact, true, emptySet(), null)?.create())
        assertEquals(RedmiBuds8LiteAdapter.ID, selected.id)
        assertTrue(retainNativeOwnedDashboardSession(selected))
        assertTrue(allowsNativeOwnedPrivateControl(selected))
        assertFalse(selected.effectiveCapabilities().noiseControl)
        assertEquals(StandardEarbudAdapter.ID, selectDashboardAdapter(exact, true,
            setOf(RedmiBuds8LiteAdapter.ID), null)?.id)
        assertEquals(StandardEarbudAdapter.ID, selectDashboardAdapter(exact, true,
            emptySet(), StandardEarbudAdapter.ID)?.id)
    }

    @Test
    fun renamedRedmiHeadsetHonorsExplicitModelSelection() {
        val renamed = EarbudIdentity("keit's Buds", standardHeadset = true)
        assertEquals(StandardEarbudAdapter.ID, selectDashboardAdapter(renamed, true, emptySet(), null)?.id)
        val selected = requireNotNull(selectDashboardAdapter(renamed, true, emptySet(),
            RedmiBuds8LiteAdapter.ID)?.create())
        assertEquals(RedmiBuds8LiteAdapter.ID, selected.id)
        assertTrue(retainNativeOwnedDashboardSession(selected))
        assertTrue(selected.privateProtocolRequired)
        assertFalse(selected.effectiveCapabilities().noiseControl)
        assertEquals(StandardEarbudAdapter.ID, selectDashboardAdapter(renamed, true,
            setOf(RedmiBuds8LiteAdapter.ID), RedmiBuds8LiteAdapter.ID)?.id)
        assertNull(selectDashboardAdapter(EarbudIdentity("AirPods Pro", true), true,
            emptySet(), RedmiBuds8LiteAdapter.ID))
    }

    @Test
    fun nativeObserverRespectsDisabledStandardAndAppleReservation() {
        assertNull(selectDashboardAdapter(redmi, true, setOf(StandardEarbudAdapter.ID), null))
        assertNull(selectDashboardAdapter(EarbudIdentity("AirPods Pro", true), true, emptySet(), null))
    }
}
