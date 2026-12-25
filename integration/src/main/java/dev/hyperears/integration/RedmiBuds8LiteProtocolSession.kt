// SPDX-License-Identifier: GPL-3.0-only
// Adapted from the previously tested EarBudsGlobal BudsSession.java profile.
package dev.hyperears.integration

import dev.hyperears.protocol.redmi.RedmiBuds8LiteAuth
import dev.hyperears.protocol.redmi.RedmiBuds8LiteWireCodec as Wire
import java.security.MessageDigest
import java.security.SecureRandom

/** One authenticated conversation. No private ability is advertised before device evidence. */
internal class RedmiBuds8LiteProtocolSession(
    private val newChallenge: () -> ByteArray = { ByteArray(16).also(SecureRandom()::nextBytes) },
) : ProtocolSession {
    private val decoder = Wire.Decoder()
    private val immediate = ArrayDeque<ByteArray>()
    private var sequence = 0
    private var challenge = ByteArray(0)
    private var challengeSequence: Int? = null
    private var infoSequence: Int? = null
    private var runtimeSequence: Int? = null
    private var peerProofVerified = false
    private var peerConfirmed = false
    private var authenticationComplete = false
    private var modelConfirmed = false
    private var failed = false

    override fun initialReadCommands(): List<ByteArray> {
        reset()
        challenge = newChallenge().copyOf()
        require(challenge.size == 16)
        val seq = nextSequence()
        challengeSequence = seq
        return listOf(Wire.frame(Wire.PHONE_REQUEST, Wire.CHALLENGE, seq, Wire.challengePayload(challenge)))
    }

    override fun encode(request: ControlRequest): List<ByteArray> {
        if (!modelConfirmed || failed) return emptyList()
        return when (request) {
            StandardControlRequest.Refresh -> listOf(infoQuery())
            is StandardControlRequest.SetNoiseMode -> request.mode.wireValue()?.let {
                listOf(Wire.setNoiseMode(nextSequence(), it))
            }.orEmpty()
            else -> emptyList()
        }
    }

    override fun query(request: TelemetryQuery): List<ByteArray> {
        if (!modelConfirmed || failed) return emptyList()
        return when (request) {
            TelemetryQuery.RefreshAll -> listOf(infoQuery())
            is TelemetryQuery.RefreshFeature -> when (request.featureId) {
                BatteryFeatureState.FEATURE_ID -> listOf(infoQuery())
                NoiseModeFeatureState.FEATURE_ID -> listOf(runtimeQuery())
                else -> emptyList()
            }
        }
    }

    override fun readback(request: ControlRequest): List<ByteArray> =
        if (modelConfirmed && !failed && request is StandardControlRequest.SetNoiseMode) {
            listOf(runtimeQuery())
        } else emptyList()

    override fun drainImmediateCommands(): List<ByteArray> =
        immediate.toList().also { immediate.clear() }

    override fun offer(bytes: ByteArray): List<ProtocolEvent> = buildList {
        if (failed) return@buildList
        for (packet in decoder.offer(bytes)) {
            if (failed) break
            if (!authenticationComplete) {
                when (packet.opcode) {
                    Wire.CHALLENGE -> {
                        if (packet.isResponse) {
                            if (packet.sequence != challengeSequence || peerProofVerified) continue
                            if (packet.status != 0 || packet.data.size != 17 ||
                                !MessageDigest.isEqual(packet.data.copyOfRange(1, 17), RedmiBuds8LiteAuth.response(challenge))
                            ) {
                                reject()
                                continue
                            }
                            peerProofVerified = true
                            immediate.addLast(Wire.request(Wire.CONFIRM, nextSequence(), 1, 0))
                        } else if (packet.isRequest) {
                            if (packet.data.size != 17) {
                                reject()
                                continue
                            }
                            val response = RedmiBuds8LiteAuth.response(packet.data.copyOfRange(1, 17))
                            immediate.addLast(Wire.frame(Wire.RESPONSE, Wire.CHALLENGE, packet.sequence,
                                Wire.challengePayload(response)))
                        }
                    }
                    Wire.CONFIRM -> if (packet.isRequest) {
                        immediate.addLast(Wire.frame(Wire.RESPONSE, Wire.CONFIRM, packet.sequence, byteArrayOf(1)))
                        peerConfirmed = true
                    }
                }
                if (peerProofVerified && peerConfirmed) {
                    authenticationComplete = true
                    immediate.addLast(infoQuery())
                }
                continue
            }

            if (packet.isRequest && packet.opcode in setOf(Wire.REPORT_STATUS, Wire.NOTIFY_CONFIG)) {
                immediate.addLast(Wire.frame(Wire.RESPONSE, packet.opcode, packet.sequence, byteArrayOf()))
                // Reports can be partial; ask for complete authoritative state instead of guessing.
                if (modelConfirmed && infoSequence == null && runtimeSequence == null) {
                    immediate.addLast(infoQuery())
                }
                continue
            }
            if (!packet.isResponse || packet.status != 0) continue
            when (packet.opcode) {
                Wire.GET_INFO -> {
                    if (packet.sequence != infoSequence) continue
                    infoSequence = null
                    if (!modelConfirmed) {
                        if (!Wire.verifiedModel(packet.data)) {
                            reject()
                            continue
                        }
                        modelConfirmed = true
                        add(ProtocolEvent.HandshakeAccepted)
                    }
                    Wire.battery(packet.data)?.let { readings ->
                        if (listOf(readings.left, readings.right, readings.box).any { it >= 0 }) {
                            add(ProtocolEvent.CapabilitiesIdentified(battery = true))
                            add(ProtocolEvent.FeatureStateChanged(BatteryFeatureState(EarbudBattery(
                                left = batteryReading(readings.left),
                                right = batteryReading(readings.right),
                                case = batteryReading(readings.box),
                            ))))
                        }
                    }
                    if (runtimeSequence == null) immediate.addLast(runtimeQuery())
                }
                Wire.GET_RUNTIME -> {
                    if (!modelConfirmed || packet.sequence != runtimeSequence) continue
                    runtimeSequence = null
                    Wire.noiseMode(packet.data)?.let { raw ->
                        val mode = when (raw) {
                            0 -> NoiseMode.OFF
                            1 -> NoiseMode.ANC
                            else -> NoiseMode.TRANSPARENCY
                        }
                        add(ProtocolEvent.CapabilitiesIdentified(battery = false, noiseModes = NOISE_MODES))
                        add(ProtocolEvent.FeatureStateChanged(NoiseModeFeatureState(mode)))
                    }
                }
            }
        }
    }

    override fun reset() {
        decoder.reset()
        immediate.clear()
        sequence = 0
        challenge = ByteArray(0)
        challengeSequence = null
        infoSequence = null
        runtimeSequence = null
        peerProofVerified = false
        peerConfirmed = false
        authenticationComplete = false
        modelConfirmed = false
        failed = false
    }

    private fun MutableList<ProtocolEvent>.reject() {
        failed = true
        immediate.clear()
        add(ProtocolEvent.HandshakeRejected)
    }

    private fun infoQuery(): ByteArray {
        val seq = nextSequence()
        infoSequence = seq
        return Wire.deviceInfo(seq)
    }

    private fun runtimeQuery(): ByteArray {
        val seq = nextSequence()
        runtimeSequence = seq
        return Wire.runtimeInfo(seq)
    }

    private fun nextSequence(): Int = sequence.also { sequence = (sequence + 1) and 0xff }

    private fun batteryReading(raw: Int): BatteryReading =
        if (raw < 0) BatteryReading(null, false)
        else BatteryReading(raw and 127, raw and 128 != 0)

    private fun NoiseMode.wireValue(): Int? = when (this) {
        NoiseMode.OFF -> 0
        NoiseMode.ANC -> 1
        NoiseMode.TRANSPARENCY -> 2
        NoiseMode.WIND -> null
    }

    private companion object {
        val NOISE_MODES = setOf(NoiseMode.OFF, NoiseMode.ANC, NoiseMode.TRANSPARENCY)
    }
}
