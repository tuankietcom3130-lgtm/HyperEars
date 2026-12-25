package dev.hyperears.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class StockRedmiPairArtworkTest {
    @get:Rule val temp = TemporaryFolder()

    private fun image(root: File, relative: String): File = File(root, relative).apply {
        parentFile.mkdirs()
        writeBytes(byteArrayOf(1, 2, 3))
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
