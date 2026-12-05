package com.limelight.heokami.easytier

/**
 * The EasyTier core in libheokami_easytier.so (source: native/easytier-bridge).
 *
 * Instances run in this process without TUN, so Android's VPN slot stays free. A config must set
 * `no_tun = true`. Moonlight reaches a host through the config's `[[port_forward]]` entries on a
 * loopback address.
 *
 * Failures throw [IllegalStateException].
 */
object EasyTierNative {

    /** Whether the library is packaged for this device's ABI and loaded. */
    val isAvailable: Boolean by lazy {
        try {
            System.loadLibrary("heokami_easytier")
            true
        } catch (e: UnsatisfiedLinkError) {
            false
        }
    }

    /** Null when [config] is a valid no-TUN config; otherwise the reason it is not. */
    @JvmStatic
    external fun checkConfig(config: String): String?

    /** Starts the instance in [config] (TOML). A running instance of the same name is replaced. */
    @JvmStatic
    external fun start(config: String)

    /** Stops the named instance; an unknown name is ignored. */
    @JvmStatic
    external fun stop(instanceName: String)

    @JvmStatic
    external fun stopAll()

    /** The named instance's running info as JSON, or null when it is not running. */
    @JvmStatic
    external fun runningInfo(instanceName: String): String?
}
