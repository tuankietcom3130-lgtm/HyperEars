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

/** Use the exact Redmi model candidate only; all other native-owned devices are read-only observers. */
internal fun selectDashboardAdapter(
    identity: EarbudIdentity,
    nativeOwned: Boolean,
    disabledAdapterIds: Set<String>,
    forcedAdapterId: String?,
): AdapterSelection? {
    val effectiveForced = if (!nativeOwned) forcedAdapterId else {
        if (forcedAdapterId != StandardEarbudAdapter.ID &&
            RedmiBuds8LiteAdapter.matchesRetailIdentity(identity) &&
            RedmiBuds8LiteAdapter.ID !in disabledAdapterIds
        ) RedmiBuds8LiteAdapter.ID else StandardEarbudAdapter.ID
    }
    return EarbudAdapterRegistry.select(identity, disabledAdapterIds, effectiveForced)
}
