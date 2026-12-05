package com.limelight.heokami.easytier

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import java.util.concurrent.CopyOnWriteArrayList

/** Saved networks and host bindings (SharedPreferences, JSON). Listeners run on the main thread. */
object EasyTierStore {
    private const val PREFS = "easytier_v1"
    private const val KEY_NETWORKS = "networks"
    private const val KEY_BINDINGS = "bindings"
    private const val LOOPBACK_FIRST = 10
    private const val LOOPBACK_LAST = 250

    private val lock = Any()
    private var prefs: SharedPreferences? = null
    private var networks: List<EasyTierNetwork> = emptyList()
    private var bindings: List<EasyTierHostBinding> = emptyList()
    private val listeners = CopyOnWriteArrayList<Runnable>()
    private val main = Handler(Looper.getMainLooper())

    fun init(context: Context) {
        synchronized(lock) {
            if (prefs != null) return
            val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs = p
            networks = readArray(p.getString(KEY_NETWORKS, null)) { EasyTierNetwork.fromJson(it) }
            bindings = readArray(p.getString(KEY_BINDINGS, null)) { EasyTierHostBinding.fromJson(it) }
        }
    }

    fun addListener(listener: Runnable) { listeners.add(listener) }
    fun removeListener(listener: Runnable) { listeners.remove(listener) }

    fun networks(): List<EasyTierNetwork> = synchronized(lock) { networks }
    fun network(id: String?): EasyTierNetwork? = synchronized(lock) { networks.firstOrNull { it.id == id } }

    fun bindings(): List<EasyTierHostBinding> = synchronized(lock) { bindings }
    fun bindingsFor(networkId: String): List<EasyTierHostBinding> =
        synchronized(lock) { bindings.filter { it.networkId == networkId } }
    fun bindingForHost(hostUuid: String?): EasyTierHostBinding? =
        synchronized(lock) { bindings.firstOrNull { it.hostUuid.equals(hostUuid, ignoreCase = true) } }
    fun bindingForLoopback(address: String?): EasyTierHostBinding? =
        synchronized(lock) { bindings.firstOrNull { it.loopback == address } }

    /** Adds or replaces (by id) a network. */
    fun saveNetwork(network: EasyTierNetwork) {
        synchronized(lock) {
            networks = networks.filterNot { it.id == network.id } + network
            persist()
        }
        notifyChanged()
    }

    /** Removes a network and the hosts bound to it. */
    fun deleteNetwork(id: String) {
        synchronized(lock) {
            networks = networks.filterNot { it.id == id }
            bindings = bindings.filterNot { it.networkId == id }
            persist()
        }
        notifyChanged()
    }

    /** Binds a host (one binding per host); keeps its loopback address when it had one. */
    fun saveBinding(binding: EasyTierHostBinding) {
        synchronized(lock) {
            bindings = bindings.filterNot { it.hostUuid.equals(binding.hostUuid, ignoreCase = true) } + binding
            persist()
        }
        notifyChanged()
    }

    fun deleteBinding(hostUuid: String) {
        synchronized(lock) {
            bindings = bindings.filterNot { it.hostUuid.equals(hostUuid, ignoreCase = true) }
            persist()
        }
        notifyChanged()
    }

    /** A loopback address no binding uses, or the host's current one. Null when all are taken. */
    fun loopbackFor(hostUuid: String?): String? {
        synchronized(lock) {
            bindingForHost(hostUuid)?.let { return it.loopback }
            val used = bindings.map { it.loopback }.toSet()
            return (LOOPBACK_FIRST..LOOPBACK_LAST).map { "127.0.0.$it" }.firstOrNull { it !in used }
        }
    }

    private fun persist() {
        prefs?.edit()
            ?.putString(KEY_NETWORKS, JSONArray(networks.map { it.toJson() }).toString())
            ?.putString(KEY_BINDINGS, JSONArray(bindings.map { it.toJson() }).toString())
            ?.apply()
    }

    private fun notifyChanged() {
        main.post { listeners.forEach { it.run() } }
    }

    private fun <T> readArray(json: String?, parse: (org.json.JSONObject) -> T?): List<T> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let(parse) }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
