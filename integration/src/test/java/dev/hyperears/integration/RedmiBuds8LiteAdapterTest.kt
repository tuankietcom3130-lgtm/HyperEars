package dev.hyperears.integration

import dev.hyperears.protocol.redmi.RedmiBuds8LiteAuth
import dev.hyperears.protocol.redmi.RedmiBuds8LiteWireCodec as Wire
import org.junit.Assert.*
import org.junit.Test

class RedmiBuds8LiteAdapterTest {
    private fun packet(bytes: ByteArray) = Wire.Decoder().offer(bytes).single()
    private fun reply(opcode: Int, sequence: Int, data: ByteArray) =
        Wire.frame(Wire.RESPONSE, opcode, sequence, data)
    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun radioIdentityAloneDoesNotUnlockControls() {
        val adapter = requireNotNull(EarbudAdapterRegistry.forIntegration(EarbudIdentity("REDMI Buds 8 Lite", true)))
        assertEquals(RedmiBuds8LiteAdapter.ID, adapter.id)
        assertFalse(adapter.effectiveCapabilities().noiseControl)
        assertFalse(adapter.executeControl(StandardControlRequest.SetNoiseMode(NoiseMode.ANC)).accepted)
        assertEquals(StandardEarbudAdapter.ID,
            EarbudAdapterRegistry.forIntegration(EarbudIdentity("REDMI Buds 6 Pro", true))?.id)
    }

    @Test
    fun authenticatedExactProductUnlocksBatteryAndAncOnlyOnReadback() {
        val adapter = RedmiBuds8LiteAdapter()
        val initial = packet(adapter.beginHandshake().commands.single())
        val proof = RedmiBuds8LiteAuth.response(initial.data.copyOfRange(1, 17))
        adapter.receive(reply(Wire.CHALLENGE, initial.sequence, Wire.challengePayload(proof)))
        val next = adapter.receive(Wire.frame(0x84, Wire.CONFIRM, 70, byteArrayOf(1, 0)))
        val info = next.commands.map(::packet).single { it.opcode == Wire.GET_INFO }
        val modelInfo = adapter.receive(reply(Wire.GET_INFO, info.sequence,
            hex("0503271750ee0407c950ff")))
        assertEquals(HandshakeResult.Ready, modelInfo.handshake)
        assertEquals(BatterySource.PRIVATE_PROTOCOL, adapter.effectiveBatterySource())
        assertFalse(adapter.effectiveCapabilities().noiseControl)
        val runtime = modelInfo.commands.map(::packet).single { it.opcode == Wire.GET_RUNTIME }
        adapter.receive(reply(Wire.GET_RUNTIME, runtime.sequence, hex("020900")))
        assertTrue(adapter.effectiveCapabilities().noiseControl)
        assertEquals(NoiseMode.OFF, adapter.runtimeState().noiseMode)

        val press = adapter.executeControl(StandardControlRequest.SetNoiseMode(NoiseMode.ANC))
        assertTrue(press.accepted)
        assertEquals(Wire.SET_CONFIG, packet(press.commands.single()).opcode)
        assertEquals(NoiseMode.OFF, adapter.runtimeState().noiseMode)
        val read = packet(press.readback.single())
        adapter.receive(reply(Wire.GET_RUNTIME, read.sequence, hex("020901")))
        assertEquals(NoiseMode.ANC, adapter.runtimeState().noiseMode)
    }

    @Test
    fun wrongDeviceAndInvalidProofNeverUnlockVendorControls() {
        val bad = RedmiBuds8LiteAdapter()
        val initial = packet(bad.beginHandshake().commands.single())
        val rejected = bad.receive(reply(Wire.CHALLENGE, initial.sequence, ByteArray(17)))
        assertEquals(HandshakeResult.Rejected, rejected.handshake)
        assertFalse(bad.effectiveCapabilities().noiseControl)

        val adapter = RedmiBuds8LiteAdapter()
        val challenge = packet(adapter.beginHandshake().commands.single())
        adapter.receive(reply(Wire.CHALLENGE, challenge.sequence, Wire.challengePayload(
            RedmiBuds8LiteAuth.response(challenge.data.copyOfRange(1, 17)))))
        val next = adapter.receive(Wire.frame(0x84, Wire.CONFIRM, 70, byteArrayOf(1, 0)))
        val info = next.commands.map(::packet).single { it.opcode == Wire.GET_INFO }
        assertEquals(HandshakeResult.Rejected, adapter.receive(reply(Wire.GET_INFO, info.sequence,
            hex("0503271750ed0407676464"))).handshake)
        assertFalse(adapter.effectiveCapabilities().noiseControl)
    }
}
