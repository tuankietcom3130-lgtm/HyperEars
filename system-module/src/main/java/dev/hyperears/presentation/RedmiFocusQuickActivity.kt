// SPDX-License-Identifier: GPL-3.0-only
package dev.hyperears.presentation

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import dev.hyperears.HyperEarsApplication
import dev.hyperears.R
import dev.hyperears.bridge.BroadcastIdentity
import dev.hyperears.bridge.ModuleContract
import dev.hyperears.bridge.NativePresentationContract
import dev.hyperears.bridge.HeadsetSettingsNavigator
import dev.hyperears.integration.EarbudState
import dev.hyperears.integration.StandardControlRequest
import dev.hyperears.ui.dashboard.displayName

/** A fresh authoritative snapshot of exactly the tapped physical session. No extra BT channel. */
class RedmiFocusQuickActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var targetAddress = ""
    private var targetSession = ""
    private var state: EarbudState? = null
    private var revision = -1L
    private var registered = false
    private var disconnect: PendingIntent? = null
    private lateinit var content: LinearLayout
    private val poll = object : Runnable {
        override fun run() {
            if (state?.let(RedmiFocusContract::eligible) == true) control(StandardControlRequest.Refresh)
            BroadcastIdentity.send(this@RedmiFocusQuickActivity, ModuleContract.requestState(ModuleContract.MODULE_PACKAGE))
            handler.postDelayed(this, 6_000L)
        }
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!BroadcastIdentity.accepts(context, sentFromPackage, sentFromUid, ModuleContract.BLUETOOTH_PACKAGE)) return
            val next = with(ModuleContract) { intent.readState() } ?: return
            if (!next.address.equals(targetAddress, ignoreCase = true)) return
            val token = with(ModuleContract) { intent.readSessionToken() }
            if (token != targetSession) { finish(); return }
            if (next.revision < revision) return
            val producer = NativePresentationContract.producer(intent)
            if (producer?.isBinderAlive != true || !RedmiFocusContract.eligible(next)) { finish(); return }
            revision = next.revision
            state = next
            render()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        setTheme(if (night) android.R.style.Theme_Material_Dialog_NoActionBar else android.R.style.Theme_Material_Light_Dialog_NoActionBar)
        super.onCreate(savedInstanceState)
        val a = intent.getStringExtra(RedmiFocusContract.ADDRESS)
        val s = intent.getStringExtra(RedmiFocusContract.SESSION)
        if (!RedmiFocusContract.validIdentity(a, s) || intent.identifier != RedmiFocusContract.panelId(a!!, s!!)) {
            finish(); return
        }
        targetAddress = requireNotNull(a)
        targetSession = requireNotNull(s)
        disconnect = intent.getParcelableExtra(RedmiFocusContract.DISCONNECT, PendingIntent::class.java)
            ?.takeIf { it.creatorPackage == ModuleContract.NATIVE_HEADSET_PACKAGE && it.isImmutable }
        val pad = (resources.displayMetrics.density * 20).toInt()
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        setContentView(content)
        window.setGravity(Gravity.BOTTOM)
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        render()
    }

    override fun onStart() {
        super.onStart()
        if (targetAddress.isBlank()) return
        registerReceiver(receiver, IntentFilter(ModuleContract.ACTION_STATE_CHANGED), Context.RECEIVER_EXPORTED)
        registered = true
        handler.post(poll)
    }

    override fun onStop() {
        handler.removeCallbacks(poll)
        if (registered) { unregisterReceiver(receiver); registered = false }
        super.onStop()
    }

    private fun control(request: StandardControlRequest) {
        val selected = state ?: return
        if (!RedmiFocusContract.eligible(selected) || (application as HyperEarsApplication).settings.value.modulePaused ||
            !(application as HyperEarsApplication).settings.value.headsetDetailNotification) return
        if (request is StandardControlRequest.SetNoiseMode && request.mode !in RedmiFocusContract.modes(selected)) return
        BroadcastIdentity.send(this, ModuleContract.control(request, targetAddress, targetSession)
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND))
    }

    private fun render() {
        content.removeAllViews()
        fun label(text: CharSequence, size: Float = 16f) {
            content.addView(TextView(this).apply { this.text = text; textSize = size; gravity = Gravity.CENTER })
        }
        fun button(text: CharSequence, enabled: Boolean = true, action: () -> Unit) {
            content.addView(Button(this).apply { this.text = text; isEnabled = enabled; setOnClickListener { action() } })
        }
        val selected = state
        label(selected?.deviceName ?: "REDMI Buds 8 Lite", 22f)
        if (selected == null) {
            label(getString(R.string.no_connected_headsets))
            return
        }
        val battery = selected.batteryForDisplay
        fun percent(n: Int?, charging: Boolean) = n?.let { "$it%" + if (charging) " ⚡" else "" } ?: "–"
        label("${getString(R.string.left_earbud)}  ${percent(battery.left.percent, battery.left.charging)}")
        label("${getString(R.string.right_earbud)}  ${percent(battery.right.percent, battery.right.charging)}")
        label("${getString(R.string.charging_case)}  ${percent(battery.case.percent, battery.case.charging)}")
        val controlsEnabled = !(application as HyperEarsApplication).settings.value.modulePaused &&
            (application as HyperEarsApplication).settings.value.headsetDetailNotification
        label(getString(R.string.mode))
        RedmiFocusContract.modes(selected).forEach { mode ->
            val current = mode == selected.noiseMode
            button((if (current) "✓ " else "") + mode.displayName(), !current && controlsEnabled) {
                control(StandardControlRequest.SetNoiseMode(mode))
            }
        }
        button(getString(R.string.refresh), controlsEnabled) { control(StandardControlRequest.Refresh) }
        button(getString(R.string.settings)) {
            HeadsetSettingsNavigator(this).open(targetAddress, selected,
                (application as HyperEarsApplication).settings.value.moreSettingsTarget)
            finish()
        }
        button(getString(R.string.focus_disconnect), disconnect != null && controlsEnabled) {
            runCatching { disconnect?.send() }
            finish()
        }
    }
}
