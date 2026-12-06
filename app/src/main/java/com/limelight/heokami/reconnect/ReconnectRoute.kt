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
import java.util.concurrent.atomic.AtomicReferenceArray

/**
 * Before a stream connects again (after the background, a dropped connection, a display switch):
 * finds where the host answers now.
 *
 * A stream starts on one of the host's addresses (LAN, a manual one, public, IPv6, EasyTier) and
 * used to reconnect only to that one. After the phone moved from Wi-Fi to mobile data the LAN
 * address is dead, and every retry failed while another address worked. So:
 *  1. the address in use answers: stay on it;
 *  2. otherwise ask all of the host's known addresses at once and take the first that answers, in
 *     the host list's order (LAN, manual, public, IPv6, EasyTier);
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
    private const val BETTER_ADDRESS_GRACE_MS = 1_500L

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
        val currentAnswers = if (currentIsEasyTier) {
            EasyTierHosts.answersNow(current.address, hostUuid)
        } else {
            HostProbe.answers(current.address, current.port, hostUuid)
        }
        if (currentAnswers || cancelled()) return current

        LimeLog.info("Reconnect: ${current.address} does not answer, trying the host's other addresses")
        status.show(context.getString(R.string.reconnect_finding_address))
        val found = firstAnswering(otherAddresses(context, hostUuid, current), hostUuid, cancelled)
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

    /**
     * Asks every address at once; the first in [addresses]' order that answers wins, without
     * waiting for slower ones behind it. Null when none does.
     */
    private fun firstAnswering(addresses: List<ComputerDetails.AddressTuple>, hostUuid: String?, cancelled: () -> Boolean): ComputerDetails.AddressTuple? {
        if (addresses.isEmpty()) return null
        // null: not known yet.
        val results = AtomicReferenceArray<Boolean?>(addresses.size)
        addresses.forEachIndexed { i, address ->
            Thread({
                results.set(i, try {
                    if (EasyTierHosts.isEasyTierAddress(address.address)) {
                        EasyTierHosts.answersNow(address.address, hostUuid)
                    } else {
                        HostProbe.answers(address.address, address.port, hostUuid)
                    }
                } catch (e: Exception) {
                    false
                })
            }, "Reconnect probe ${address.address}").apply { isDaemon = true }.start()
        }
        val deadline = SystemClock.elapsedRealtime() + HostProbe.TIMEOUT_MS * 2 + 500
        var firstAnswerAt = -1L
        while (!cancelled() && SystemClock.elapsedRealtime() < deadline) {
            for (i in addresses.indices) {
                val answer = results.get(i) ?: break
                if (answer) return addresses[i]
                if (i == addresses.lastIndex) return null
            }
            // A later address answered while a better one is still pending (a dead LAN address
            // takes the whole timeout): give the better ones a moment, not the full timeout.
            if (firstAnswerAt < 0 && (0 until addresses.size).any { results.get(it) == true }) {
                firstAnswerAt = SystemClock.elapsedRealtime()
            }
            if (firstAnswerAt >= 0 && SystemClock.elapsedRealtime() - firstAnswerAt >= BETTER_ADDRESS_GRACE_MS) break
            Thread.sleep(50)
        }
        // The best one that did answer.
        for (i in addresses.indices) if (results.get(i) == true) return addresses[i]
        return null
    }
}
