// SPDX-License-Identifier: GPL-3.0-only
package dev.hyperears.integration

import dev.hyperears.protocol.redmi.RedmiBuds8LiteWireCodec

/** Retail name is a probe hint only; vendor/product response unlocks the private protocol. */
class RedmiBuds8LiteAdapter : StandardEarbudAdapter() {
    override val id = ID
    override val displayName = "REDMI Buds 8 Lite"
    override val resolution = AdapterResolution.EXACT_MATCH
    // Existing user-supplied open-case artwork from EarBudsGlobal; no separate earbud image.
    override val artwork = HeadsetArtwork.EARBUDS.copy(
        chargingCase = HeadsetArtworkId("headset_redmi_buds_8_lite_case"),
    )
    override val privateProtocolRequired = true
    override val transportReadiness = TransportReadiness.PROTOCOL_HANDSHAKE
    override val transports: List<EarbudTransportSpec> = listOf(
        RfcommEndpointSpec.ServiceUuid(RedmiBuds8LiteWireCodec.SERVICE_UUID, "redmi-buds-rfcomm", secure = false),
    )

    override fun matches(identity: EarbudIdentity): Boolean = definition.matches(identity)
    override fun createProtocolSession(): ProtocolSession = RedmiBuds8LiteProtocolSession()

    // EarBudsGlobal reads back the real ANC state after the write; never optimistically publish it.
    override fun controlPolicy(request: ControlRequest): ControlExecutionPolicy =
        if (request is StandardControlRequest.SetNoiseMode) {
            ControlExecutionPolicy(confirmation = ControlConfirmationPolicy.DEVICE_REPORT, readbackDelayMs = 250L)
        } else super.controlPolicy(request)

    override fun onInitialProtocolUnavailable(): InitialProtocolFailureResolution =
        InitialProtocolFailureResolution.FallbackTo(StandardEarbudAdapter(initialRuntimeState = runtimeState()))

    companion object {
        const val ID = "redmi-buds-8-lite"
        fun matchesRetailIdentity(identity: EarbudIdentity): Boolean =
            identity.standardHeadset && identity.normalizedName == "redmibuds8lite"

        internal val definition = AdapterDefinition(
            ID, "REDMI Buds 8 Lite", AdapterResolution.EXACT_MATCH, ::RedmiBuds8LiteAdapter,
        ) { identity -> matchesRetailIdentity(identity) }
    }
}
