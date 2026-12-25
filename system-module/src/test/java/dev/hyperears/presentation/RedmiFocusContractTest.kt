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
