package dev.hyperears.runtime

import dev.hyperears.integration.AdapterSelection
import dev.hyperears.integration.EarbudAdapter
import dev.hyperears.integration.EarbudAdapterRegistry
import dev.hyperears.integration.EarbudIdentity
import dev.hyperears.integration.RedmiBuds8LiteAdapter
import dev.hyperears.integration.StandardEarbudAdapter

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
