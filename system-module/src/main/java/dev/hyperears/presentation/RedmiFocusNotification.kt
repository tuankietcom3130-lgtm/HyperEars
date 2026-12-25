// SPDX-License-Identifier: GPL-3.0-only
package dev.hyperears.presentation

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.IBinder
import androidx.annotation.StringRes
import dev.hyperears.R
import dev.hyperears.bridge.BroadcastIdentity
import dev.hyperears.bridge.HeadsetSettingsNavigator
import dev.hyperears.bridge.ModuleContract
import dev.hyperears.hook.ModuleLog
import dev.hyperears.hook.maskBluetoothAddress
import dev.hyperears.integration.EarbudState
import dev.hyperears.integration.StandardControlRequest
import dev.hyperears.settings.ModuleSettingsRuntime
import dev.hyperears.settings.MoreSettingsTarget
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** One opt-in Focus per verified Redmi connection, reusing Xiaomi's existing detail tag/id. */
internal class RedmiFocusNotification(private val context: Context) {
    private data class Record(
        val state: EarbudState, val session: String, val connection: String,
        val producer: IBinder, val token: String, val settingsTarget: MoreSettingsTarget,
    )
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val records = ConcurrentHashMap<String, Record>()

    // This object runs inside com.xiaomi.bluetooth, not HyperEarsApplication. Resolve
    // strings from the installed module resources without invoking app-only appStrings.
    private fun moduleText(@StringRes id: Int): String =
        context.packageManager.getResourcesForApplication(ModuleContract.MODULE_PACKAGE).getString(id)

