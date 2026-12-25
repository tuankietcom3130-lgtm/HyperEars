package dev.hyperears.presentation

import dev.hyperears.integration.*
import org.junit.Assert.assertEquals
import org.junit.Test

class StockRedmiIslandBatteryTest {
    private val state = EarbudState(
        adapter = RedmiBuds8LiteAdapter().snapshot().copy(batterySource = BatterySource.PRIVATE_PROTOCOL),
        address = "02:00:00:00:00:01",
        lifecycle = DeviceLifecycle(systemProfile = SystemProfileState.CONNECTED,
            privateTransport = PrivateTransportState.CONNECTED,
            protocolHandshake = ProtocolHandshakeState.CONFIRMED),
    ).withFeature(BatteryFeatureState(EarbudBattery(BatteryReading(95, false),
        BatteryReading(100, false), BatteryReading(40, false))))

    @Test fun exactModelAndFreshPrivateReadingReplaceOnlyEarSlots() {
        assertEquals(95 to 100, reconcileStockRedmiEarBattery(state, "01013A01", 500L, 100, 0))
        assertEquals(95 to 100, reconcileStockRedmiEarBattery(state, "020101005a", 500L, 55, 150))
        assertEquals(25 to 86, reconcileStockRedmiEarBattery(state, "foreign", 500L, 25, 86))
        assertEquals(25 to 86, reconcileStockRedmiEarBattery(state, "01013A01", null, 25, 86))
        assertEquals(25 to 86, reconcileStockRedmiEarBattery(state, "01013A01", 15_001L, 25, 86))
        assertEquals(25 to 86, reconcileStockRedmiEarBattery(state.copy(lifecycle = DeviceLifecycle()),
            "01013A01", 500L, 25, 86))
    }

    @Test fun zeroIsARealReadingAndUnknownDoesNotBecomeZero() {
        val partial = state.withFeature(BatteryFeatureState(EarbudBattery(
            left = BatteryReading(0, false), right = BatteryReading(null, false))))
        assertEquals(0 to 80, reconcileStockRedmiEarBattery(partial, "01013A01", 500L, 30, 80))
    }
}
