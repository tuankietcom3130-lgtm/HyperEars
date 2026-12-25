// SPDX-License-Identifier: GPL-3.0-only
package dev.hyperears.presentation

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.PowerManager
import android.os.UserManager
import androidx.annotation.StringRes
import androidx.core.graphics.drawable.toBitmap
import dev.hyperears.R
import dev.hyperears.bridge.ModuleContract
import dev.hyperears.hook.ModuleLog
import dev.hyperears.hook.maskBluetoothAddress
import dev.hyperears.integration.HeadsetArtwork
import org.json.JSONObject

/** A separate short status Island, never the OEM battery Island or persistent Focus card. */
internal class ConnectionStatusIsland(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val artwork by lazy { NativeArtworkLoader(context) }
    private val connections = ConnectionIslandLedger<Picture>()

    data class Picture(val projection: NativeHeadsetProjection, val verifiedRedmi: Boolean)

    fun remember(projection: NativeHeadsetProjection, connection: String, verifiedRedmi: Boolean) {
        connections.remember(projection.address, connection, Picture(projection, verifiedRedmi))
    }

    fun connected(projection: NativeHeadsetProjection, verifiedRedmi: Boolean): NativePresentationResult =
        publish(Picture(projection, verifiedRedmi), true)

    fun disconnected(address: String, connection: String?, physicalDisconnected: Boolean, enabled: Boolean) {
        val picture = connections.consume(address, connection, physicalDisconnected) ?: return
        if (enabled) publish(picture, false)
    }

    fun forget(address: String) = connections.forget(address)

    fun clear() {
        connections.clear()
        runCatching {
            manager.activeNotifications.filter { it.id == ID && it.tag?.startsWith(PREFIX) == true }
                .forEach { manager.cancel(it.tag, ID) }
        }.onFailure { ModuleLog.warn("ConnectionIsland", "cleanup failed", it) }
    }

    private fun text(@StringRes id: Int): String =
        context.packageManager.getResourcesForApplication(ModuleContract.MODULE_PACKAGE).getString(id)

    private fun screenAvailable(): Boolean {
        val user = context.getSystemService(UserManager::class.java)
        return user.isUserUnlocked && user.isUserForeground &&
            context.getSystemService(PowerManager::class.java).isInteractive &&
            !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
    }

    private fun icon(picture: Picture): Icon = runCatching {
        val p = picture.projection
        val fallback = HeadsetArtwork.defaultFor(p.form).headset
        val drawable = artwork.loadHeadsets(p.artwork.headset, fallback, 1, picture.verifiedRedmi).single()
        val w = drawable.intrinsicWidth.coerceAtLeast(1)
        val h = drawable.intrinsicHeight.coerceAtLeast(1)
        val scale = minOf(1f, 160f / maxOf(w, h))
        Icon.createWithBitmap(drawable.toBitmap((w * scale).toInt().coerceAtLeast(1),
            (h * scale).toInt().coerceAtLeast(1)))
    }.getOrElse { Icon.createWithResource(context, android.R.drawable.stat_sys_data_bluetooth) }

    @SuppressLint("MissingPermission")
    private fun publish(picture: Picture, connected: Boolean): NativePresentationResult = runCatching {
        if (!screenAvailable()) return NativePresentationResult.SCREEN_UNAVAILABLE
        if (!manager.areNotificationsEnabled()) return NativePresentationResult.NATIVE_DISABLED
        manager.createNotificationChannel(NotificationChannel(CHANNEL, text(R.string.connection_status_channel),
            NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        })
        val channel = manager.getNotificationChannel(CHANNEL)
        if (channel == null || channel.importance == NotificationManager.IMPORTANCE_NONE) {
            ModuleLog.debug("ConnectionIsland", "connection channel blocked")
            return NativePresentationResult.NATIVE_DISABLED
        }
        val p = picture.projection
        val status = text(if (connected) R.string.connected else R.string.disconnected)
        val name = p.name
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(name).setContentText(status).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_SECRET).setAutoCancel(true)
            .setTimeoutAfter(DISPLAY_MS + 2_000L)
            .addExtras(extras(name, status, icon(picture))).build()
        val tag = "$PREFIX${p.address}"
        // Start a fresh animation if the connect hint is still present on disconnect.
        manager.cancel(tag, ID)
        manager.notify(tag, ID, notification)
        ModuleLog.debug("ConnectionIsland") {
            "posted connected=$connected address=${maskBluetoothAddress(p.address)} importance=${channel.importance}"
        }
        NativePresentationResult.SUBMITTED
    }.getOrElse {
        ModuleLog.warn("ConnectionIsland", "publication failed", it)
        NativePresentationResult.FAILED
    }

    private fun extras(name: String, status: String, icon: Icon): Bundle {
        // Same Xiaomi protocol-3 two-sided layout used by EarBudsGlobal.
        val picture = JSONObject().put("type", 1).put("pic", PICTURE)
        val left = JSONObject().put("type", 1).put("picInfo", picture)
            .put("textInfo", JSONObject().put("title", name))
        val large = JSONObject().put("imageTextInfoLeft", left)
            .put("textInfo", JSONObject().put("title", status))
        val island = JSONObject().put("islandProperty", 1).put("islandPriority", 2)
            .put("islandTimeout", DISPLAY_SECONDS).put("dismissIsland", false)
            .put("smallIslandArea", JSONObject().put("picInfo", picture)).put("bigIslandArea", large)
        val parameters = JSONObject().put("protocol", 3).put("business", BUSINESS).put("ticker", name)
            .put("updatable", false).put("enableFloat", true).put("islandFirstFloat", false)
            .put("isShowNotification", false)
            .put("iconTextInfo", JSONObject().put("title", name).put("content", status)
                .put("animIconInfo", JSONObject().put("type", 0).put("src", PICTURE)))
            .put("param_island", island)
        return Bundle().apply {
            putBundle("miui.focus.pics", Bundle().apply { putParcelable(PICTURE, icon) })
            putString("miui.focus.param", JSONObject().put("param_v2", parameters).toString())
        }
    }

    private companion object {
        const val DISPLAY_SECONDS = 3
        const val DISPLAY_MS = 3_000L
        const val ID = 10004
        const val CHANNEL = "buds_connection_island_v2"
        const val BUSINESS = "buds_connection_island"
        const val PREFIX = "BudsConnection:"
        const val PICTURE = "miui.focus.pic_buds_connection"
    }
}

/** Disconnect is emitted once for a previously observed real connection; logical replacement
 *  and duplicate profile events do not consume the new physical connection. */
internal class ConnectionIslandLedger<T> {
    private data class Entry<T>(val connection: String, val value: T)
    private val entries = mutableMapOf<String, Entry<T>>()

    fun remember(address: String, connection: String, value: T) {
        entries[address] = Entry(connection, value)
    }

    fun consume(address: String, connection: String?, physicalDisconnected: Boolean): T? {
        val entry = entries[address] ?: return null
        if (!physicalDisconnected || (connection != null && entry.connection != connection)) return null
        return entries.remove(address)?.value
    }

    fun forget(address: String) { entries.remove(address) }

    fun clear() = entries.clear()
}
