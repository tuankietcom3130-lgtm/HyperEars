package dev.hyperears.presentation

import java.io.File
import dev.hyperears.integration.EarbudState
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.Locale

/**
 * Read-only search of the Bluetooth host's local Fast Connect cache, based on the
 * EarBudsGlobal v0.28 MiLinkArtwork reader. Never reads another model's image.
 */
internal object StockRedmiPairArtwork {
    private val models = setOf("01013a01", "020101005a")
    private val modelLike = Regex("[0-9a-f]{8}|[0-9a-f]{10}")
    private val explicitPair = Regex("(headset|earbuds?|earphones?)(pair|both|dual)|(pair|both|dual)(headset|earbuds?|earphones?)")
    private val plainPair = Regex("(headset|earbuds?|earphones?)(icon|image|picture)?")
    private const val MAX_DEPTH = 5
    private const val MAX_ENTRIES = 512
    private const val MAX_CANDIDATES = 8
    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val CONNECTED_PAIR = "fc_01013A01_hs_ok.webp"

    // Actual Xiaomi filename observed in this model's Fast Connect cache.
    fun isConnectedPair(file: File): Boolean = file.name.equals(CONNECTED_PAIR, ignoreCase = true)

    private fun score(name: String): Int? {
        val lower = name.lowercase(Locale.ROOT)
        if (lower == CONNECTED_PAIR.lowercase(Locale.ROOT)) return -1
        if (lower.substringAfterLast('.') !in setOf("png", "webp")) return null
        var stem = lower.substringBeforeLast('.').replace(Regex("[-_ .]"), "")
        models.firstOrNull { stem.startsWith(it) }?.let { stem = stem.removePrefix(it) }
        return when {
            explicitPair.matches(stem) -> 0
            plainPair.matches(stem) -> 1
            else -> null // no box, single-side, animation frame or unrelated icon
        }
    }

    fun candidates(root: File): List<File> = runCatching {
        val boundary = root.canonicalFile.toPath()
        if (!Files.isDirectory(root.toPath(), NOFOLLOW_LINKS)) return@runCatching emptyList<File>()
        // Read the exact verified pair directly; the same directory may contain hundreds
        // of numbered animation frames (the old bounded traversal could discard all results).
        for (directory in listOf("01013A01", "01013a01")) {
            val model = root.toPath().resolve(directory)
            if (!Files.isDirectory(model, NOFOLLOW_LINKS)) continue
            for (name in listOf(CONNECTED_PAIR, CONNECTED_PAIR.lowercase(Locale.ROOT))) {
                val candidate = model.resolve(name)
                if (Files.isRegularFile(candidate, NOFOLLOW_LINKS) &&
                    Files.size(candidate) in 1L..MAX_BYTES.toLong() &&
                    candidate.toFile().canonicalFile.toPath().startsWith(boundary)) {
                    return@runCatching listOf(candidate.toFile())
                }
            }
        }
        var visited = 0
        val found = mutableListOf<Pair<Int, Path>>()
        fun scan(directory: Path, depth: Int, insideModel: Boolean) {
            if (depth >= MAX_DEPTH) return
            Files.newDirectoryStream(directory).use { entries ->
                for (path in entries) {
                    if (++visited > MAX_ENTRIES) return
                    val name = path.fileName.toString().lowercase(Locale.ROOT)
                    if (Files.isDirectory(path, NOFOLLOW_LINKS)) {
                        // Known model directories can be nested, but do not enter another model's.
                        if (modelLike.matches(name) && name !in models) continue
                        scan(path, depth + 1, insideModel || name in models)
                    } else if (insideModel && Files.isRegularFile(path, NOFOLLOW_LINKS)) {
                        val rank = score(name) ?: continue
                        if (Files.size(path) !in 1L..MAX_BYTES.toLong()) continue
                        if (path.toFile().canonicalFile.toPath().startsWith(boundary)) {
                            found += rank to path
                        }
                    }
                }
            }
        }
        scan(root.toPath(), 0, false)
        // On budget exhaustion, only keep the exact known connected-pair filename.
        found.filter { visited <= MAX_ENTRIES || it.first == -1 }
            .sortedWith(compareBy<Pair<Int, Path>> { it.first }.thenBy { it.second.toString() })
            .take(MAX_CANDIDATES).map { it.second.toFile() }
    }.getOrDefault(emptyList())

    fun readCandidate(file: File): ByteArray? = runCatching {
        // No following final symlinks; a changing file cannot exceed the fixed byte budget.
        Files.newInputStream(file.toPath(), NOFOLLOW_LINKS).use { stream ->
            stream.readNBytes(MAX_BYTES + 1).takeIf { it.isNotEmpty() && it.size <= MAX_BYTES }
        }
    }.getOrNull()
}

/** Actual model ID from EarBudsGlobal's verified local V1 renderer; never a MiLink carrier. */
internal fun verifiedRedmiArtworkModel(state: EarbudState, kind: NativeWindowKind): String? =
    "01013A01".takeIf { kind == NativeWindowKind.LEGACY_XIAOMI && canPreviewNativeOwnedRedmi(state) }
