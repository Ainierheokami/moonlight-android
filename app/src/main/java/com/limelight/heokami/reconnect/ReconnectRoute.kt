package com.limelight.heokami.reconnect

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import com.limelight.LimeLog
import com.limelight.R
import com.limelight.computers.ComputerDatabaseManager
import com.limelight.heokami.easytier.EasyTierHosts
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.utils.AppExecutors

/**
 * Before a stream connects again (after the background, a dropped connection, a display switch):
 * finds where the host answers now.
 *
 * A stream starts on one of the host's addresses (LAN, a manual one, public, IPv6, EasyTier) and
 * used to reconnect only to that one. After the phone moved from Wi-Fi to mobile data the LAN
 * address is dead, and every retry failed while another address worked. So:
 *  1. the address in use answers: stay on it;
 *  2. when it does not within a moment, ask the host's other known addresses too, all at once, and
 *     take the best that answers: the one in use, then the host list's order (LAN, manual, public,
 *     IPv6, EasyTier);
 *  3. otherwise, when the host is bound to an EasyTier network, wait for it there (starting the
 *     network if needed): the one path that comes back by itself;
 *  4. otherwise go on with the address in use, and the connection fails or retries as before.
 */
object ReconnectRoute {
    /** Where to connect: the host's address, its HTTP port and its HTTPS port. */
    class Target(@JvmField val address: String, @JvmField val port: Int, @JvmField val httpsPort: Int) {
        fun same(other: Target) = address == other.address && port == other.port
    }

    fun interface Ready {
        fun onReady(target: Target)
    }

    /** A search under way; [cancel] it when the connection is no longer wanted now. */
    class Handle {
        @Volatile var cancelled = false
            private set

        fun cancel() {
            cancelled = true
        }
    }

    /** Sunshine's HTTPS port is its HTTP port minus 5, whatever address it is reached on. */
    private const val HTTPS_OFFSET = -5

    /** Once some address answered, how long a better one (earlier in the list) may still take. */
    private const val BETTER_ADDRESS_GRACE_MS = 800L

    /** How long the address in use is asked alone before the others are asked too. */
    private const val HEAD_START_MS = 400L

    /**
     * Searches off the main thread, then runs [ready] on the main thread, unless [Handle.cancel]
     * was called or [activity] is finishing. [status] hears about any wait worth showing.
     */
    @JvmStatic
    fun find(activity: Activity, hostUuid: String?, current: Target, status: EasyTierHosts.StatusSink, ready: Ready): Handle {
        val handle = Handle()
        AppExecutors.execute {
            val target = try {
                choose(activity, hostUuid, current, status) { handle.cancelled || activity.isFinishing }
            } catch (e: Exception) {
                LimeLog.warning("Reconnect: address check failed: $e")
                current
            }
            activity.runOnUiThread {
                if (!handle.cancelled && !activity.isFinishing) ready.onReady(target)
            }
        }
        return handle
    }

    private fun choose(context: Context, hostUuid: String?, current: Target, status: EasyTierHosts.StatusSink, cancelled: () -> Boolean): Target {
        val started = SystemClock.elapsedRealtime()
        val currentIsEasyTier = EasyTierHosts.isEasyTierAddress(current.address)
        val inUse = ComputerDetails.AddressTuple(current.address, current.port)
        val race = AddressRace<ComputerDetails.AddressTuple>(HEAD_START_MS, BETTER_ADDRESS_GRACE_MS, HostProbe.TIMEOUT_MS + 500L) {
            if (EasyTierHosts.isEasyTierAddress(it.address)) EasyTierHosts.answersNow(it.address, hostUuid)
            else HostProbe.answers(it.address, it.port, hostUuid)
        }
        val found = race.run(inUse, cancelled, onSlow = {
            LimeLog.info("Reconnect: no answer from ${current.address} yet, trying the host's other addresses too")
            status.show(context.getString(R.string.reconnect_finding_address))
        }) { otherAddresses(context, hostUuid, current) }
        if (found === inUse) return current
        if (found != null) {
            LimeLog.info("Reconnect: ${found.address} answers (${SystemClock.elapsedRealtime() - started}ms), switching from ${current.address}")
            return target(found, current)
        }
        if (cancelled()) return current

        val easyTier = EasyTierHosts.bindingAddress(hostUuid)
        if (easyTier != null) {
            if (EasyTierHosts.waitUntilAnswers(context, easyTier.address, hostUuid, status, cancelled)) {
                if (!currentIsEasyTier) LimeLog.info("Reconnect: switching from ${current.address} to EasyTier")
                return target(easyTier, current)
            }
            // Started here for nothing: do not leave it running.
            if (easyTier.address != current.address) EasyTierHosts.releaseIfUnused(context, easyTier.address)
        }
        LimeLog.info("Reconnect: no address of the host answers, trying ${current.address} anyway")
        return current
    }

    private fun target(address: ComputerDetails.AddressTuple, current: Target): Target {
        val target = Target(address.address, address.port, if (address.port == current.port) current.httpsPort else address.port + HTTPS_OFFSET)
        return if (target.same(current)) current else target
    }

    /** The host's other known addresses, best first, as the host list orders them. */
    private fun otherAddresses(context: Context, hostUuid: String?, current: Target): List<ComputerDetails.AddressTuple> {
        if (hostUuid.isNullOrBlank()) return emptyList()
        val details = try {
            val db = ComputerDatabaseManager(context)
            try {
                db.getComputerByUUID(hostUuid)
            } finally {
                db.close()
            }
        } catch (e: Exception) {
            LimeLog.warning("Reconnect: cannot read the host's addresses: $e")
            null
        }
        val result = LinkedHashSet<ComputerDetails.AddressTuple>()
        details?.localAddress?.let(result::add)
        details?.manualAddress?.let(result::add)
        details?.manualAddresses?.forEach { result.add(it) }
        details?.remoteAddress?.let(result::add)
        details?.ipv6Address?.let(result::add)
        // EasyTier only while its network runs; a stopped one is step 3's business.
        EasyTierHosts.pollAddress(hostUuid)?.let(result::add)
        return result.filter { !(it.address == current.address && it.port == current.port) }
    }
}
