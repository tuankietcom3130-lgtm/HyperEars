// SPDX-License-Identifier: GPL-3.0-only
package dev.hyperears.presentation

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.os.SystemClock
import dev.hyperears.hook.HookContext
import dev.hyperears.hook.ModuleLog
import dev.hyperears.hook.maskBluetoothAddress
import dev.hyperears.integration.EarbudState
import dev.hyperears.settings.ModuleSettingsRuntime

/**
 * The stock reconnect/wear island does not go through HyperEars' preview renderer.
 * The exact six-argument host method is documented by the earlier EarBudsGlobal Dali integration
 * (FastConnectPopup.watchIslandBattery). Never change the device's identity, mode or case slot.
 */
internal class StockRedmiIslandBattery(
    private val current: (String) -> Pair<EarbudState, NativePresentationMetadata>?,
    private val refresh: (String) -> Unit,
) : HookContext() {
    @SuppressLint("MissingPermission")
    override fun install() {
        val host = findClass(NativeHostResolver.NOTIFICATION)
        val int = Int::class.javaPrimitiveType!!
        val toast = NativeMembers.method(host, "handleShowConnectedToast",
            int, int, int, int, BluetoothDevice::class.java, String::class.java)
        require(toast.returnType == Void.TYPE)
        module.hook(toast).intercept { chain ->
            if (ModuleSettingsRuntime.current.modulePaused) return@intercept chain.proceed()
            val device = chain.args[4] as? BluetoothDevice ?: return@intercept chain.proceed()
            val model = chain.args[5] as? String ?: return@intercept chain.proceed()
            if (!isRedmiIslandModel(model)) return@intercept chain.proceed()
            val address = runCatching { device.address }.getOrNull() ?: return@intercept chain.proceed()
            val (state, metadata) = current(address) ?: return@intercept chain.proceed()
            if (!canAutoPresentRedmi(state)) return@intercept chain.proceed()
            val left = chain.args[1] as? Int ?: return@intercept chain.proceed()
            val right = chain.args[2] as? Int ?: return@intercept chain.proceed()
            val age = metadata.privateBatteryAtElapsedMs?.let { SystemClock.elapsedRealtime() - it }
            val replacement = reconcileStockRedmiEarBattery(state, model, age, left, right)
            ModuleLog.debug("StockRedmiIsland") {
                "address=${maskBluetoothAddress(address)} ageMs=$age stock=$left/$right " +
                    "direct=${state.battery.left.percent}/${state.battery.right.percent} " +
                    "output=${replacement.first}/${replacement.second}"
            }
            if (age == null || age !in 0L..STOCK_REDMI_BATTERY_FRESHNESS_MS) refresh(address)
            if (replacement.first == left && replacement.second == right) return@intercept chain.proceed()
            val args = chain.args.toTypedArray()
            args[1] = replacement.first
            args[2] = replacement.second
            chain.proceed(args)
        }
        ModuleLog.debug("StockRedmiIsland", "stock connected/wear island battery hook installed")
    }
}

internal const val STOCK_REDMI_BATTERY_FRESHNESS_MS = 15_000L

internal fun isRedmiIslandModel(value: String): Boolean =
    value.equals("01013A01", ignoreCase = true) || value.equals("020101005A", ignoreCase = true)

/** Same-session authoritative ear battery only. An absent/expired value leaves native untouched. */
internal fun reconcileStockRedmiEarBattery(
    state: EarbudState, model: String, ageMs: Long?, stockLeft: Int, stockRight: Int,
): Pair<Int, Int> {
    if (!isRedmiIslandModel(model) || !canAutoPresentRedmi(state) ||
        ageMs == null || ageMs !in 0L..STOCK_REDMI_BATTERY_FRESHNESS_MS) {
        return stockLeft to stockRight
    }
    return (state.battery.left.percent ?: stockLeft) to (state.battery.right.percent ?: stockRight)
}
