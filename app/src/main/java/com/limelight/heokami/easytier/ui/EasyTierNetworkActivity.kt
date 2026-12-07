package com.limelight.heokami.easytier.ui

import com.limelight.heokami.ui.PageUi
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import com.limelight.R
import com.limelight.heokami.easytier.EasyTierNative
import com.limelight.heokami.easytier.EasyTierNetwork
import com.limelight.heokami.easytier.EasyTierRuntime
import com.limelight.heokami.easytier.EasyTierStore
import com.limelight.heokami.easytier.EasyTierToml
import com.limelight.heokami.easytier.EasyTierValidation
import com.limelight.utils.AppToast
import com.limelight.utils.OverlayAlertDialog
import org.json.JSONObject

/**
 * One network: its live state and nodes, its settings, and the hosts bound to it. Edits stay a
 * draft until saved; leaving with changes asks first, and the draft survives rotation.
 */
class EasyTierNetworkActivity : Activity() {
    companion object {
        const val EXTRA_NETWORK_ID = "network_id"
        private const val STATE_DRAFT = "draft"
        private const val STATE_SAVED_ID = "saved_id"
    }

    private lateinit var ui: EasyTierUi
    private lateinit var page: PageUi.Page

    /** The saved network, or null while a new one is not saved yet. */
    private var saved: EasyTierNetwork? = null
    /** The network as the form shows it. */
    private lateinit var draft: EasyTierNetwork

    private lateinit var statusPanel: LinearLayout
    private lateinit var hostsPanel: LinearLayout
    private lateinit var displayName: EditText
    private lateinit var networkName: EditText
    private lateinit var networkSecret: EditText
    private lateinit var peers: EditText
    private lateinit var dhcp: Switch
    private lateinit var ipv4: EditText
    private lateinit var allowRelay: Switch
    private lateinit var latencyFirst: Switch
    private lateinit var relaySlowDirect: Switch
    private lateinit var relayOnly: Switch
    private lateinit var autoStart: Switch
    private lateinit var stopAfterStream: Switch

    private val refresh = Runnable { renderStatus(); renderHosts() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        EasyTierRuntime.init(this)
        ui = EasyTierUi(this)

        val id = savedInstanceState?.getString(STATE_SAVED_ID) ?: intent.getStringExtra(EXTRA_NETWORK_ID)
        saved = EasyTierStore.network(id)
        if (id != null && saved == null) {
            // Deleted meanwhile.
            finish()
            return
        }
        draft = savedInstanceState?.getString(STATE_DRAFT)
            ?.let { EasyTierNetwork.fromJson(JSONObject(it)) }
            ?: saved
            ?: EasyTierNetwork.create()

        build()
    }

    override fun onStart() {
        super.onStart()
        EasyTierStore.addListener(refresh)
        EasyTierRuntime.addListener(refresh)
        refresh.run()
    }

