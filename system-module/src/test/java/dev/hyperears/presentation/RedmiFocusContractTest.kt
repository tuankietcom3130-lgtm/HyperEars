package dev.hyperears.presentation

import dev.hyperears.integration.*
import org.junit.Assert.*
import org.junit.Test

class RedmiFocusContractTest {
    private val adapter = RedmiBuds8LiteAdapter().snapshot()
    private val confirmed = EarbudState(
        adapter = adapter.copy(capabilities = adapter.capabilities.copy(noiseControl = true),
            supportedNoiseModes = setOf(NoiseMode.OFF, NoiseMode.ANC, NoiseMode.TRANSPARENCY)),
        address = "02:00:00:00:00:01",
        lifecycle = DeviceLifecycle(systemProfile = SystemProfileState.CONNECTED,
            privateTransport = PrivateTransportState.CONNECTED,
            protocolHandshake = ProtocolHandshakeState.CONFIRMED),
    )

    @Test fun focusRequiresAuthenticatedPrivateSessionRatherThanPresentationAdmission() {
        assertTrue(RedmiFocusContract.eligible(confirmed))
        assertFalse(RedmiFocusContract.eligible(confirmed.copy(lifecycle = confirmed.lifecycle.copy(
            privateTransport = PrivateTransportState.CONNECTING))))
        assertFalse(RedmiFocusContract.hasLiveBattery(confirmed.copy(retainedCasePercent = 40)))
        val observed = confirmed.copy(adapter = confirmed.adapter!!.copy(
            batterySource = BatterySource.PRIVATE_PROTOCOL)).withFeature(BatteryFeatureState(
            EarbudBattery(left = BatteryReading(0, false), right = BatteryReading(80, false))))
        assertTrue(RedmiFocusContract.hasLiveBattery(observed))
        assertFalse(RedmiFocusContract.hasLiveBattery(observed.copy(adapter =
            observed.adapter!!.copy(batterySource = BatterySource.SYSTEM_AGGREGATE))))
    }

    @Test fun cycleUsesConfirmedCurrentModeAndOnlyAdvertisedOptions() {
        assertEquals(NoiseMode.ANC, RedmiFocusContract.nextMode(confirmed.withNoiseMode(NoiseMode.OFF)))
        assertEquals(NoiseMode.TRANSPARENCY, RedmiFocusContract.nextMode(confirmed.withNoiseMode(NoiseMode.ANC)))
        assertEquals(NoiseMode.OFF, RedmiFocusContract.nextMode(confirmed.withNoiseMode(NoiseMode.TRANSPARENCY)))
        assertNull(RedmiFocusContract.nextMode(confirmed))
        assertNull(RedmiFocusContract.nextMode(confirmed.copy(lifecycle = DeviceLifecycle()).withNoiseMode(NoiseMode.ANC)))
        assertFalse(RedmiFocusContract.eligible(confirmed.copy(adapter = StandardEarbudAdapter().snapshot())))
        val one = confirmed.copy(adapter = confirmed.adapter!!.copy(supportedNoiseModes = setOf(NoiseMode.ANC)))
        assertNull(RedmiFocusContract.nextMode(one.withNoiseMode(NoiseMode.ANC)))
    }
}
