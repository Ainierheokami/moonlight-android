package com.limelight.heokami.host

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.widget.LinearLayout
import com.limelight.R
import com.limelight.heokami.easytier.EasyTierHosts
import com.limelight.heokami.host.HostRoutes.Kind
import com.limelight.heokami.ui.PageUi
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.ComputerDetails.AddressTuple
import com.limelight.utils.AppExecutors
import java.net.HttpURLConnection
import java.net.URL

/**
 * One host's routes: every address it is known at, how long each takes to answer, and which one
 * its card uses. Picking a route pins it; "automatic" follows the address that answers.
 */
class HostRoutesActivity : Activity() {
    private lateinit var ui: PageUi
    private lateinit var page: PageUi.Page
    private lateinit var uuid: String
    private lateinit var routes: List<HostRoutes.Route>
    private var reachable: Set<AddressTuple> = emptySet()

    /** Latency per route in ms; -1 = no answer; absent = still measuring. */
    private val latency = HashMap<AddressTuple, Long>()
    private var measureGeneration = 0
    private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uuid = intent.getStringExtra(EXTRA_UUID) ?: run { finish(); return }
        val addresses = intent.getStringArrayExtra(EXTRA_ROUTES).orEmpty()
        val kinds = intent.getStringArrayExtra(EXTRA_KINDS).orEmpty()
        routes = addresses.indices.mapNotNull { i ->
            val address = HostRoutes.decode(addresses[i]) ?: return@mapNotNull null
            val kind = kinds.getOrNull(i)?.let { k -> Kind.values().firstOrNull { it.name == k } } ?: Kind.MANUAL
            HostRoutes.Route(address, kind)
        }
        reachable = intent.getStringArrayExtra(EXTRA_REACHABLE).orEmpty().mapNotNull { HostRoutes.decode(it) }.toSet()

        ui = PageUi(this)
        page = ui.page(intent.getStringExtra(EXTRA_NAME) ?: "", getString(R.string.host_routes_subtitle))
        setContentView(page.root)
        render()
        measure()
    }

    override fun onDestroy() {
        destroyed = true
        super.onDestroy()
    }

    private fun render() {
        val content = page.content
        content.removeAllViews()
        val pinned = HostRoutes.pinned(this, uuid)?.takeIf { p -> routes.any { it.address == p } }

        ui.section(content, getString(R.string.host_routes_section_auto))
        val auto = ui.panel(content, clickable = true)
        auto.addView(ui.text(getString(R.string.host_routes_auto_title) +
            if (pinned == null) "  ✓" else "", 15f, ui.textPrimary, bold = pinned == null))
        ui.helper(auto, getString(R.string.host_routes_auto_help), topMarginDp = 4)
        auto.setOnClickListener {
            HostRoutes.pin(this, uuid, null)
            setResult(RESULT_OK)
            render()
        }

        ui.section(content, getString(R.string.host_routes_section_routes))
        if (routes.isEmpty()) {
            ui.helper(ui.panel(content), getString(R.string.host_routes_none), topMarginDp = 0)
        }
        for (route in routes) {
            val panel = ui.panel(content, clickable = true)
            val selected = route.address == pinned
            panel.addView(ui.text(kindLabel(route) + if (selected) "  ✓" else "", 15f, ui.textPrimary, bold = selected))
            panel.addView(ui.text(display(route.address), 13f, ui.textSecondary))
            val ms = latency[route.address]
            val (dot, status) = when {
                ms == null -> R.drawable.pc_status_dot_warning to getString(R.string.host_routes_measuring)
                ms < 0 -> R.drawable.pc_status_dot_offline to getString(R.string.host_routes_no_answer)
                else -> R.drawable.pc_status_dot_online to getString(R.string.host_routes_latency_ms, ms)
            }
            ui.statusLine(panel, dot, status, topMarginDp = 8)
            panel.setOnClickListener {
                HostRoutes.pin(this, uuid, route.address)
                setResult(RESULT_OK)
                render()
            }
        }
        if (routes.isNotEmpty()) {
            ui.button(content, getString(R.string.host_routes_measure), PageUi.ButtonStyle.SECONDARY, topMarginDp = 4) { measure() }
        }
        ui.helper(content, getString(R.string.host_routes_help), topMarginDp = 12)
    }

    private fun kindLabel(route: HostRoutes.Route): String = when (route.kind) {
        Kind.LAN -> getString(R.string.host_routes_kind_lan)
        Kind.REMOTE -> getString(R.string.host_routes_kind_remote)
        Kind.IPV6 -> getString(R.string.host_routes_kind_ipv6)
        Kind.MANUAL -> getString(R.string.host_routes_kind_manual)
        Kind.EASYTIER -> EasyTierHosts.cardLabel(this, route.address) ?: "EasyTier"
    }

    private fun display(address: AddressTuple): String =
        (if (address.address.contains(':')) "[" + address.address + "]" else address.address) + ":" + address.port

    /** Times each route's /serverinfo answer (best of two), all routes at once. */
    private fun measure() {
        val generation = ++measureGeneration
        latency.clear()
        render()
        for (route in routes) {
            AppExecutors.execute {
                val ms = timeServerInfo(route.address)
                runOnUiThread {
                    if (destroyed || generation != measureGeneration) return@runOnUiThread
                    latency[route.address] = ms
                    render()
                }
            }
        }
    }

    companion object {
        const val EXTRA_UUID = "uuid"
        const val EXTRA_NAME = "name"
        const val EXTRA_ROUTES = "routes"
        const val EXTRA_KINDS = "kinds"
        const val EXTRA_REACHABLE = "reachable"
        private const val TIMEOUT_MS = 3000

        @JvmStatic
        fun intent(context: Context, details: ComputerDetails): Intent {
            val routes = HostRoutes.routes(details)
            return Intent(context, HostRoutesActivity::class.java)
                .putExtra(EXTRA_UUID, details.uuid)
                .putExtra(EXTRA_NAME, details.name)
                .putExtra(EXTRA_ROUTES, routes.map { HostRoutes.encode(it.address) }.toTypedArray())
                .putExtra(EXTRA_KINDS, routes.map { it.kind.name }.toTypedArray())
                .putExtra(EXTRA_REACHABLE, details.reachableAddresses.map { HostRoutes.encode(it) }.toTypedArray())
        }

        /** Milliseconds until the host's HTTP /serverinfo answers on [address], best of two; -1 if it does not. */
        @JvmStatic
        fun timeServerInfo(address: AddressTuple): Long {
            var best = -1L
            repeat(2) {
                val ms = timeOnce(address)
                if (ms >= 0 && (best < 0 || ms < best)) best = ms
            }
            return best
        }

        private fun timeOnce(address: AddressTuple): Long {
            val host = if (address.address.contains(':')) "[" + address.address + "]" else address.address
            val started = SystemClock.elapsedRealtime()
            var connection: HttpURLConnection? = null
            return try {
                connection = URL("http://$host:${address.port}/serverinfo").openConnection() as HttpURLConnection
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.useCaches = false
                // Any HTTP answer means the host is there (it may refuse without pairing).
                connection.responseCode
                SystemClock.elapsedRealtime() - started
            } catch (_: Exception) {
                -1L
            } finally {
                connection?.disconnect()
            }
        }
    }
}
