package dev.hyperears.runtime

import android.bluetooth.BluetoothClass
import dev.hyperears.integration.EarbudAdapterRegistry
import dev.hyperears.integration.PlatformReservedHeadsetPolicy
import dev.hyperears.integration.RedmiBuds8LiteAdapter
import dev.hyperears.integration.StandardEarbudAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothEarbudIdentityTest {
    @Test
    fun recognizesConservativeEarbudNameFallbacks() {
        assertTrue(isLikelyEarbudName("vivo TWS 3e"))
        assertTrue(isLikelyEarbudName("OPPO Enco Air5"))
        assertTrue(isLikelyEarbudName("Galaxy Buds3 Pro"))
        assertTrue(isLikelyEarbudName("LE-电音耳机"))
        assertTrue(isLikelyEarbudName("HUAWEI FreeClip 2"))
        assertFalse(isLikelyEarbudName("HUAWEI FreeLace Pro"))
    }

    @Test
    fun doesNotClassifySpeakersCarsOrUnrelatedDevicesByName() {
        assertFalse(isLikelyEarbudName("Living Room Speaker"))
        assertFalse(isLikelyEarbudName("Xiaomi Sound"))
        assertFalse(isLikelyEarbudName("Car Multimedia"))
        assertFalse(isLikelyEarbudName(null))
    }

    @Test
    fun xiaomiAndRedmiHeadsetsAreNotReservedByBrand() {
        listOf(
            "REDMI Buds 8 Lite",
            "Xiaomi Buds 5 Pro",
            "REDMI Buds 6 Pro",
            "Mi True Wireless Earphones 2",
            "Redmi AirDots",
        ).forEach { name ->
            val identity = buildEarbudIdentity(name, null)
            assertTrue(name, identity.standardHeadset)
            assertFalse(name, identity.nativeSystemEarbud)
            assertFalse(name, PlatformReservedHeadsetPolicy.reserves(identity))
            val expected = if (name == "REDMI Buds 8 Lite") RedmiBuds8LiteAdapter.ID else StandardEarbudAdapter.ID
            assertEquals(name, expected, EarbudAdapterRegistry.select(identity)?.id)
        }
    }

    @Test
    fun classificationDoesNotClaimSpeakersOrRemoveAppleReservation() {
        val speaker = buildEarbudIdentity("Xiaomi Sound", BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER)
        assertFalse(speaker.standardHeadset)
        assertNull(EarbudAdapterRegistry.select(speaker))

        val renamed = buildEarbudIdentity("My Redmi Device", BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES)
        assertTrue(renamed.standardHeadset)
        assertEquals(StandardEarbudAdapter.ID, EarbudAdapterRegistry.select(renamed)?.id)

        val airpods = buildEarbudIdentity("AirPods Pro", null)
        assertTrue(PlatformReservedHeadsetPolicy.reserves(airpods))
        assertNull(EarbudAdapterRegistry.select(airpods))

        val appleService = buildEarbudIdentity(
            "Headset",
            null,
            serviceUuids = setOf("74ec2172-0bad-4d01-8f77-997b2be0722a"),
        )
        assertTrue(PlatformReservedHeadsetPolicy.reserves(appleService))
        assertNull(EarbudAdapterRegistry.select(appleService))
    }
}
