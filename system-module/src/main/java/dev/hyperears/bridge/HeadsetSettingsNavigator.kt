package dev.hyperears.bridge

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import dev.hyperears.hook.ModuleLog
import dev.hyperears.integration.ControlAppSpec
import dev.hyperears.integration.EarbudState
import dev.hyperears.settings.MoreSettingsTarget

/** Shared destination policy for module-owned cards, notifications and connection windows. */
internal class HeadsetSettingsNavigator(
    private val openSystemSettings: (String) -> Boolean,
    private val openVendorApp: (List<ControlAppSpec>) -> Boolean,
    private val openHyperEars: () -> Boolean,
) {
    constructor(context: Context) : this(
        openSystemSettings = { address -> BluetoothDeviceSettings.open(context, address) },
        openVendorApp = { candidates -> launchVendorApp(context, candidates) },
        openHyperEars = {
            launch(context, hyperEarsIntent(), ModuleContract.MODULE_PACKAGE)
        },
    )

    /** Callers supply the current preference and accepted state at the time of the click. */
    fun open(address: String, state: EarbudState?, target: MoreSettingsTarget): Boolean = when (target) {
        MoreSettingsTarget.SYSTEM_SETTINGS -> openSystemSettings(address)
        MoreSettingsTarget.VENDOR_APP -> {
            val candidates = vendorCandidates(address, state)
            (candidates.isNotEmpty() && openVendorApp(candidates)) || openSystemSettings(address)
        }
        MoreSettingsTarget.HYPEREARS -> openHyperEars() || openSystemSettings(address)
    }

    companion object {
        private const val TAG = "HeadsetSettings"

        private fun hyperEarsIntent(): Intent = Intent(Intent.ACTION_MAIN)
            .setClassName(ModuleContract.MODULE_PACKAGE, "dev.hyperears.MainActivity")
            .addCategory(Intent.CATEGORY_LAUNCHER)

        private fun vendorCandidates(address: String, state: EarbudState?): List<ControlAppSpec> {
            val current = state?.takeIf { it.address == address }
            return buildList {
                current?.lifecycle?.externalControlApp?.let(::add)
                current?.adapter?.controlApps?.let(::addAll)
            }.distinctBy(ControlAppSpec::packageName)
        }

        /** The notification uses the same preference, vendor ordering and system fallback as
         * More settings, but its immutable PendingIntent opens the destination directly. */
        fun notificationIntent(context: Context, address: String, state: EarbudState?,
            target: MoreSettingsTarget, identifier: String): PendingIntent? {
            val candidates = buildList {
                when (target) {
                    MoreSettingsTarget.SYSTEM_SETTINGS -> Unit
                    MoreSettingsTarget.VENDOR_APP -> vendorCandidates(address, state).forEach { app ->
                        context.packageManager.getLaunchIntentForPackage(app.packageName)?.let(::add)
                    }
                    MoreSettingsTarget.HYPEREARS -> add(hyperEarsIntent())
                }
                add(BluetoothDeviceSettings.detailsIntent(address))
                add(BluetoothDeviceSettings.listIntent())
            }
            val intent = candidates.firstOrNull { it.resolveActivity(context.packageManager) != null }
                ?: return null
            return PendingIntent.getActivity(context, 0, intent.setIdentifier(identifier)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        private fun launchVendorApp(context: Context, candidates: List<ControlAppSpec>): Boolean {
            val (app, intent) = candidates.firstNotNullOfOrNull { app ->
                context.packageManager.getLaunchIntentForPackage(app.packageName)?.let { app to it }
            } ?: return false
            return launch(context, intent, app.packageName)
        }

        private fun launch(context: Context, intent: Intent, destination: String): Boolean = runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }.onSuccess {
            ModuleLog.debug(TAG, "opened $destination")
        }.onFailure {
            ModuleLog.warn(TAG, "unable to open $destination", it)
        }.isSuccess
    }
}
