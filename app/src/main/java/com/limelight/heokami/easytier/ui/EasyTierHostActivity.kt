package com.limelight.heokami.easytier.ui

import com.limelight.heokami.ui.PageUi
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import com.limelight.LimeLog
import com.limelight.R
import com.limelight.computers.ComputerManagerService
import com.limelight.heokami.easytier.EasyTierHostBinding
import com.limelight.heokami.easytier.EasyTierRuntime
import com.limelight.heokami.easytier.EasyTierStore
import com.limelight.heokami.easytier.EasyTierValidation
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.utils.AppExecutors
import com.limelight.utils.AppToast
import com.limelight.utils.OverlayAlertDialog
import com.limelight.utils.SpinnerDialog
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Which EasyTier network a host is reached through, and its virtual IP there. Opened for a host
 * from the host list ([EXTRA_HOST_UUID]), or without one to add a host that is only reachable
 * through a network.
 */
class EasyTierHostActivity : Activity() {
    companion object {
        const val EXTRA_HOST_UUID = "host_uuid"
        const val EXTRA_HOST_NAME = "host_name"
        /** The host's base HTTP port as Moonlight knows it. */
        const val EXTRA_HTTP_PORT = "http_port"
        /** Preselects a network. */
        const val EXTRA_NETWORK_ID = "network_id"

        private const val STATE_NETWORK = "network"
        private const val STATE_IP = "ip"
        private const val STATE_PORT = "port"
        private const val HOST_WAIT_MS = 30_000L
    }

    private lateinit var ui: EasyTierUi
    private lateinit var page: PageUi.Page

    private var hostUuid: String? = null
    private var hostName: String? = null
    private var existing: EasyTierHostBinding? = null

    private var selectedNetworkId: String? = null
    private lateinit var networksPanel: LinearLayout
    private lateinit var nodesPanel: LinearLayout
    private lateinit var virtualIp: EditText
    private lateinit var httpPort: EditText

