package dev.hyperears.presentation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import androidx.core.graphics.drawable.toDrawable
import android.util.LruCache
import dev.hyperears.bridge.ModuleContract
import dev.hyperears.integration.HeadsetArtworkId
import dev.hyperears.hook.ModuleLog
import java.io.File

/** Bundled artwork plus the verified Redmi model's existing local Bluetooth-host cache. */
internal class NativeArtworkLoader(private val context: Context) {
    private val resources = context.packageManager.getResourcesForApplication(ModuleContract.MODULE_PACKAGE)
    private val cache = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    fun loadHeadsets(
        id: HeadsetArtworkId,
        fallback: HeadsetArtworkId,
        count: Int,
        verifiedRedmi: Boolean,
    ): List<Drawable> {
        val stock = if (verifiedRedmi) runCatching { loadStockRedmiPair() }.getOrNull() else null
        if (verifiedRedmi) {
            ModuleLog.debug("NativeArtwork", if (stock == null) "Redmi pair fallback" else "Redmi stock pair loaded")
        }
        return List(count) { stock?.toDrawable(resources) ?: load(id, fallback) }
    }

    private fun loadStockRedmiPair(): Bitmap? {
        // Never create another package context or accept an external path.
        if (context.packageName != ModuleContract.NATIVE_HEADSET_PACKAGE) return null
        val key = "stock-redmi-buds-8-lite-pair"
        return synchronized(cache) {
            cache[key]?.let { return@synchronized it }
            val storage = context.createDeviceProtectedStorageContext()
            val root = File(storage.filesDir, "fc_resources")
            for (candidate in StockRedmiPairArtwork.candidates(root)) {
                val bytes = StockRedmiPairArtwork.readCandidate(candidate) ?: continue
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outMimeType !in setOf("image/png", "image/webp") ||
                    bounds.outWidth !in 24..4096 || bounds.outHeight !in 24..4096) continue
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 640) sample *= 2
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                    BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inScaled = false
                    }) ?: continue
                // The exact system connected-pair image may use an opaque WebP; unlike
                // the heuristic candidates its model and role are already established.
                if (!decoded.hasAlpha() && !StockRedmiPairArtwork.isConnectedPair(candidate)) {
                    decoded.recycle(); continue
                }
                ModuleLog.debug("NativeArtwork") {
                    "Redmi pair file=${candidate.name} size=${decoded.width}x${decoded.height} alpha=${decoded.hasAlpha()}"
                }
                cache.put(key, decoded)
                return@synchronized decoded
            }
            null
        }
    }

    @Suppress("DiscouragedApi")
    @android.annotation.SuppressLint("DiscouragedApi")
    fun load(id: HeadsetArtworkId, fallback: HeadsetArtworkId): Drawable {
        val bitmap = cache[id.value] ?: synchronized(cache) {
            cache[id.value] ?: run {
                fun decode(name: String): Bitmap? {
                    val resource = resources.getIdentifier(name, "drawable", ModuleContract.MODULE_PACKAGE)
                    if (resource == 0) return null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeResource(resources, resource, bounds)
                    if (bounds.outWidth !in 1..4096 || bounds.outHeight !in 1..4096) return null
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 640) sample *= 2
                    return BitmapFactory.decodeResource(resources, resource, BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inScaled = false
                    })
                }
                requireNotNull(decode(id.value) ?: decode(fallback.value)).also { cache.put(id.value, it) }
            }
        }
        // A fresh drawable per native view prevents shared bounds/state between windows.
        return bitmap.toDrawable(resources)
    }
}
