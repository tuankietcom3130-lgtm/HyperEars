// SPDX-License-Identifier: GPL-3.0-only
package dev.hyperears.presentation

import dev.hyperears.integration.BatterySource
import dev.hyperears.integration.ControlOwnership
import dev.hyperears.integration.EarbudState
import dev.hyperears.integration.NoiseMode

internal object RedmiFocusContract {
    const val ADDRESS = "address"
    const val TOKEN = "token"
    const val COMMAND = "command"
    const val ACTION = "io.github.tuankietcom3130.hyperbuds.action.FOCUS_CONTROL"
    const val MARKER = "io.github.tuankietcom3130.hyperbuds.focus_token"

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

}
