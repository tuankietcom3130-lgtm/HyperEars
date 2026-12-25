// SPDX-License-Identifier: GPL-3.0-only
// Wire profile adapted from EarBudsGlobal BudsSession.java (BudsLink's RedmiBuds8Lite profile).
package dev.hyperears.protocol.redmi

object RedmiBuds8LiteWireCodec {
    const val SERVICE_UUID = "0000fd2d-0000-1000-8000-00805f9b34fb"
    const val PHONE_REQUEST = 0xc4
    const val RESPONSE = 0x04
    const val EARBUDS_RESPONSE = 0x07
    const val GET_INFO = 0x02
    const val GET_RUNTIME = 0x09
    const val REPORT_STATUS = 0x0e
    const val CHALLENGE = 0x50
    const val CONFIRM = 0x51
    const val SET_CONFIG = 0xf2
    const val GET_CONFIG = 0xf3
    const val NOTIFY_CONFIG = 0xf4
    const val ANC = 0x0b
    const val MAX_PAYLOAD = 4096

    data class Packet(
        val type: Int,
        val opcode: Int,
        val sequence: Int,
        val data: ByteArray,
        val status: Int?,
    ) {
        val isResponse: Boolean get() = type == RESPONSE || type == EARBUDS_RESPONSE
        val isRequest: Boolean get() = type and 0x80 != 0
    }

    data class BatteryLevels(val left: Int, val right: Int, val box: Int)

    fun frame(type: Int, opcode: Int, sequence: Int, data: ByteArray): ByteArray {
        val request = type and 0x80 != 0
        val length = data.size + if (request) 1 else 2
        require(length in 1..MAX_PAYLOAD)
        val result = ByteArray(length + 8)
        result[0] = 0xfe.toByte()
        result[1] = 0xdc.toByte()
        result[2] = 0xba.toByte()
        result[3] = type.toByte()
        result[4] = opcode.toByte()
        result[5] = (length shr 8).toByte()
        result[6] = length.toByte()
        val at = if (request) 7 else 8
        result[at] = sequence.toByte()
        data.copyInto(result, at + 1)
        result[result.lastIndex] = 0xef.toByte()
        return result
    }

    fun request(opcode: Int, sequence: Int, vararg data: Int): ByteArray =
        frame(PHONE_REQUEST, opcode, sequence, data.map(Int::toByte).toByteArray())

    fun challengePayload(value: ByteArray): ByteArray {
        require(value.size == 16)
        return byteArrayOf(1) + value
    }

    fun deviceInfo(sequence: Int): ByteArray = request(GET_INFO, sequence, 255, 255, 255, 255)
    fun runtimeInfo(sequence: Int): ByteArray = request(GET_RUNTIME, sequence, 255, 255, 255, 255)
    fun setNoiseMode(sequence: Int, mode: Int): ByteArray {
        require(mode in 0..2)
        return request(SET_CONFIG, sequence, 4, 0, ANC, mode, 0)
    }

    fun verifiedModel(info: ByteArray): Boolean {
        val ids = findTlv(info, 3) ?: return false
        if (ids.size != 4) return false
        val vendor = ids[0].u() * 256 + ids[1].u()
        val product = ids[2].u() * 256 + ids[3].u()
        return vendor == 0x2717 && product in setOf(0x50ee, 0x50ef)
    }

    fun battery(info: ByteArray): BatteryLevels? {
        val values = findTlv(info, 7) ?: return null
        if (values.size < 3) return null
        fun valid(value: Byte): Int = value.u().takeIf { (it and 127) <= 100 } ?: -1
        return BatteryLevels(valid(values[0]), valid(values[1]), valid(values[2]))
    }

    fun noiseMode(runtime: ByteArray): Int? =
        findTlv(runtime, 9)?.firstOrNull()?.u()?.takeIf { it in 0..2 }

    private fun findTlv(data: ByteArray, wanted: Int): ByteArray? {
        var i = 0
        while (i + 1 < data.size) {
            val size = data[i].u()
            if (size < 1 || i + size >= data.size) return null
            if (data[i + 1].u() == wanted) return data.copyOfRange(i + 2, i + size + 1)
            i += size + 1
        }
        return null
    }

    /** Bounded RFCOMM decoder handles split/coalesced vendor frames and resynchronizes on garbage. */
    class Decoder {
        private val bytes = ByteArray(MAX_PAYLOAD + 8)
        private var count = 0

        fun reset() { count = 0 }

        fun offer(chunk: ByteArray): List<Packet> = buildList {
            for (value in chunk) {
                bytes[count++] = value
                while (count > 0) {
                    if (!(0 until minOf(3, count)).all { bytes[it] == HEADER[it] }) {
                        discard(1)
                        continue
                    }
                    if (count < 7) break
                    val type = bytes[3].u()
                    val length = bytes[5].u() * 256 + bytes[6].u()
                    val request = type and 0x80 != 0
                    val valid = request || type == RESPONSE || type == EARBUDS_RESPONSE
                    val overhead = if (request) 1 else 2
                    if (!valid || length !in overhead..MAX_PAYLOAD) {
                        discard(1)
                        continue
                    }
                    val frameSize = length + 8
                    if (count < frameSize) break
                    if (bytes[frameSize - 1].u() != 0xef) {
                        discard(1)
                        continue
                    }
                    val seqOffset = if (request) 7 else 8
                    add(Packet(type, bytes[4].u(), bytes[seqOffset].u(),
                        bytes.copyOfRange(seqOffset + 1, frameSize - 1),
                        if (request) null else bytes[7].u()))
                    discard(frameSize)
                }
            }
        }

        private fun discard(n: Int) {
            bytes.copyInto(bytes, 0, n, count)
            count -= n
        }

        private companion object {
            val HEADER = byteArrayOf(0xfe.toByte(), 0xdc.toByte(), 0xba.toByte())
        }
    }

    private fun Byte.u(): Int = toInt() and 0xff
}
