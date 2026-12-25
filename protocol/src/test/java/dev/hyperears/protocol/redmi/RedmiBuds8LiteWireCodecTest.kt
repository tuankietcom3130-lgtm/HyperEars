package dev.hyperears.protocol.redmi

import org.junit.Assert.*
import org.junit.Test

class RedmiBuds8LiteWireCodecTest {
    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun matchesEarBudsGlobalVerifiedVectors() {
        assertArrayEquals(hex("6a3ac5d97d4e0440866127a4978e8e38"),
            RedmiBuds8LiteAuth.response(hex("001326394c5f728598abbed1e4f70a1d")))
        assertArrayEquals(hex("fedcbac4f200060904000b0100ef"),
            RedmiBuds8LiteWireCodec.setNoiseMode(9, 1))
        assertEquals(RedmiBuds8LiteWireCodec.BatteryLevels(201, 80, -1),
            RedmiBuds8LiteWireCodec.battery(hex("0203010407c950ff")))
        assertEquals(RedmiBuds8LiteWireCodec.BatteryLevels(0, 100, 228),
            RedmiBuds8LiteWireCodec.battery(hex("04070064e4")))
        assertEquals(2, RedmiBuds8LiteWireCodec.noiseMode(hex("03090201")))
        assertNull(RedmiBuds8LiteWireCodec.noiseMode(hex("020903")))
        assertNull(RedmiBuds8LiteWireCodec.noiseMode(hex("030900")))
        assertTrue(RedmiBuds8LiteWireCodec.verifiedModel(hex("0503271750ee")))
        assertTrue(RedmiBuds8LiteWireCodec.verifiedModel(hex("0503271750ef")))
        assertFalse(RedmiBuds8LiteWireCodec.verifiedModel(hex("0503271750ed")))
    }

    @Test
    fun decoderHandlesFragmentedFramesAndGarbage() {
        val frame = RedmiBuds8LiteWireCodec.setNoiseMode(9, 1)
        val decoder = RedmiBuds8LiteWireCodec.Decoder()
        assertTrue(decoder.offer(byteArrayOf(0, 1) + frame.copyOf(5)).isEmpty())
        val packet = decoder.offer(frame.copyOfRange(5, frame.size) + frame)
        assertEquals(2, packet.size)
        assertEquals(9, packet.first().sequence)
        assertArrayEquals(byteArrayOf(4, 0, 11, 1, 0), packet.first().data)
    }
}