    init {
        context.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != RedmiFocusContract.ACTION || !enabled()) return
                val address = intent.getStringExtra(RedmiFocusContract.ADDRESS) ?: return
                val record = records[address] ?: return
                val token = intent.getStringExtra(RedmiFocusContract.TOKEN)
                val command = intent.getStringExtra(RedmiFocusContract.COMMAND) ?: return
                if (token != record.token || intent.identifier != actionId(record, command) ||
                    !current(record)) return
                when (command) {
                    CYCLE -> RedmiFocusContract.nextMode(record.state)?.let {
                        BroadcastIdentity.send(context, ModuleContract.control(
                            StandardControlRequest.SetNoiseMode(it), address, record.session)
                            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND))
                    }
                    DISCONNECT -> disconnect(record)
                }
            }
        }, IntentFilter(RedmiFocusContract.ACTION), Context.RECEIVER_NOT_EXPORTED)
    }

    private fun enabled() = ModuleSettingsRuntime.current.let { it.headsetDetailNotification && !it.modulePaused }
    private fun current(record: Record): Boolean = record.producer.isBinderAlive &&
        record.state.address?.let(records::get) == record && RedmiFocusContract.eligible(record.state)

    @SuppressLint("MissingPermission")
    fun update(state: EarbudState, session: String, connection: String, producer: IBinder) {
        val address = state.address ?: return
        if (!enabled() || !RedmiFocusContract.eligible(state) || !producer.isBinderAlive ||
            !RedmiFocusContract.hasLiveBattery(state)) {
            ModuleLog.debug("RedmiFocus") {
                "skipped enabled=${enabled()} eligible=${RedmiFocusContract.eligible(state)} " +
                    "producer=${producer.isBinderAlive} privateBattery=${RedmiFocusContract.hasLiveBattery(state)}"
            }
            remove(address)
            return
        }
        val old = records[address]
        val record = Record(state, session, connection, producer,
            old?.takeIf { it.session == session && it.connection == connection && it.producer == producer }?.token
                ?: UUID.randomUUID().toString(), ModuleSettingsRuntime.current.moreSettingsTarget)
        records[address] = record
        val stock = runCatching { visible(address) }.getOrNull()
        if (old != null && old.token == record.token && old.state.batteryForDisplay == state.batteryForDisplay &&
            old.state.noiseMode == state.noiseMode && old.state.adapter == state.adapter &&
            old.settingsTarget == record.settingsTarget &&
            stock?.extras?.getString(RedmiFocusContract.MARKER) == record.token) return
        runCatching {
            if (!notifications.areNotificationsEnabled()) {
                ModuleLog.debug("RedmiFocus", "Bluetooth host notifications disabled")
                return
            }
            // Same device-specific channel as the working EarBudsGlobal Focus implementation.
            // Reuse the stock channel when available, preserving the user's permissions.
            val channelId = stock?.channelId ?: tag(address)
            if (notifications.getNotificationChannel(channelId) == null) {
                notifications.createNotificationChannel(NotificationChannel(channelId,
                    moduleText(R.string.headset_battery_notification), NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { setSound(null, null); enableVibration(false); setShowBadge(false) })
            }
            val channel = notifications.getNotificationChannel(channelId)
            if (channel == null || channel.importance == NotificationManager.IMPORTANCE_NONE) {
                ModuleLog.debug("RedmiFocus", "Focus channel unavailable or blocked")
                return
            }
            val enhanced = notification(record, channelId, stock) ?: return
            notifications.notify(tag(address), ID, enhanced)
            ModuleLog.debug("RedmiFocus") {
                "posted address=${maskBluetoothAddress(address)} channelImportance=${channel.importance}"
            }
        }.onFailure { ModuleLog.warn("RedmiFocus", "publication failed", it) }
    }

    /** A later real OEM post must not restore a second/incomplete card while opted in.
     * Only the exact existing BTHeadset tag and ID for a verified current session qualify. */
    fun enhanceNative(tag: Any?, id: Any?, original: Notification?): Notification? {
        if (!enabled() || id != ID || original == null || tag !is String || !tag.startsWith(PREFIX)) return null
        val record = records[tag.removePrefix(PREFIX)] ?: return null
        if (!current(record) || original.extras?.getString(RedmiFocusContract.MARKER) == record.token) return null
        return runCatching { notification(record, original.channelId, original) }.getOrNull()
    }

    private fun notification(record: Record, channelId: String, stock: Notification?): Notification? {
        if (!current(record)) return null
        val state = record.state
        val address = state.address ?: return null
        val battery = state.batteryForDisplay
        fun percent(value: Int?) = value?.let { "$it%" } ?: "–"
        val title = state.deviceName?.takeIf(String::isNotBlank) ?: "REDMI Buds 8 Lite"
        val body = "${moduleText(R.string.low_battery_left)} ${percent(battery.left.percent)} · " +
            "${moduleText(R.string.low_battery_right)} ${percent(battery.right.percent)} · " +
            "${moduleText(R.string.low_battery_case)} ${percent(battery.case.percent)}"
        val quit = action(record, DISCONNECT)
        val settingsClick = runCatching {
            HeadsetSettingsNavigator.notificationIntent(context, address, state, record.settingsTarget,
                actionId(record, "settings"))
        }.onFailure { ModuleLog.warn("RedmiFocus", "settings destination unavailable", it) }.getOrNull()
        // Match the established Focus renderer: provide a self-contained bitmap, not a
        // resource ID in the module package which SystemUI might not resolve in the host.
        val picture = runCatching {
            val resources = context.packageManager.getResourcesForApplication(ModuleContract.MODULE_PACKAGE)
            BitmapFactory.decodeResource(resources, R.drawable.headset_redmi_buds_8_lite_case)
                ?.let(Icon::createWithBitmap)
        }.getOrNull() ?: Icon.createWithResource(context, android.R.drawable.stat_sys_data_bluetooth)
        val actions = Bundle()
        val buttons = JSONArray()
        fun add(key: String, label: String, action: PendingIntent, icon: Int) {
            actions.putParcelable(key, Notification.Action.Builder(Icon.createWithResource(context, icon), label, action).build())
            buttons.put(JSONObject().put("type", 2).put("action", key).put("actionTitle", label))
        }
        if (RedmiFocusContract.nextMode(state) != null) {
            add("key_anc_cycle", moduleText(R.string.focus_cycle_anc), action(record, CYCLE),
                android.R.drawable.ic_lock_silent_mode)
        }
        add("key_disconnect", moduleText(R.string.focus_disconnect), quit, android.R.drawable.ic_delete)
        val text = JSONObject().put("title", title).put("content", body)
        // Xiaomi's documented dismissIsland flag hides the compact Island independently
        // from isShowNotification. Also suppress initial/update float and omit bar/AOD hints.
        val islandPic = JSONObject().put("type", 1).put("pic", PICTURE)
        val hiddenIsland = JSONObject().put("dismissIsland", true)
            .put("smallIslandArea", JSONObject().put("picInfo", islandPic))
            .put("bigIslandArea", JSONObject()
                .put("imageTextInfoLeft", JSONObject().put("type", 1).put("picInfo", islandPic)
                    .put("textInfo", JSONObject().put("title", title)))
                .put("textInfo", JSONObject().put("title", body)))
        val parameters = JSONObject().put("protocol", 1).put("enableFloat", false)
            .put("islandFirstFloat", false).put("updatable", true).put("isShowNotification", true)
            .put("business", "buds_battery_focus").put("param_island", hiddenIsland)
            .put("baseInfo", JSONObject().put("type", 2).put("title", title).put("content", body))
            .put("iconTextInfo", text.put("animIconInfo", JSONObject().put("type", 0).put("src", PICTURE)))
            .put("textButton", buttons)
        val extras = Bundle().apply {
            putString(RedmiFocusContract.MARKER, record.token)
            putBundle("miui.focus.actions", actions)
            putBundle("miui.focus.pics", Bundle().apply { putParcelable(PICTURE, picture) })
            putString("miui.focus.param", JSONObject().put("param_v2", parameters).toString())
        }
        // Same tag and channel as stock; no Android action row duplicating Focus buttons.
        return Notification.Builder(context, channelId)
            .setSmallIcon(stock?.smallIcon ?: Icon.createWithResource(context, android.R.drawable.stat_sys_data_bluetooth))
            .setLargeIcon(picture).setContentTitle(title).setContentText(body).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOnlyAlertOnce(true)
            .setContentIntent(settingsClick).addExtras(extras).build()
    }

    @SuppressLint("MissingPermission")
    private fun disconnect(record: Record) {
        val address = record.state.address ?: return
        val device = context.getSystemService(BluetoothManager::class.java)?.adapter?.getRemoteDevice(address) ?: return
        // Reuse the stock Bluetooth detail-card disconnect action, with the actual device object.
        val data = Bundle().apply { putParcelable("Device", device) }
        BroadcastIdentity.send(context, Intent("com.android.bluetooth.headset.notification")
            .setPackage(context.packageName).setIdentifier(tag(address))
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra("btData", data).putExtra("disconnect", "1"))
    }

    private fun action(record: Record, command: String): PendingIntent = PendingIntent.getBroadcast(context, 0,
        Intent(RedmiFocusContract.ACTION).setPackage(context.packageName)
            .setIdentifier(actionId(record, command)).putExtra(RedmiFocusContract.ADDRESS, record.state.address)
            .putExtra(RedmiFocusContract.TOKEN, record.token).putExtra(RedmiFocusContract.COMMAND, command),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun remove(address: String) {
        val record = records.remove(address) ?: return
        runCatching {
            if (visible(address)?.extras?.getString(RedmiFocusContract.MARKER) == record.token) notifications.cancel(tag(address), ID)
        }
    }

    fun clear() = records.keys.toList().forEach(::remove)

    private fun visible(address: String): Notification? =
        notifications.activeNotifications.singleOrNull { it.tag == tag(address) && it.id == ID }?.notification

    private fun tag(address: String) = "$PREFIX$address"
    private fun actionId(record: Record, command: String) = "focus:${record.state.address}:${record.token}:$command"

    private companion object {
        const val PREFIX = "BTHeadset"
        const val ID = 10003
        const val PICTURE = "key_headset"
        const val CYCLE = "cycle"
        const val DISCONNECT = "disconnect"
    }
}
