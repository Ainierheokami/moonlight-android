package com.limelight.heokami.reconnect

import android.os.SystemClock
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/** Asks a host's web server whether it is there: the cheapest proof an address works right now. */
object HostProbe {
    const val TIMEOUT_MS = 3_000

    private val UNIQUE_ID = Regex("<uniqueid>\\s*([^<\\s]*)\\s*</uniqueid>", RegexOption.IGNORE_CASE)

    /**
     * Whether the host answers at [address]:[port] (its HTTP port). When the answer names a host,
     * it must be [hostUuid]: an address of another network can lead to another computer. Any HTTP
     * answer counts when it names none, or when [hostUuid] is null.
     */
    @JvmStatic
    @JvmOverloads
    fun answers(address: String, port: Int, hostUuid: String?, timeoutMs: Int = TIMEOUT_MS): Boolean =
        failure(address, port, hostUuid, timeoutMs) == null

    /** Null when the host answers as [answers] means it; otherwise why not, in a few words for the log. */
    @JvmStatic
    @JvmOverloads
    fun failure(address: String, port: Int, hostUuid: String?, timeoutMs: Int = TIMEOUT_MS): String? {
        var connection: HttpURLConnection? = null
        var phase = "connect"
        val started = SystemClock.elapsedRealtime()
        return try {
            // Never through a proxy: the question is whether this address works from here.
            connection = (URL("http://${urlHost(address)}:$port/serverinfo").openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                useCaches = false
            }
            connection.connect()
            phase = "response"
            val code = connection.responseCode
            if (code <= 0) return "no HTTP answer"
            if (hostUuid.isNullOrBlank()) return null
            phase = "body"
            val body = (if (code < 400) connection.inputStream else connection.errorStream)
                ?.use { stream -> stream.readBytes().let { String(it, 0, minOf(it.size, 16 * 1024)) } }
                .orEmpty()
            val named = UNIQUE_ID.find(body)?.groupValues?.get(1)
            if (named.isNullOrEmpty() || named.equals(hostUuid, ignoreCase = true)) null
            else "another host answers ($named, HTTP $code)"
        } catch (e: IOException) {
            "$phase failed after ${SystemClock.elapsedRealtime() - started}ms: ${e.javaClass.simpleName}" +
                (e.message?.let { ": $it" } ?: "")
        } catch (e: IllegalArgumentException) {
            "bad address: ${e.message}"
        } finally {
            connection?.disconnect()
        }
    }

    /** An IPv6 address goes in brackets, its zone ("%wlan0") escaped. */
    private fun urlHost(address: String): String =
        if (address.contains(':') && !address.startsWith("[")) "[" + address.replace("%", "%25") + "]" else address
}
