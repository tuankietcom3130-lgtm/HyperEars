package dev.hyperears.presentation

import android.bluetooth.BluetoothDevice
import android.content.Context
import dev.hyperears.hook.HookContext
import dev.hyperears.hook.ModuleLog
import dev.hyperears.hook.maskBluetoothAddress
import dev.hyperears.integration.HeadsetFormFactor
import java.lang.reflect.Method

/** Reuses the native AirPods connection notification, with a call-scoped read-only state source. */
internal class NativeConnectionHint(private val stateGetter: Method) : HookContext(), NativeConnectionPresenter {
    private val current = ThreadLocal<NativeHeadsetProjection?>()
    private lateinit var notificationType: Class<*>
    private var singleBatteryResource: Method? = null

    override fun install() {
        notificationType = findClass("com.android.bluetooth.ble.app.MiuiBluetoothNotification")
        val render = NativeMembers.method(notificationType, "showConnectToastForAirPods",
            Int::class.javaPrimitiveType!!, BluetoothDevice::class.java, Int::class.javaPrimitiveType!!)
        // ART may have inlined the native state reader before the callback is installed.
        // Keep the existing synchronous, address-scoped hook rather than writing OEM caches.
        if (!runCatching { module.deoptimize(render) }.getOrDefault(false)) {
            ModuleLog.debug("NativeHint", "renderer deoptimization unavailable")
        }
        require(stateGetter.parameterTypes.contentEquals(arrayOf(String::class.java, Context::class.java)))
        require(stateGetter.returnType == Array<String>::class.java)
        hookBefore(stateGetter) {
            val state = current.get() ?: return@hookBefore
            if (args[0] != state.address) return@hookBefore
            // This native getter uses a different ordering from the popup Controller's getter.
            result = arrayOf("false", state.left.percent?.toString() ?: "-",
                "false", state.right.percent?.toString() ?: "-",
                state.chargingCase.percent?.toString() ?: "-", state.left.charging.toString(),
                state.right.charging.toString(), state.chargingCase.charging.toString(), "", "true")
        }
        runCatching {
            val resource = NativeMembers.method(notificationType, "getResourceUri",
                String::class.java, String::class.java)
            hookBefore(resource) {
                val state = current.get() ?: return@hookBefore
                if (state.singleBattery && state.form == HeadsetFormFactor.TWS &&
                    args[0] == "single_battery_head" && args[1] == null) {
                    result = resource.invoke(instance, state.singleBatteryHintArtwork, null)
                }
            }
            singleBatteryResource = resource
        }.onFailure { ModuleLog.debug("NativeHint", "single-battery TWS resource entry unavailable") }
    }

    override fun show(
        projection: NativeHeadsetProjection,
        device: BluetoothDevice,
        latest: () -> NativeHeadsetProjection?,
    ): NativePresentationResult {
        val live = latest()?.takeIf { it.address == projection.address }
            ?: return NativePresentationResult.NO_DEVICE
        if (!live.canShowConnectionHint) {
            ModuleLog.debug("NativeHint", "not submitted: usable ear battery unavailable " +
                "form=${live.form} single=${live.singleBattery}")
            return NativePresentationResult.NO_BATTERY
        }
        val native = NativeMembers.field(notificationType, "mMiuiBluetoothNotification").get(null)
            ?: return NativePresentationResult.HOST_UNAVAILABLE
        if (live.singleBattery && live.form == HeadsetFormFactor.TWS &&
            runCatching { singleBatteryResource?.invoke(native, live.singleBatteryHintArtwork, null) }
                .getOrNull() == null) {
            ModuleLog.debug("NativeHint", "not submitted: single-battery TWS resource unavailable")
            return NativePresentationResult.RESOURCE_UNAVAILABLE
        }
        val previous = current.get()
        current.set(live)
        return try {
            NativeMembers.method(notificationType, "showConnectToastForAirPods",
                Int::class.javaPrimitiveType!!, BluetoothDevice::class.java, Int::class.javaPrimitiveType!!)
                .invoke(native, 2, device, if (live.singleBattery) 3 else 0)
            ModuleLog.debug("NativeHint", "submitted address=${maskBluetoothAddress(live.address)} " +
                "left=${live.left.percent} right=${live.right.percent} single=${live.singleBattery}")
            NativePresentationResult.SUBMITTED
        } finally {
            if (previous == null) current.remove() else current.set(previous)
        }
    }

}
