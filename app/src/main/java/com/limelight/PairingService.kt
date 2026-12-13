package com.limelight

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import com.limelight.binding.crypto.AndroidCryptoProvider
import com.limelight.computers.ComputerDatabaseManager
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.HostHttpResponseException
import com.limelight.nvstream.http.NvHTTP
import com.limelight.nvstream.http.PairingManager
import com.limelight.nvstream.http.PairingManager.PairState
import org.xmlpull.v1.XmlPullParserException
import java.io.FileNotFoundException
import java.io.IOException
import java.net.UnknownHostException
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * Pairs with a host in a foreground service, so the PIN can be entered on the host while this app
 * is in the background.
 *
 * One pairing at a time: a new one, or a cancel, aborts the one before at once (its PIN wait
 * included) and it reports nothing more, so it can neither block the next pairing nor fail it.
 * Nothing is retried: each pairing request is a PIN wait on the host, and the host refuses a
 * second one while the first is open.
 */
class PairingService : Service() {

    interface PairingCallback {
        fun onPairingSuccess(computer: ComputerDetails)
        fun onPairingFailed(computer: ComputerDetails, errorMessage: String)
        fun onPairingCancelled(computer: ComputerDetails)
    }

    inner class PairingBinder : Binder() {
        fun getService(): PairingService = this@PairingService
    }

