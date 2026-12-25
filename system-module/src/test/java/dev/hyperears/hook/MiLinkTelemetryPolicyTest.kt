package dev.hyperears.hook

import dev.hyperears.integration.BatteryFeatureState
import dev.hyperears.integration.BatteryReading
import dev.hyperears.integration.BatterySource
import dev.hyperears.integration.DeviceLifecycle
import dev.hyperears.integration.EarbudBattery
import dev.hyperears.integration.EarbudState
import dev.hyperears.integration.NoiseMode
import dev.hyperears.integration.NoiseModeFeatureState
import dev.hyperears.integration.PrivateTransportState
import dev.hyperears.integration.ProtocolHandshakeState
import dev.hyperears.integration.RedmiBuds8LiteAdapter
import dev.hyperears.integration.StandardEarbudAdapter
import dev.hyperears.integration.SystemProfileState
import dev.hyperears.integration.withFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiLinkTelemetryPolicyTest {
    private val verified = EarbudState(
        adapter = RedmiBuds8LiteAdapter().snapshot(),
        address = "02:00:00:00:00:01",
        lifecycle = DeviceLifecycle(
            systemProfile = SystemProfileState.CONNECTED,
            privateTransport = PrivateTransportState.CONNECTED,
            protocolHandshake = ProtocolHandshakeState.CONFIRMED,
        ),
    )

    @Test
    fun onlyOperationalAuthenticatedRedmiCanSupplementSystemTelemetry() {
        assertTrue(MiLinkTelemetryPolicy.allowsTelemetry(verified, systemOwned = true))
        val denied = listOf(
            verified.copy(adapter = StandardEarbudAdapter().snapshot()),
            verified.copy(adapter = null),
            verified.copy(lifecycle = verified.lifecycle.copy(protocolHandshake = ProtocolHandshakeState.PENDING)),
            verified.copy(lifecycle = DeviceLifecycle()),
        )
        denied.forEach { assertFalse(MiLinkTelemetryPolicy.allowsTelemetry(it, systemOwned = true)) }
        assertTrue(MiLinkTelemetryPolicy.allowsTelemetry(denied[0], systemOwned = false))
    }

    @Test
    fun authenticatedTelemetryDoesNotTransferNativeOwnershipOrAllowIdentityOverrides() {
        val registry = MiLinkDeviceOwnershipRegistry()
        val address = requireNotNull(verified.address)
        registry.observeNativeAdmission(address, 1, true)
        assertTrue(MiLinkTelemetryPolicy.allowsTelemetry(verified, registry.isSystemOwned(address)))
        assertEquals(MiLinkDeviceOwnershipRegistry.Owner.SYSTEM, registry.owner(address))
        for (name in listOf("getDeviceId", "getDeviceRunInfo", "getWearStatus", "isLeAudio", "isMiTWS",
            "isSupportAudioSwitch", "getRingFindState")) {
            assertFalse(MiLinkTelemetryPolicy.allowsNativeGetter(name))
        }
        for (name in listOf("getBatteryLevel", "getBatteryLevelCache", "getAncState")) {
            assertTrue(MiLinkTelemetryPolicy.allowsNativeGetter(name))
        }
    }

    @Test
    fun nativeGetterRetainsOriginalValueUntilRealPrivateDataIsAvailable() {
        assertFalse(MiLinkTelemetryPolicy.hasNativeGetterValue(verified, "getBatteryLevel"))
        assertFalse(MiLinkTelemetryPolicy.hasNativeGetterValue(verified, "getAncState"))
        val adapter = requireNotNull(verified.adapter)
        val measured = verified.copy(
            adapter = adapter.copy(
                batterySource = BatterySource.PRIVATE_PROTOCOL,
                capabilities = adapter.capabilities.copy(battery = true, noiseControl = true),
            ),
        ).withFeature(BatteryFeatureState(
            EarbudBattery(left = BatteryReading(95, false), right = BatteryReading(100, false),
                case = BatteryReading(20, true)),
        )).withFeature(NoiseModeFeatureState(NoiseMode.OFF))
        assertTrue(MiLinkTelemetryPolicy.hasNativeGetterValue(measured, "getBatteryLevel"))
        assertTrue(MiLinkTelemetryPolicy.hasNativeGetterValue(measured, "getBatteryLevelCache"))
        assertTrue(MiLinkTelemetryPolicy.hasNativeGetterValue(measured, "getAncState"))
        assertFalse(MiLinkTelemetryPolicy.hasNativeGetterValue(measured, "getDeviceId"))
    }
}