    private var managerBinder: ComputerManagerService.ComputerManagerBinder? = null
    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as ComputerManagerService.ComputerManagerBinder
            AppExecutors.execute {
                binder.waitForReady()
                managerBinder = binder
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            managerBinder = null
        }
    }

    private val refresh = Runnable { renderNetworks(); renderNodes() }

    private val isNewHost: Boolean get() = hostUuid == null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        EasyTierRuntime.init(this)
        ui = EasyTierUi(this)

        hostUuid = intent.getStringExtra(EXTRA_HOST_UUID)
        existing = EasyTierStore.bindingForHost(hostUuid)
        hostName = intent.getStringExtra(EXTRA_HOST_NAME) ?: existing?.hostName

        selectedNetworkId = savedInstanceState?.getString(STATE_NETWORK)
            ?: existing?.networkId
            ?: intent.getStringExtra(EXTRA_NETWORK_ID)
            ?: EasyTierStore.networks().singleOrNull()?.id
        val ip = savedInstanceState?.getString(STATE_IP) ?: existing?.virtualIp ?: ""
        val port = savedInstanceState?.getString(STATE_PORT)
            ?: (existing?.httpPort ?: intent.getIntExtra(EXTRA_HTTP_PORT, EasyTierHostBinding.DEFAULT_HTTP_PORT)
                .takeIf { EasyTierValidation.isPort(it) } ?: EasyTierHostBinding.DEFAULT_HTTP_PORT).toString()

        if (isNewHost) {
            bindService(Intent(this, ComputerManagerService::class.java), serviceConnection, Context.BIND_AUTO_CREATE)
        }
        build(ip, port)
    }

    override fun onDestroy() {
        if (isNewHost) {
            try {
                unbindService(serviceConnection)
            } catch (e: IllegalArgumentException) {
                // Never bound.
            }
        }
        super.onDestroy()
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
        outState.putString(STATE_NETWORK, selectedNetworkId)
        if (::virtualIp.isInitialized) {
            outState.putString(STATE_IP, virtualIp.text.toString())
            outState.putString(STATE_PORT, httpPort.text.toString())
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val ip = virtualIp.text.toString().trim()
        val changed = if (existing != null) {
            ip != existing!!.virtualIp || selectedNetworkId != existing!!.networkId ||
                httpPort.text.toString().trim() != existing!!.httpPort.toString()
        } else {
            ip.isNotEmpty()
        }
        if (!changed) {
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

    private fun build(ip: String, port: String) {
        page = if (isNewHost) {
            ui.page(getString(R.string.easytier_add_host_title), getString(R.string.easytier_add_host_subtitle))
        } else {
            ui.page(getString(R.string.easytier_host_title), hostName ?: "")
        }
        setContentView(page.root)
        val content = page.content

        val intro = ui.panel(content)
        intro.addView(ui.text(getString(if (isNewHost) R.string.easytier_add_host_intro else R.string.easytier_host_intro), 13f, ui.textLabel))

        ui.section(content, getString(R.string.easytier_section_choose_network))
        networksPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(networksPanel)

        ui.section(content, getString(R.string.easytier_section_host_address))
        val address = ui.panel(content)
        virtualIp = ui.field(address, getString(R.string.easytier_field_host_ip), getString(R.string.easytier_hint_host_ip), ip,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, firstInPanel = true)
        ui.helper(address, getString(R.string.easytier_helper_host_ip))
        nodesPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        address.addView(nodesPanel)
        httpPort = ui.field(address, getString(R.string.easytier_field_http_port), EasyTierHostBinding.DEFAULT_HTTP_PORT.toString(), port,
            InputType.TYPE_CLASS_NUMBER)
        ui.helper(address, getString(R.string.easytier_helper_http_port))

        ui.button(content, getString(if (isNewHost) R.string.easytier_add_host_button else R.string.easytier_save),
            PageUi.ButtonStyle.PRIMARY, topMarginDp = 22) { save() }
        if (existing != null) {
            ui.button(content, getString(R.string.easytier_unbind), PageUi.ButtonStyle.DANGER) { confirmUnbind() }
        }
    }

    private fun renderNetworks() {
        networksPanel.removeAllViews()
        val networks = EasyTierStore.networks().sortedBy { it.title.lowercase() }
        if (networks.isEmpty()) {
            val empty = ui.panel(networksPanel)
            empty.addView(ui.text(getString(R.string.easytier_no_networks), 13f, ui.textSecondary))
            ui.button(empty, getString(R.string.easytier_new_network), PageUi.ButtonStyle.SECONDARY, topMarginDp = 12) {
                startActivity(Intent(this, EasyTierNetworkActivity::class.java))
            }
            return
        }
        if (networks.none { it.id == selectedNetworkId }) selectedNetworkId = null
        for (network in networks) {
            val selected = network.id == selectedNetworkId
            val card = ui.panel(networksPanel, clickable = true)
            card.setOnClickListener {
                selectedNetworkId = network.id
                refresh.run()
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(ui.text(network.title, 16f, ui.textPrimary, bold = selected))
            val (dot, status) = ui.networkStatus(EasyTierRuntime.state(network.id))
            ui.statusLine(texts, dot, status, topMarginDp = 4)
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val mark = ImageView(this).apply {
                setImageResource(android.R.drawable.checkbox_on_background)
                alpha = if (selected) 1f else 0f
            }
            row.addView(mark, LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)))
            card.addView(row)
            card.alpha = if (selected || selectedNetworkId == null) 1f else 0.6f
        }
    }

    /** The selected network's nodes, to pick the host's IP from. */
    private fun renderNodes() {
        nodesPanel.removeAllViews()
        val networkId = selectedNetworkId ?: return
        val state = EasyTierRuntime.state(networkId)
        if (state == null || state.phase == EasyTierRuntime.Phase.FAILED) {
            ui.helper(nodesPanel, getString(R.string.easytier_nodes_need_running), topMarginDp = 12)
            ui.button(nodesPanel, getString(R.string.easytier_start_to_list), PageUi.ButtonStyle.SECONDARY, topMarginDp = 8) {
                EasyTierRuntime.start(this, networkId, onDemand = false)
            }
            return
        }
        val nodes = state.status?.peers.orEmpty().filter { it.ipv4 != null }
        if (nodes.isEmpty()) {
            ui.helper(nodesPanel, getString(R.string.easytier_nodes_waiting), topMarginDp = 12)
            return
        }
        ui.helper(nodesPanel, getString(R.string.easytier_nodes_pick), topMarginDp = 12)
        for (node in nodes) {
            val ip = node.ipv4 ?: continue
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.pc_action_button_background)
                setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10))
                setOnClickListener {
                    virtualIp.setText(ip)
                    virtualIp.setSelection(ip.length)
                    virtualIp.error = null
                }
            }
            row.addView(ui.text(node.hostname.ifBlank { getString(R.string.easytier_node_unnamed) }, 14f, ui.textPrimary))
            val route = if (node.direct) getString(R.string.easytier_node_direct) else getString(R.string.easytier_node_relay, node.cost)
            row.addView(ui.text("$ip · $route", 12f, ui.textSecondary))
            nodesPanel.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = ui.dp(8)
            })
        }
    }

    private fun save() {
        val networkId = selectedNetworkId
        if (networkId == null) {
            AppToast.makeText(this, getString(R.string.easytier_error_choose_network), AppToast.LENGTH_SHORT).show()
            return
        }
        val ip = virtualIp.text.toString().trim()
        if (!EasyTierValidation.isIpv4(ip)) {
            virtualIp.error = getString(R.string.easytier_error_host_ip)
            virtualIp.requestFocus()
            return
        }
        val port = httpPort.text.toString().trim().toIntOrNull()
        if (port == null || !EasyTierValidation.isPort(port) || !EasyTierValidation.isPort(port - 5) || !EasyTierValidation.isPort(port + 21)) {
            httpPort.error = getString(R.string.easytier_error_port)
            httpPort.requestFocus()
            return
        }
        val loopback = EasyTierStore.loopbackFor(hostUuid) ?: run {
            AppToast.makeText(this, getString(R.string.easytier_error_too_many_hosts), AppToast.LENGTH_LONG).show()
            return
        }

        if (isNewHost) {
            addNewHost(networkId, ip, port, loopback)
            return
        }

        val previousNetwork = existing?.networkId
        val binding = EasyTierHostBinding(hostUuid!!, hostName.orEmpty(), networkId, ip, loopback, port)
        EasyTierStore.saveBinding(binding)
        // The forwards are part of the instance config.
        EasyTierRuntime.restartIfRunning(this, networkId)
        if (previousNetwork != null && previousNetwork != networkId) EasyTierRuntime.restartIfRunning(this, previousNetwork)
        AppToast.makeText(this, getString(R.string.easytier_host_saved), AppToast.LENGTH_SHORT).show()
        finish()
    }

    /**
     * A host only reachable through the network: bind it under a placeholder id, start the
     * network, wait for the host, then add it to Moonlight at its loopback address and keep the
     * binding under the host's real id.
     */
    private fun addNewHost(networkId: String, ip: String, port: Int, loopback: String) {
        val network = EasyTierStore.network(networkId) ?: return
        val placeholder = "pending-" + java.util.UUID.randomUUID()
        EasyTierStore.saveBinding(EasyTierHostBinding(placeholder, ip, networkId, ip, loopback, port))
        if (EasyTierRuntime.state(networkId) == null) {
            EasyTierRuntime.start(this, networkId, onDemand = false)
        } else {
            EasyTierRuntime.restartIfRunning(this, networkId)
        }

        val cancelled = AtomicBoolean(false)
        lateinit var spinner: SpinnerDialog
        spinner = SpinnerDialog.displayDialog(this, getString(R.string.easytier_add_host_title),
            getString(R.string.easytier_connecting_host, ip), false, Runnable {
                cancelled.set(true)
                spinner.dismiss()
                EasyTierStore.deleteBinding(placeholder)
                EasyTierRuntime.restartIfRunning(this, networkId)
            })

        AppExecutors.execute {
            var error: String? = null
            var added: ComputerDetails? = null
            val deadline = System.currentTimeMillis() + HOST_WAIT_MS
            while (!cancelled.get() && !EasyTierRuntime.hostReachable(networkId, ip)) {
                val state = EasyTierRuntime.state(networkId)
                if (state?.phase == EasyTierRuntime.Phase.FAILED) {
                    error = getString(R.string.easytier_error_start_failed, state.error ?: "")
                    break
                }
                if (System.currentTimeMillis() > deadline) {
                    error = getString(R.string.easytier_error_host_not_found, ip, network.title)
                    break
                }
                Thread.sleep(300)
            }
            if (error == null && !cancelled.get()) {
                spinner.setMessage(getString(R.string.easytier_connecting_moonlight))
                error = try {
                    val binder = managerBinder ?: throw IllegalStateException(getString(R.string.error_manager_not_running))
                    // A moment for the restarted instance to open its forwards.
                    Thread.sleep(1500)
                    val details = ComputerDetails()
                    details.manualAddresses.add(ComputerDetails.AddressTuple(loopback, port))
                    if (binder.addComputerBlocking(details) && details.uuid != null) {
                        added = details
                        // The binding supplies this address from now on; drop it as a manual one.
                        // Change Moonlight's own copy, which also holds the host's other addresses
                        // when it was known before: saving `details` would overwrite them.
                        val merged = binder.getComputer(details.uuid)
                        if (merged != null && merged.manualAddresses.remove(ComputerDetails.AddressTuple(loopback, port))) {
                            binder.updateComputer(merged)
                        }
                        null
                    } else {
                        getString(R.string.easytier_error_host_no_moonlight, ip, port)
                    }
                } catch (e: Exception) {
                    LimeLog.warning("EasyTier: adding $ip failed: $e")
                    e.message ?: e.toString()
                }
            }

            runOnUiThread {
                if (cancelled.get() || isFinishing) return@runOnUiThread
                spinner.dismiss()
                EasyTierStore.deleteBinding(placeholder)
                val details = added
                if (details == null) {
                    EasyTierRuntime.restartIfRunning(this, networkId)
                    OverlayAlertDialog.builder(this)
                        .setTitle(R.string.easytier_add_host_failed)
                        .setMessage(error ?: "")
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                    return@runOnUiThread
                }
                // Same loopback and forwards: no restart needed.
                EasyTierStore.saveBinding(EasyTierHostBinding(details.uuid, details.name ?: ip, networkId, ip, loopback, port))
                AppToast.makeText(this, getString(R.string.easytier_host_added, details.name ?: ip), AppToast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun confirmUnbind() {
        val binding = existing ?: return
        OverlayAlertDialog.builder(this)
            .setTitle(R.string.easytier_unbind)
            .setMessage(getString(R.string.easytier_unbind_message, hostName ?: binding.hostName))
            .setPositiveButton(R.string.easytier_unbind) { _, _ ->
                EasyTierStore.deleteBinding(binding.hostUuid)
                EasyTierRuntime.restartIfRunning(this, binding.networkId)
                finish()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setCanceledOnTouchOutside(false)
            .show()
    }
}