    private val binder = PairingBinder()
    // A cancelled pairing may take a moment to unwind: never queue the next one behind it.
    private val executor = Executors.newCachedThreadPool { r -> Thread(r, "Pairing").apply { isDaemon = true } }
    private var currentTask: PairingTask? = null
    /** Withdrawing an abandoned request from the host: the next pairing waits for it to land first. */
    @Volatile private var withdrawal: Future<*>? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        super.onDestroy()
        synchronized(this) {
            currentTask?.cancel()
            currentTask = null
        }
        executor.shutdownNow()
    }

    fun startPairing(computer: ComputerDetails, address: String, port: Int, pin: String, callback: PairingCallback?) {
        Log.i(TAG, "Pairing with ${computer.name} ($address:$port)")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, createNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, createNotification())
        }
        val task = PairingTask(computer, address, port, pin, callback)
        synchronized(this) {
            currentTask?.let {
                Log.w(TAG, "A pairing is in progress, aborting it")
                it.cancel()
            }
            currentTask = task
        }
        executor.execute(task)
    }

    fun cancelPairing() {
        Log.i(TAG, "Pairing cancelled")
        synchronized(this) {
            currentTask?.cancel()
            currentTask = null
        }
        stopForegroundCompat()
        stopSelf()
    }

    private fun taskEnded(task: PairingTask) {
        synchronized(this) {
            if (currentTask !== task) return
            currentTask = null
        }
        stopForegroundCompat()
        stopSelf()
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.pairing_service_channel), NotificationManager.IMPORTANCE_LOW)
        channel.description = getString(R.string.pairing_service_channel_desc)
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun createNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this).setPriority(Notification.PRIORITY_LOW)
        }
        return builder.setContentTitle("Moonlight")
            .setContentText(getString(R.string.pairing_service_notification))
            .setSmallIcon(R.drawable.ic_computer)
            .setOngoing(true)
            .build()
    }

    private inner class PairingTask(
        private val computer: ComputerDetails,
        private val address: String,
        private val port: Int,
        private val pin: String,
        private val callback: PairingCallback?,
    ) : Runnable {
        @Volatile private var cancelled = false
        @Volatile private var http: NvHTTP? = null
        /** Between sending the pairing request and the end: the host may hold a PIN wait for us. */
        @Volatile private var pairingOnHost = false

        fun cancel() {
            cancelled = true
            http?.cancelRequests()
            if (pairingOnHost) {
                // The host does not notice the dropped connection and would refuse a new pairing
                // until its PIN wait times out (5 minutes).
                withdrawal = try {
                    executor.submit {
                        try {
                            NvHTTP(ComputerDetails.AddressTuple(address, port), computer.httpsPort, computer.uuid,
                                null, AndroidCryptoProvider(this@PairingService)).abandonPairing()
                            Log.i(TAG, "Withdrew the pairing request from ${computer.name}")
                        } catch (e: Exception) {
                            Log.w(TAG, "Cannot withdraw the pairing request from ${computer.name}: ${e.message}")
                        }
                    }
                } catch (e: RejectedExecutionException) {
                    null // the service is going away
                }
            }
        }

        override fun run() {
            val startedAt = SystemClock.elapsedRealtime()
            var pm: PairingManager? = null
            try {
                try {
                    withdrawal?.get(WITHDRAWAL_WAIT_MS, TimeUnit.MILLISECONDS)
                } catch (e: Exception) {
                    // Timed out or failed: pair anyway, the host answers if it still waits.
                }
                val conn = NvHTTP(ComputerDetails.AddressTuple(address, port), computer.httpsPort, computer.uuid,
                    computer.serverCert, AndroidCryptoProvider(this@PairingService))
                http = conn
                if (cancelled) return
                val serverInfo = serverInfoWithRetry(conn)
                if (conn.getPairState(serverInfo) == PairState.PAIRED) {
                    Log.i(TAG, "${computer.name} is paired already")
                    computer.pairState = PairState.PAIRED
                    report { onPairingSuccess(computer) }
                    return
                }
                pm = conn.pairingManager
                pairingOnHost = true
                val state = try {
                    pm.pair(serverInfo, pin)
                } finally {
                    pairingOnHost = false
                }
                Log.i(TAG, "Pairing with ${computer.name}: $state")
                when (state) {
                    PairState.PAIRED -> succeed(pm.pairedCert)
                    PairState.PIN_WRONG -> fail(getString(R.string.pairing_err_wrong_pin))
                    PairState.ALREADY_IN_PROGRESS -> fail(getString(R.string.pairing_err_already_pairing))
                    else -> fail(getString(if (computer.runningGameId != 0) R.string.pairing_err_in_game else R.string.pairing_err_failed))
                }
            } catch (e: Exception) {
                if (cancelled) return
                // The host saves the pairing before its last answers: when one of those got lost,
                // ask the host whether it knows us now, with its certificate once the PIN exchange
                // has proven it (an unverified one would let anyone answer "paired").
                val cert = pm?.verifiedCert
                if (cert != null && hostKnowsUs(cert)) {
                    Log.i(TAG, "The connection dropped at the end, but ${computer.name} reports us paired")
                    succeed(cert)
                    return
                }
                Log.w(TAG, "Pairing with ${computer.name} failed: $e")
                fail(messageFor(e, SystemClock.elapsedRealtime() - startedAt))
            } finally {
                taskEnded(this)
            }
        }

        /** serverinfo is a plain query: retry it over a flaky network (EasyTier just reconnecting). */
        private fun serverInfoWithRetry(conn: NvHTTP): String {
            var attempt = 0
            while (true) {
                try {
                    return conn.getServerInfo(true)
                } catch (e: IOException) {
                    if (e is HostHttpResponseException || e is FileNotFoundException || e is UnknownHostException) throw e
                    if (cancelled || ++attempt >= SERVER_INFO_ATTEMPTS) throw e
                    Log.w(TAG, "serverinfo failed (${e.message}), retrying")
                    Thread.sleep(1000)
                }
            }
        }

        private fun hostKnowsUs(cert: X509Certificate): Boolean = try {
            NvHTTP(ComputerDetails.AddressTuple(address, port), computer.httpsPort, computer.uuid, cert,
                AndroidCryptoProvider(this@PairingService)).getPairState() == PairState.PAIRED
        } catch (e: Exception) {
            Log.w(TAG, "Cannot check the pairing with ${computer.name}: ${e.message}")
            false
        }

        private fun succeed(cert: X509Certificate?) {
            computer.serverCert = cert
            computer.pairState = PairState.PAIRED
            try {
                val db = ComputerDatabaseManager(this@PairingService)
                try {
                    db.updateComputer(computer)
                } finally {
                    db.close()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Cannot save the host certificate: ${e.message}")
            }
            report { onPairingSuccess(computer) }
        }

        private fun fail(message: String) = report { onPairingFailed(computer, message) }

        /** Only the current pairing reports: an aborted one would fail the pairing that replaced it. */
        private inline fun report(block: PairingCallback.() -> Unit) {
            if (!cancelled) callback?.block()
        }

        private fun messageFor(e: Exception, elapsedMs: Long): String = when (e) {
            is UnknownHostException -> getString(R.string.pairing_err_unknown_host)
            is FileNotFoundException -> getString(R.string.pairing_err_server_not_found)
            is XmlPullParserException -> getString(R.string.pairing_err_server_response)
            is HostHttpResponseException -> when (e.errorCode) {
                408 -> getString(R.string.pairing_err_pin_timeout)
                409 -> getString(R.string.pairing_err_pending_exists)
                429 -> getString(R.string.pairing_err_rate_limited)
                403 -> getString(R.string.pairing_err_rejected)
                else -> getString(R.string.pairing_err_network, "${e.errorCode} ${e.errorMessage}")
            }
            // The host ends the PIN wait after 5 minutes; some hosts by dropping the connection.
            is IOException -> if (elapsedMs >= PIN_WAIT_TIMEOUT_MS) getString(R.string.pairing_err_pin_timeout)
                else getString(R.string.pairing_err_network, e.message)
            else -> getString(R.string.pairing_err_unknown, e.message)
        }
    }

    private companion object {
        const val TAG = "PairingService"
        const val CHANNEL_ID = "pairing_channel"
        const val NOTIFICATION_ID = 1
        const val SERVER_INFO_ATTEMPTS = 3
        const val WITHDRAWAL_WAIT_MS = 4_000L
        /** A little under the host's 5 minutes, which it counts from a moment later than we do. */
        const val PIN_WAIT_TIMEOUT_MS = 290_000L
    }
}
