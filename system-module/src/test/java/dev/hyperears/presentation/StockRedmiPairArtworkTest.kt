package dev.hyperears.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import dev.hyperears.integration.DeviceLifecycle
import dev.hyperears.integration.EarbudState
import dev.hyperears.integration.PrivateTransportState
import dev.hyperears.integration.ProtocolHandshakeState
import dev.hyperears.integration.RedmiBuds8LiteAdapter
import dev.hyperears.integration.StandardEarbudAdapter
import dev.hyperears.integration.SystemProfileState
import java.nio.file.Files

class StockRedmiPairArtworkTest {
    @get:Rule val temp = TemporaryFolder()

    private fun image(root: File, relative: String): File = File(root, relative).apply {
        parentFile.mkdirs()
        writeBytes(byteArrayOf(1, 2, 3))
    }

    @Test
    fun nativeArtworkModelRequiresVerifiedRedmiAndLegacyWindow() {
        val state = EarbudState(
            address = "02:00:00:00:00:01",
            adapter = RedmiBuds8LiteAdapter().snapshot(),
            lifecycle = DeviceLifecycle(
                systemProfile = SystemProfileState.CONNECTED,
                privateTransport = PrivateTransportState.CONNECTED,
                protocolHandshake = ProtocolHandshakeState.CONFIRMED,
            ),
        )
        assertEquals("01013A01", verifiedRedmiArtworkModel(state, NativeWindowKind.LEGACY_XIAOMI))
        assertNull(verifiedRedmiArtworkModel(state, NativeWindowKind.AIRPODS))
        assertNull(verifiedRedmiArtworkModel(state.copy(adapter = StandardEarbudAdapter().snapshot()),
            NativeWindowKind.LEGACY_XIAOMI))
        assertNull(verifiedRedmiArtworkModel(state.copy(lifecycle = state.lifecycle.copy(
            protocolHandshake = ProtocolHandshakeState.PENDING)), NativeWindowKind.LEGACY_XIAOMI))
        assertNull(verifiedRedmiArtworkModel(state.copy(lifecycle = DeviceLifecycle()),
            NativeWindowKind.LEGACY_XIAOMI))
    }

    @Test
    fun exactModelAndExplicitPairWinOverOtherModelsAndSingleSides() {
        val root = temp.newFolder()
        val plain = image(root, "01013A01/headset.png")
        val explicit = image(root, "v1/020101005A/earbuds_both.webp")
        image(root, "01013A010/headset_pair.png")
        image(root, "01013A01/headset_left.png")
        image(root, "01013A01/headset_box.png")
        image(root, "01013A01/earbuds_case.webp")
        image(root, "01013A01/headset0001.png")
        image(root, "other/headset_pair.png")
        assertEquals(listOf(explicit, plain), StockRedmiPairArtwork.candidates(root))
        assertTrue(StockRedmiPairArtwork.readCandidate(explicit)!!.contentEquals(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun missingOversizeAndSymbolicLinksHaveSafeFallback() {
        val root = temp.newFolder()
        val outside = image(temp.newFolder(), "headset.png")
        val model = File(root, "01013A01").apply { mkdirs() }
        Files.createSymbolicLink(File(model, "headset.png").toPath(), outside.toPath())
        File(model, "earbuds.png").writeBytes(ByteArray(2 * 1024 * 1024 + 1))
        assertTrue(StockRedmiPairArtwork.candidates(root).isEmpty())
        assertNull(StockRedmiPairArtwork.readCandidate(File(model, "headset.png")))
        assertTrue(StockRedmiPairArtwork.candidates(File(root, "missing")).isEmpty())
    }

    @Test
    fun excessiveDirectoryEntriesAbandonLookup() {
        val root = temp.newFolder()
        image(root, "01013A01/headset_pair.png")
        repeat(513) { image(root, "unused_$it") }
        assertTrue(StockRedmiPairArtwork.candidates(root).isEmpty())
    }
}
