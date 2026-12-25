package dev.hyperears.runtime

import dev.hyperears.integration.BatteryFeatureState
import dev.hyperears.integration.BatteryReading
import dev.hyperears.integration.BatterySource
import dev.hyperears.integration.DeviceLifecycle
import dev.hyperears.integration.EarbudBattery
import dev.hyperears.integration.EarbudState
import dev.hyperears.integration.MiLinkStateCodec
import dev.hyperears.integration.PrivateTransportState
import dev.hyperears.integration.ProtocolHandshakeState
import dev.hyperears.integration.RedmiBuds8LiteAdapter
import dev.hyperears.integration.StandardEarbudAdapter
import dev.hyperears.integration.SystemProfileState
import dev.hyperears.integration.withFeature
import dev.hyperears.presentation.BatteryReminderPolicy
import dev.hyperears.presentation.NativeHeadsetProjection
import dev.hyperears.settings.BatteryPresentationSettings
import dev.hyperears.settings.BatteryReminderThreshold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeOwnedCaseBatteryTest {
    private fun EarbudState.withBattery(battery: EarbudBattery) = withFeature(BatteryFeatureState(battery))

    private val settings = BatteryPresentationSettings(
        retainCase = true,
        caseLow = BatteryReminderThreshold.TEN,
    )

    private val earbuds = EarbudBattery(
        left = BatteryReading(80, false), right = BatteryReading(90, false),
    )

    private val verified = EarbudState(
        adapter = RedmiBuds8LiteAdapter().snapshot().copy(batterySource = BatterySource.PRIVATE_PROTOCOL),
        address = "02:00:00:00:00:01",
        lifecycle = DeviceLifecycle(
            systemProfile = SystemProfileState.CONNECTED,
            privateTransport = PrivateTransportState.CONNECTED,
            protocolHandshake = ProtocolHandshakeState.CONFIRMED,
        ),
    ).withBattery(earbuds)

    @Test
    fun nativeOwnedRedmiKeepsRealCaseReadingAfterTheCaseGoesOffline() {
        val policy = BatteryReminderPolicy()
        val reading = earbuds.copy(case = BatteryReading(0, true))
        val live = verified.withBattery(reading)
        val disabled = settings.copy(retainCase = false)
        assertNull(observeSessionBattery(policy, live, listOf(reading), disabled, nativeOwned = true) {
            error("Native-owned device must not request a duplicate battery reminder")
        })
        assertNull(retainedCaseForDisplay(policy, live, settings, true))
        assertNull(observeSessionBattery(policy, verified, listOf(earbuds), settings, true) {
            error("Native-owned device must not request a duplicate battery reminder")
        })
        // Enabling the feature mid-connection uses the last valid measurement.
        assertNull(retainedCaseForDisplay(policy, verified, disabled, true))
        val retained = retainedCaseForDisplay(policy, verified, settings, true)
        assertEquals(0, retained)
        val display = verified.copy(retainedCasePercent = retained)
        assertNull(display.battery.case.percent)
        assertEquals(BatteryReading(0, false), display.batteryForDisplay.case)
        assertEquals(listOf(0, 80, 90, 0, 0, 0), MiLinkStateCodec.batteryLevels(display))
        assertEquals(BatteryReading(0, false), NativeHeadsetProjection.from(display)?.chargingCase)
        assertTrue(NativeHeadsetProjection.from(display)?.showCaseInPopup == true)

        val updated = earbuds.copy(case = BatteryReading(60, true))
        assertNull(observeSessionBattery(policy, verified.withBattery(updated), listOf(updated),
            settings, nativeOwned = true) { true })
        assertEquals(60, retainedCaseForDisplay(policy, verified, settings, true))
        assertNull(retainedCaseForDisplay(policy, verified.withBattery(updated), settings, true))
        assertFalse(verified.copy(retainedCasePercent = 60).batteryForDisplay.case.charging)
    }

    @Test
    fun nativeClaimCancelsRemindersButPreservesVerifiedCurrentSessionMemory() {
        val policy = BatteryReminderPolicy()
        val low = earbuds.copy(case = BatteryReading(5, false))
        val warning = observeSessionBattery(policy, verified.withBattery(low), listOf(low),
            settings, nativeOwned = false) { true }
        assertTrue(warning?.canPost == true)
        val cancellation = observeSessionBattery(policy, verified, emptyList(), settings,
            nativeOwned = true) { error("Native reminders remain suppressed") }
        assertFalse(cancellation!!.canPost)
        assertTrue(cancellation.levels.isEmpty())
        assertEquals(5, retainedCaseForDisplay(policy, verified, settings, true))
    }

    @Test
    fun unverifiedNativeSessionCannotCacheOrExposeCaseAndNewConnectionStartsEmpty() {
        val reading = earbuds.copy(case = BatteryReading(40, false))
        val wrongAdapter = verified.copy(adapter = StandardEarbudAdapter().snapshot().copy(
            batterySource = BatterySource.PRIVATE_PROTOCOL,
        ))
        val unverified = verified.copy(lifecycle = verified.lifecycle.copy(
            protocolHandshake = ProtocolHandshakeState.PENDING,
        ))
        val systemAggregate = verified.copy(adapter = verified.adapter!!.copy(
            batterySource = BatterySource.SYSTEM_AGGREGATE,
        ))
        val disconnected = verified.copy(lifecycle = DeviceLifecycle())
        val invalidStates = listOf(wrongAdapter, unverified, systemAggregate, disconnected)
        for (state in invalidStates) {
            val policy = BatteryReminderPolicy()
            assertNull(observeSessionBattery(policy, state, listOf(reading), settings, true) { true })
            // Even if the same record later becomes authenticated, no prior unverified value may leak.
            assertNull(retainedCaseForDisplay(policy, verified, settings, true))
            observeSessionBattery(policy, verified.withBattery(reading), listOf(reading), settings, true) { true }
            assertNull(retainedCaseForDisplay(policy, state, settings, true))
        }
        // Session records own a fresh policy, so reconnects and other devices do not inherit data.
        assertNull(retainedCaseForDisplay(BatteryReminderPolicy(), verified, settings, true))
        assertNull(retainedCaseForDisplay(BatteryReminderPolicy(), verified.copy(
            address = "02:00:00:00:00:02",
        ), settings, true))
    }
}
