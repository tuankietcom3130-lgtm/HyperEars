package dev.hyperears.runtime

import dev.hyperears.integration.AdapterSelection
import dev.hyperears.integration.BatterySource
import dev.hyperears.integration.EarbudBattery
import dev.hyperears.integration.EarbudState
import dev.hyperears.integration.HeadsetFormFactor
import dev.hyperears.integration.EarbudAdapter
import dev.hyperears.integration.EarbudAdapterRegistry
import dev.hyperears.integration.EarbudIdentity
import dev.hyperears.integration.RedmiBuds8LiteAdapter
import dev.hyperears.integration.StandardEarbudAdapter
import dev.hyperears.presentation.BatteryReminderPolicy
import dev.hyperears.settings.BatteryPresentationSettings

/** A single model-specific private driver may run for independent dashboard controls. */
internal fun allowsNativeOwnedPrivateControl(adapter: EarbudAdapter): Boolean =
    adapter.id == RedmiBuds8LiteAdapter.ID

/** Native ownership still belongs to the host presentation; the app may maintain its own state. */
internal fun retainNativeOwnedDashboardSession(adapter: EarbudAdapter): Boolean =
    (adapter.id == StandardEarbudAdapter.ID && !adapter.privateProtocolRequired) ||
        allowsNativeOwnedPrivateControl(adapter)

/** Admit explicit Redmi selection or exact automatic match; other native devices remain passive. */
internal fun selectDashboardAdapter(
    identity: EarbudIdentity,
    nativeOwned: Boolean,
    disabledAdapterIds: Set<String>,
    forcedAdapterId: String?,
): AdapterSelection? {
    val effectiveForced = if (!nativeOwned) forcedAdapterId else {
        // A user-selected model is a candidate even when the paired headset has
        // been renamed. The protocol still verifies vendor/product before controls.
        val redmiRequested = forcedAdapterId == RedmiBuds8LiteAdapter.ID ||
            (forcedAdapterId == null && RedmiBuds8LiteAdapter.matchesRetailIdentity(identity))
        if (redmiRequested && RedmiBuds8LiteAdapter.ID !in disabledAdapterIds)
            RedmiBuds8LiteAdapter.ID else StandardEarbudAdapter.ID
    }
    return EarbudAdapterRegistry.select(identity, disabledAdapterIds, effectiveForced)
}

/** Native notification ownership is independent of authenticated private battery display memory. */
private fun allowsCaseDisplayMemory(state: EarbudState, nativeOwned: Boolean): Boolean =
    state.sessionActive && state.adapter?.formFactor == HeadsetFormFactor.TWS &&
        (!nativeOwned || (
            state.modelId == RedmiBuds8LiteAdapter.ID && state.connected &&
                state.privateChannelConnected && state.handshakeAccepted &&
                state.lifecycle.externalControlApp == null &&
                state.adapter?.batterySource == BatterySource.PRIVATE_PROTOCOL
            ))

/** Observations are fresh accepted readings from this session, never a cached state replay. */
internal fun observeSessionBattery(
    policy: BatteryReminderPolicy,
    state: EarbudState,
    observations: List<EarbudBattery>,
    settings: BatteryPresentationSettings,
    nativeOwned: Boolean,
    allowReminders: () -> Boolean,
): BatteryReminderPolicy.Notice? {
    if (!state.sessionActive || state.lifecycle.externalControlApp != null) return policy.suppress()
    val form = state.adapter?.formFactor ?: return policy.suppress()
    if (nativeOwned) {
        // Redmi's authenticated private driver may remember the case level even though the
        // host owns notifications. Do not publish a duplicate low-battery reminder.
        if (allowsCaseDisplayMemory(state, nativeOwned = true)) {
            policy.observe(observations, form, settings, allowReminders = false)
        }
        return policy.suppress()
    }
    if (observations.isEmpty()) return null
    return policy.observe(observations, form, settings, allowReminders = allowReminders())
}

internal fun retainedCaseForDisplay(
    policy: BatteryReminderPolicy,
    state: EarbudState,
    settings: BatteryPresentationSettings,
    nativeOwned: Boolean,
): Int? = policy.retainedCasePercent(settings).takeIf {
    allowsCaseDisplayMemory(state, nativeOwned) && !state.battery.case.available
}
