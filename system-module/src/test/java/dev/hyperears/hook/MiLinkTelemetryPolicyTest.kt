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
    fun authenticatedCardDoesNotTransferNativeOwnershipOrOverrideUnrelatedCapabilities() {
        val registry = MiLinkDeviceOwnershipRegistry()
        val address = requireNotNull(verified.address)
        registry.observeNativeAdmission(address, 1, true)
        assertTrue(MiLinkTelemetryPolicy.allowsTelemetry(verified, registry.isSystemOwned(address)))
        assertEquals(MiLinkDeviceOwnershipRegistry.Owner.SYSTEM, registry.owner(address))
        assertTrue(MiLinkTelemetryPolicy.prefersModuleTwsCard(verified))
        assertEquals(MiLinkCarrierIdentity.TWS_DEVICE_ID, MiLinkCarrierIdentity.deviceId(requireNotNull(verified.adapter)))
        assertEquals(MiLinkTelemetryPolicy.QueryDisposition.SUPPLEMENT,
            MiLinkTelemetryPolicy.bluetoothGetterDisposition(verified, "getDeviceId"))
        assertEquals(MiLinkTelemetryPolicy.QueryDisposition.SUPPLEMENT,
            MiLinkTelemetryPolicy.addressGetterDisposition(verified, telemetry = false, methodName = "isMiTWS"))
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
    fun nativeOnlyQueriesAreObservedButNeverOverriddenForVerifiedRedmi() {
        val observeOnly = MiLinkTelemetryPolicy.QueryDisposition.OBSERVE_ONLY
        val ignore = MiLinkTelemetryPolicy.QueryDisposition.IGNORE
        for (name in listOf("getDeviceRunInfo", "getWearStatus", "isLeAudio")) {
            assertEquals(observeOnly, MiLinkTelemetryPolicy.bluetoothGetterDisposition(verified, name))
            assertEquals(ignore, MiLinkTelemetryPolicy.bluetoothGetterDisposition(
                verified.copy(adapter = StandardEarbudAdapter().snapshot()), name,
            ))
        }
        // isSupportAudioSwitch and getRingFindState are native-only address getters.
        assertEquals(observeOnly, MiLinkTelemetryPolicy.addressGetterDisposition(verified, telemetry = false))
        assertEquals(ignore, MiLinkTelemetryPolicy.addressGetterDisposition(
            verified.copy(lifecycle = DeviceLifecycle()), telemetry = false,
        ))
    }

    @Test
    fun onlyAuthenticatedModelUsesTwsCarrierAndAdmissionPreservesReturnType() {
        val rejected = listOf(verified.copy(adapter = StandardEarbudAdapter().snapshot()),
            verified.copy(lifecycle = verified.lifecycle.copy(protocolHandshake = ProtocolHandshakeState.PENDING)),
            verified.copy(lifecycle = DeviceLifecycle()))
        rejected.forEach {
            assertFalse(MiLinkTelemetryPolicy.prefersModuleTwsCard(it))
            assertEquals(MiLinkTelemetryPolicy.QueryDisposition.IGNORE,
                MiLinkTelemetryPolicy.bluetoothGetterDisposition(it, "getDeviceId"))
        }
        assertEquals(true, MiLinkTelemetryPolicy.acceptedAdmissionLike(false))
        assertEquals(1, MiLinkTelemetryPolicy.acceptedAdmissionLike(0))
        assertEquals(null, MiLinkTelemetryPolicy.acceptedAdmissionLike(null))
    }

    @Test
    fun nativeGetterRetainsOriginalValueUntilRealPrivateDataIsAvailable() {
        assertFalse(MiLinkTelemetryPolicy.mayRefreshModuleCard(verified))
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
        assertTrue(MiLinkTelemetryPolicy.mayRefreshModuleCard(measured))
        assertTrue(MiLinkTelemetryPolicy.hasNativeGetterValue(measured, "getBatteryLevel"))
        assertTrue(MiLinkTelemetryPolicy.hasNativeGetterValue(measured, "getBatteryLevelCache"))
        assertTrue(MiLinkTelemetryPolicy.hasNativeGetterValue(measured, "getAncState"))
        assertFalse(MiLinkTelemetryPolicy.hasNativeGetterValue(measured, "getDeviceId"))
        assertEquals(MiLinkTelemetryPolicy.QueryDisposition.SUPPLEMENT,
            MiLinkTelemetryPolicy.bluetoothGetterDisposition(measured, "getBatteryLevel"))
        assertEquals(MiLinkTelemetryPolicy.QueryDisposition.SUPPLEMENT,
            MiLinkTelemetryPolicy.addressGetterDisposition(measured, telemetry = true))
        assertEquals(MiLinkTelemetryPolicy.QueryDisposition.OBSERVE_ONLY,
            MiLinkTelemetryPolicy.addressGetterDisposition(measured, telemetry = false))
    }
}
