// SPDX-License-Identifier: GPL-3.0-only
package dev.hyperears.presentation

import android.app.PendingIntent
import android.net.Uri
import androidx.core.net.toUri
import dev.hyperears.integration.BatterySource
import dev.hyperears.integration.ControlOwnership
import dev.hyperears.integration.EarbudState
import dev.hyperears.integration.NoiseMode

internal object RedmiFocusContract {
    const val AUTHORITY = "dev.hyperears.focus"
    val URI: Uri get() = "content://$AUTHORITY".toUri()
    const val PANEL = "panel"
    const val ADDRESS = "address"
    const val SESSION = "session"
    const val DISCONNECT = "disconnect"
    const val TOKEN = "token"
    const val COMMAND = "command"
    const val ACTION = "dev.hyperears.action.FOCUS_CONTROL"
    const val MARKER = "dev.hyperears.focus_token"

    fun eligible(state: EarbudState): Boolean = canPreviewNativeOwnedRedmi(state) &&
        state.privateChannelConnected && state.lifecycle.controlOwnership == ControlOwnership.MODULE

    fun hasLiveBattery(state: EarbudState): Boolean =
        state.adapter?.batterySource == BatterySource.PRIVATE_PROTOCOL &&
            state.battery.let { it.left.available || it.right.available || it.case.available }

    fun modes(state: EarbudState): List<NoiseMode> =
        listOf(NoiseMode.OFF, NoiseMode.ANC, NoiseMode.TRANSPARENCY)
            .filter { eligible(state) && state.adapter?.capabilities?.noiseControl == true &&
                it in state.adapter?.supportedNoiseModes.orEmpty() }

    fun nextMode(state: EarbudState): NoiseMode? {
        val supported = modes(state)
        val current = state.noiseMode ?: return null
        val index = supported.indexOf(current)
        return if (index >= 0 && supported.size > 1) supported[(index + 1) % supported.size] else null
    }

    fun validIdentity(address: String?, session: String?): Boolean =
        address != null && address.matches(Regex("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}")) &&
            session != null && runCatching { java.util.UUID.fromString(session) }.isSuccess

    fun panelId(address: String, session: String) = "focus-panel:$address:$session"
}
