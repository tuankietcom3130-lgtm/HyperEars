package dev.hyperears.hook

import dev.hyperears.integration.BatterySource
import dev.hyperears.integration.EarbudState
import dev.hyperears.integration.HeadsetFormFactor
import dev.hyperears.integration.RedmiBuds8LiteAdapter

/** Native Bluetooth ownership and routing remain unchanged. Within MiLink only, a verified
 * Redmi driver may use the existing TWS compatibility carrier and native three-state card.
 */
internal object MiLinkTelemetryPolicy {
    enum class QueryDisposition { IGNORE, OBSERVE_ONLY, SUPPLEMENT }

    /** Only used at an actually invoked native-owned getter hook. Receipt observation does
     * not confer authority to replace a system-owned identity or capability value. */
    fun bluetoothGetterDisposition(state: EarbudState, methodName: String): QueryDisposition = when {
        !allowsNativeOwnedTelemetry(state) -> QueryDisposition.IGNORE
        methodName == "getDeviceId" && prefersModuleTwsCard(state) -> QueryDisposition.SUPPLEMENT
        allowsNativeGetter(methodName) && hasNativeGetterValue(state, methodName) -> QueryDisposition.SUPPLEMENT
        else -> QueryDisposition.OBSERVE_ONLY
    }

    fun addressGetterDisposition(
        state: EarbudState, telemetry: Boolean, methodName: String = "",
    ): QueryDisposition = when {
        !allowsNativeOwnedTelemetry(state) -> QueryDisposition.IGNORE
        methodName == "isMiTWS" && prefersModuleTwsCard(state) -> QueryDisposition.SUPPLEMENT
        telemetry && hasConfirmedAnc(state) -> QueryDisposition.SUPPLEMENT
        else -> QueryDisposition.OBSERVE_ONLY
    }

    /** Only the card compatibility route changes, never the native ownership registry. */
    fun prefersModuleTwsCard(state: EarbudState): Boolean =
        allowsNativeOwnedTelemetry(state) && state.adapter?.formFactor == HeadsetFormFactor.TWS

    fun mayRefreshModuleCard(state: EarbudState): Boolean =
        prefersModuleTwsCard(state) && (hasPrivateBattery(state) || hasConfirmedAnc(state))

    fun acceptedAdmissionLike(original: Any?): Any? = when (original) {
        is Boolean -> true
        is Int -> 1
        is Long -> 1L
        is Short -> 1.toShort()
        is Byte -> 1.toByte()
        else -> original
    }

    fun allowsNativeOwnedTelemetry(state: EarbudState): Boolean =
        state.modelId == RedmiBuds8LiteAdapter.ID && state.sessionActive && state.connected &&
            state.privateChannelConnected && state.handshakeAccepted

    fun allowsTelemetry(state: EarbudState, systemOwned: Boolean): Boolean =
        if (systemOwned) allowsNativeOwnedTelemetry(state) else state.adapter != null

    // Telemetry getters only. getDeviceId and isMiTWS are handled separately for the
    // compatibility carrier; unrelated native capabilities/routing remain untouched.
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
