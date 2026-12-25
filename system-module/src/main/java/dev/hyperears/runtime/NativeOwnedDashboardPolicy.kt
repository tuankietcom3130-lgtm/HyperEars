package dev.hyperears.runtime

import dev.hyperears.integration.AdapterSelection
import dev.hyperears.integration.EarbudAdapter
import dev.hyperears.integration.EarbudAdapterRegistry
import dev.hyperears.integration.EarbudIdentity
import dev.hyperears.integration.StandardEarbudAdapter

/** Native ownership controls the host presentation, not the app's passive device list. */
internal fun retainNativeOwnedDashboardSession(adapter: EarbudAdapter): Boolean =
    adapter.id == StandardEarbudAdapter.ID && !adapter.privateProtocolRequired

/** Never open a competing private channel when HyperOS has claimed a device. */
internal fun selectDashboardAdapter(
    identity: EarbudIdentity,
    nativeOwned: Boolean,
    disabledAdapterIds: Set<String>,
    forcedAdapterId: String?,
): AdapterSelection? = EarbudAdapterRegistry.select(
    identity = identity,
    disabledAdapterIds = disabledAdapterIds,
    forcedAdapterId = if (nativeOwned) StandardEarbudAdapter.ID else forcedAdapterId,
)
