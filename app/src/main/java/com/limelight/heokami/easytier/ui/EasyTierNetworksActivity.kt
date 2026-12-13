package com.limelight.heokami.easytier.ui

import com.limelight.heokami.ui.PageUi
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.preference.PreferenceManager
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import com.limelight.R
import com.limelight.heokami.easytier.EasyTierNative
import com.limelight.heokami.easytier.EasyTierRuntime
import com.limelight.heokami.easytier.EasyTierStore
import com.limelight.heokami.easytier.EasyTierStreamDiagnostics

/** Saved EasyTier networks: their state, a switch each, and the way to add one. */
class EasyTierNetworksActivity : Activity() {
    private lateinit var ui: EasyTierUi
    private lateinit var page: PageUi.Page
    private val refresh = Runnable { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        EasyTierRuntime.init(this)
        ui = EasyTierUi(this)
        page = ui.page(getString(R.string.easytier_title), getString(R.string.easytier_subtitle), getString(R.string.easytier_new_network),
            onAction = { openNetwork(null) })
        setContentView(page.root)
    }

    override fun onStart() {
        super.onStart()
        EasyTierStore.addListener(refresh)
        EasyTierRuntime.addListener(refresh)
        render()
    }

    override fun onStop() {
        EasyTierStore.removeListener(refresh)
        EasyTierRuntime.removeListener(refresh)
        super.onStop()
    }

    private fun render() {
        val content = page.content
        content.removeAllViews()

        if (!EasyTierNative.isAvailable) {
            val warning = ui.panel(content)
            ui.statusLine(warning, R.drawable.pc_status_dot_warning, getString(R.string.easytier_error_no_library))
        }

        val networks = EasyTierStore.networks().sortedBy { it.title.lowercase() }
        if (networks.isEmpty()) {
            val empty = ui.panel(content)
            empty.addView(ui.text(getString(R.string.easytier_empty_title), 17f, ui.textPrimary, bold = true))
            ui.helper(empty, getString(R.string.easytier_empty_text), topMarginDp = 6)
            ui.button(empty, getString(R.string.easytier_new_network), PageUi.ButtonStyle.PRIMARY, topMarginDp = 16) { openNetwork(null) }
        } else {
            ui.section(content, getString(R.string.easytier_section_networks))
            for (network in networks) {
                val state = EasyTierRuntime.state(network.id)
                val card = ui.panel(content, clickable = true)
                card.setOnClickListener { openNetwork(network.id) }

                val header = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                header.addView(ui.text(network.title, 17f, ui.textPrimary, bold = true).apply { maxLines = 1 },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                val toggle = ui.newSwitch(state != null && state.phase != EasyTierRuntime.Phase.FAILED)
                toggle.setOnCheckedChangeListener { _, on ->
                    if (on) {
                        askForNotificationsOnce()
                        EasyTierRuntime.start(this, network.id, onDemand = false)
                    } else {
                        EasyTierRuntime.stop(this, network.id)
                    }
                }
                header.addView(toggle)
                card.addView(header)

                val (dot, status) = ui.networkStatus(state)
                ui.statusLine(card, dot, status, topMarginDp = 8)

                val hosts = EasyTierStore.bindingsFor(network.id).size
                val details = buildList {
                    add(getString(R.string.easytier_network_id_line, network.networkName))
                    add(resources.getQuantityString(R.plurals.easytier_bound_hosts, hosts, hosts))
                    when {
                        network.autoStart -> add(getString(R.string.easytier_mode_auto_start))
                        state?.onDemand == true -> add(getString(R.string.easytier_mode_on_demand_running))
                        else -> add(getString(R.string.easytier_mode_on_demand))
                    }
                }
                ui.helper(card, details.joinToString(" · "), topMarginDp = 6)
            }
        }

        ui.section(content, getString(R.string.easytier_section_how))
        val how = ui.panel(content)
        how.addView(ui.text(getString(R.string.easytier_how_text), 13f, ui.textLabel))
        ui.button(how, getString(R.string.easytier_add_host), PageUi.ButtonStyle.SECONDARY, topMarginDp = 14) {
            startActivity(Intent(this, EasyTierHostActivity::class.java))
        }

        // Freezes recorded while streaming through EasyTier, to share for a diagnosis.
        val reports = EasyTierStreamDiagnostics.reportCount(this)
        ui.section(content, getString(R.string.easytier_section_diagnostics))
        val diag = ui.panel(content)
        ui.helper(diag, if (reports > 0) resources.getQuantityString(R.plurals.easytier_diag_count, reports, reports)
            else getString(R.string.easytier_diag_none))
        if (reports > 0) {
            ui.button(diag, getString(R.string.easytier_diag_share), PageUi.ButtonStyle.SECONDARY, topMarginDp = 12) {
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Moonlight EasyTier freeze reports")
                    .putExtra(Intent.EXTRA_TEXT, EasyTierStreamDiagnostics.reportsText(this).take(400_000))
                startActivity(Intent.createChooser(send, getString(R.string.easytier_diag_share)))
            }
            ui.button(diag, getString(R.string.easytier_diag_clear), PageUi.ButtonStyle.DANGER) {
                EasyTierStreamDiagnostics.clearReports(this)
                render()
            }
        }
    }

    private fun openNetwork(id: String?) {
        val intent = Intent(this, EasyTierNetworkActivity::class.java)
        if (id != null) intent.putExtra(EasyTierNetworkActivity.EXTRA_NETWORK_ID, id)
        startActivity(intent)
    }

    /** The running-networks notification needs permission on Android 13+; asked once. */
    private fun askForNotificationsOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        @Suppress("DEPRECATION")
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        if (prefs.getBoolean(KEY_NOTIFICATIONS_ASKED, false)) return
        prefs.edit().putBoolean(KEY_NOTIFICATIONS_ASKED, true).apply()
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0x5704)
    }

    companion object {
        private const val KEY_NOTIFICATIONS_ASKED = "easytier_notification_asked"
    }
}
