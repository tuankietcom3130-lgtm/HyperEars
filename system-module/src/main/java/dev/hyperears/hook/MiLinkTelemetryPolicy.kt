package dev.hyperears.hook

import dev.hyperears.integration.BatterySource
import dev.hyperears.integration.EarbudState
import dev.hyperears.integration.RedmiBuds8LiteAdapter

/** Native identity and routing remain owned by MiLink. Only a verified private driver can
 * supplement real battery/ANC data for a native-owned headset.
 */
internal object MiLinkTelemetryPolicy {
    fun allowsNativeOwnedTelemetry(state: EarbudState): Boolean =
        state.modelId == RedmiBuds8LiteAdapter.ID && state.sessionActive && state.connected &&
            state.privateChannelConnected && state.handshakeAccepted

    fun allowsTelemetry(state: EarbudState, systemOwned: Boolean): Boolean =
        if (systemOwned) allowsNativeOwnedTelemetry(state) else state.adapter != null

    // Deliberately excludes getDeviceId, getDeviceRunInfo, getWearStatus, isLeAudio,
    // routing, and other identity methods for native devices.
    fun allowsNativeGetter(methodName: String): Boolean =
        methodName in setOf("getBatteryLevel", "getBatteryLevelCache", "getAncState")

    fun hasPrivateBattery(state: EarbudState): Boolean =
        state.adapter?.batterySource == BatterySource.PRIVATE_PROTOCOL &&
            state.adapter?.capabilities?.battery == true &&
            (state.battery.left.available || state.battery.right.available || state.battery.case.available)

    fun hasConfirmedAnc(state: EarbudState): Boolean =
        state.adapter?.capabilities?.noiseControl == true && state.noiseMode != null

    fun hasNativeGetterValue(state: EarbudState, methodName: String): Boolean = when (methodName) {
        "getBatteryLevel" -> hasPrivateBattery(state) &&
            (state.battery.left.available || state.battery.right.available)
        "getBatteryLevelCache" -> hasPrivateBattery(state)
        "getAncState" -> hasConfirmedAnc(state)
        else -> false
    }
}