    override fun onStop() {
        EasyTierStore.removeListener(refresh)
        EasyTierRuntime.removeListener(refresh)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::displayName.isInitialized) outState.putString(STATE_DRAFT, readForm().toJson().toString())
        saved?.let { outState.putString(STATE_SAVED_ID, it.id) }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (readForm() == (saved ?: EasyTierNetwork.create().copy(id = draft.id))) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
            return
        }
        OverlayAlertDialog.builder(this)
            .setTitle(R.string.easytier_unsaved_title)
            .setMessage(R.string.easytier_unsaved_message)
            .setPositiveButton(R.string.easytier_unsaved_discard) { _, _ -> finish() }
            .setNegativeButton(R.string.easytier_unsaved_keep, null)
            .setCanceledOnTouchOutside(false)
            .show()
    }

    private fun build() {
        page = ui.page(
            if (saved == null) getString(R.string.easytier_new_network_title) else saved!!.title,
            getString(R.string.easytier_network_subtitle),
        )
        setContentView(page.root)
        val content = page.content

        // State and nodes (saved networks only).
        statusPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(statusPanel)

        ui.section(content, getString(R.string.easytier_section_network))
        val basics = ui.panel(content)
        networkName = ui.field(basics, getString(R.string.easytier_field_network_name), getString(R.string.easytier_hint_network_name), draft.networkName, firstInPanel = true)
        networkSecret = ui.field(basics, getString(R.string.easytier_field_network_secret), getString(R.string.easytier_hint_network_secret), draft.networkSecret,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val showSecret = ui.switchRow(basics, getString(R.string.easytier_show_secret), null, false)
        showSecret.setOnCheckedChangeListener { _, on ->
            val cursor = networkSecret.selectionEnd
            networkSecret.inputType = InputType.TYPE_CLASS_TEXT or
                if (on) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD
            networkSecret.setSelection(cursor.coerceIn(0, networkSecret.length()))
        }
        peers = ui.field(basics, getString(R.string.easytier_field_peers), getString(R.string.easytier_hint_peers),
            draft.peers.joinToString("\n"), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_URI,
            multiLine = true)
        ui.helper(basics, getString(R.string.easytier_helper_peers))
        displayName = ui.field(basics, getString(R.string.easytier_field_display_name), getString(R.string.easytier_hint_display_name), draft.displayName)

        ui.section(content, getString(R.string.easytier_section_address))
        val address = ui.panel(content)
        dhcp = ui.switchRow(address, getString(R.string.easytier_dhcp), getString(R.string.easytier_dhcp_summary), draft.dhcp, firstInPanel = true)
        ipv4 = ui.field(address, getString(R.string.easytier_field_ipv4), getString(R.string.easytier_hint_ipv4), draft.ipv4,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        fun syncIpv4() {
            ipv4.isEnabled = !dhcp.isChecked
            ipv4.alpha = if (dhcp.isChecked) 0.4f else 1f
        }
        dhcp.setOnCheckedChangeListener { _, _ -> syncIpv4() }
        syncIpv4()

        ui.section(content, getString(R.string.easytier_section_connection))
        val connection = ui.panel(content)
        allowRelay = ui.switchRow(connection, getString(R.string.easytier_allow_relay), getString(R.string.easytier_allow_relay_summary), draft.allowRelay, firstInPanel = true)
        latencyFirst = ui.switchRow(connection, getString(R.string.easytier_latency_first), getString(R.string.easytier_latency_first_summary), draft.latencyFirst)
        relaySlowDirect = ui.switchRow(connection, getString(R.string.easytier_relay_slow_direct), getString(R.string.easytier_relay_slow_direct_summary), draft.relaySlowDirect)
        (relaySlowDirect.parent as? View)?.setPadding(ui.dp(16), 0, 0, 0)
        relayOnly = ui.switchRow(connection, getString(R.string.easytier_relay_only), getString(R.string.easytier_relay_only_summary), draft.relayOnly)
        // Options that cannot apply stay as set but dimmed: relay only overrides the rest, the host
        // side needs latency first and a relay to fall back on.
        fun syncConnection() {
            fun usable(switch: Switch, on: Boolean) {
                switch.isEnabled = on
                // The row toggles the switch on a tap: a disabled row takes no taps.
                (switch.parent as? View)?.apply {
                    isEnabled = on
                    alpha = if (on) 1f else 0.4f
                }
            }
            usable(allowRelay, !relayOnly.isChecked)
            usable(latencyFirst, !relayOnly.isChecked)
            usable(relaySlowDirect, !relayOnly.isChecked && allowRelay.isChecked && latencyFirst.isChecked)
        }
        for (switch in listOf(allowRelay, latencyFirst, relayOnly)) {
            switch.setOnCheckedChangeListener { _, _ -> syncConnection() }
        }
        syncConnection()
        autoStart = ui.switchRow(connection, getString(R.string.easytier_auto_start), getString(R.string.easytier_auto_start_summary), draft.autoStart)
        stopAfterStream = ui.switchRow(connection, getString(R.string.easytier_stop_after_stream), getString(R.string.easytier_stop_after_stream_summary), draft.stopAfterStream)

        // Hosts bound to this network (saved networks only).
        hostsPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(hostsPanel)

        ui.button(content, getString(R.string.easytier_save), PageUi.ButtonStyle.PRIMARY, topMarginDp = 22) { save() }
        if (saved != null) {
            ui.button(content, getString(R.string.easytier_delete_network), PageUi.ButtonStyle.DANGER) { confirmDelete() }
        }
    }

    private fun renderStatus() {
        statusPanel.removeAllViews()
        val network = saved ?: return
        val state = EasyTierRuntime.state(network.id)

        ui.section(statusPanel, getString(R.string.easytier_section_status))
        val panel = ui.panel(statusPanel)
        val (dot, text) = ui.networkStatus(state)
        ui.statusLine(panel, dot, text)
        if (state?.onDemand == true) ui.helper(panel, getString(R.string.easytier_mode_on_demand_running), topMarginDp = 4)

        val nodes = state?.status?.peers.orEmpty()
        if (nodes.isNotEmpty()) {
            ui.divider(panel)
            panel.addView(ui.text(getString(R.string.easytier_nodes), 13f, ui.textLabel, bold = true))
            for (node in nodes) {
                val name = node.hostname.ifBlank { getString(R.string.easytier_node_unnamed) }
                val vsRelay = node.relayLatencyMs?.takeIf { node.direct && node.latencyMs != null }
                val routeAndLatency = when {
                    vsRelay != null -> listOf(getString(R.string.easytier_node_direct_vs_relay, node.latencyMs!!, vsRelay))
                    else -> listOfNotNull(
                        if (node.direct) getString(R.string.easytier_node_direct) else getString(R.string.easytier_node_relay, node.cost),
                        node.latencyMs?.let { getString(R.string.easytier_node_latency, it) },
                    )
                }
                val line = (listOf(node.ipv4 ?: getString(R.string.easytier_node_no_ip)) + routeAndLatency).joinToString(" · ")
                val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                row.addView(ui.text(name, 14f, ui.textPrimary))
                row.addView(ui.text(line, 12f, ui.textSecondary))
                if (node.directMuchSlower) row.addView(ui.text(getString(R.string.easytier_node_direct_slow_hint), 12f, ui.textSecondary))
                panel.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = ui.dp(10)
                })
            }
        }

        val running = state != null && state.phase != EasyTierRuntime.Phase.FAILED
        ui.button(panel, getString(if (running) R.string.easytier_stop else R.string.easytier_start),
            if (running) PageUi.ButtonStyle.SECONDARY else PageUi.ButtonStyle.PRIMARY, topMarginDp = 16) {
            if (running) EasyTierRuntime.stop(this, network.id) else EasyTierRuntime.start(this, network.id, onDemand = false)
        }
    }

    private fun renderHosts() {
        hostsPanel.removeAllViews()
        val network = saved ?: return
        ui.section(hostsPanel, getString(R.string.easytier_section_hosts))
        val panel = ui.panel(hostsPanel)
        val bindings = EasyTierStore.bindingsFor(network.id)
        if (bindings.isEmpty()) {
            panel.addView(ui.text(getString(R.string.easytier_no_hosts), 13f, ui.textSecondary))
        }
        for (binding in bindings) {
            val reachable = EasyTierRuntime.hostReachable(network.id, binding.virtualIp)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.pc_action_button_background)
                setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10))
                setOnClickListener {
                    startActivity(Intent(this@EasyTierNetworkActivity, EasyTierHostActivity::class.java)
                        .putExtra(EasyTierHostActivity.EXTRA_HOST_UUID, binding.hostUuid)
                        .putExtra(EasyTierHostActivity.EXTRA_HOST_NAME, binding.hostName))
                }
            }
            row.addView(ui.text(binding.hostName.ifBlank { binding.virtualIp }, 15f, ui.textPrimary))
            ui.statusLine(row, if (reachable) R.drawable.pc_status_dot_online else R.drawable.pc_status_dot_offline,
                getString(if (reachable) R.string.easytier_host_line_online else R.string.easytier_host_line_offline, binding.virtualIp, binding.httpPort),
                topMarginDp = 4)
            panel.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = ui.dp(8)
            })
        }
        ui.button(panel, getString(R.string.easytier_add_host_here), PageUi.ButtonStyle.SECONDARY, topMarginDp = 14) {
            startActivity(Intent(this, EasyTierHostActivity::class.java).putExtra(EasyTierHostActivity.EXTRA_NETWORK_ID, network.id))
        }
        ui.helper(panel, getString(R.string.easytier_bind_existing_hint))
    }

    private fun readForm(): EasyTierNetwork = draft.copy(
        displayName = displayName.text.toString().trim(),
        networkName = networkName.text.toString().trim(),
        networkSecret = networkSecret.text.toString(),
        peers = peers.text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() },
        dhcp = dhcp.isChecked,
        ipv4 = ipv4.text.toString().trim(),
        allowRelay = allowRelay.isChecked,
        latencyFirst = latencyFirst.isChecked,
        relaySlowDirect = relaySlowDirect.isChecked,
        relayOnly = relayOnly.isChecked,
        autoStart = autoStart.isChecked,
        stopAfterStream = stopAfterStream.isChecked,
    )

    private fun save() {
        val network = readForm()
        var firstError: View? = null
        fun fail(view: EditText, message: Int) {
            view.error = getString(message)
            if (firstError == null) firstError = view
        }
        if (network.networkName.isEmpty()) fail(networkName, R.string.easytier_error_network_name)
        if (network.peers.isEmpty()) fail(peers, R.string.easytier_error_no_peers)
        else if (network.peers.any { !EasyTierValidation.isPeerUri(it) }) fail(peers, R.string.easytier_error_peer_format)
        if (!network.dhcp && !EasyTierValidation.isIpv4WithPrefix(network.ipv4)) fail(ipv4, R.string.easytier_error_ipv4)
        firstError?.let {
            it.requestFocus()
            return
        }

        // Let the core check what it will run, when it is there.
        if (EasyTierNative.isAvailable) {
            val problem = try {
                EasyTierNative.checkConfig(EasyTierToml.build(network, EasyTierStore.bindingsFor(network.id), "moonlight-check"))
            } catch (e: Exception) {
                e.message
            }
            if (problem != null) {
                OverlayAlertDialog.builder(this)
                    .setTitle(R.string.easytier_error_config_title)
                    .setMessage(problem)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
                return
            }
        }

        val wasNew = saved == null
        EasyTierStore.saveNetwork(network)
        saved = network
        draft = network
        EasyTierRuntime.restartIfRunning(this, network.id)
        AppToast.makeText(this, getString(R.string.easytier_saved), AppToast.LENGTH_SHORT).show()
        if (wasNew) {
            // Now that it exists: show its state, its hosts and the delete button.
            build()
            refresh.run()
        } else {
            page.title.text = network.title
        }
    }

    private fun confirmDelete() {
        val network = saved ?: return
        val hosts = EasyTierStore.bindingsFor(network.id).size
        OverlayAlertDialog.builder(this)
            .setTitle(getString(R.string.easytier_delete_title, network.title))
            .setMessage(resources.getQuantityString(R.plurals.easytier_delete_message, hosts, hosts))
            .setPositiveButton(R.string.easytier_delete_network) { _, _ ->
                EasyTierRuntime.stop(this, network.id)
                EasyTierStore.deleteNetwork(network.id)
                finish()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setCanceledOnTouchOutside(false)
            .show()
    }
}
