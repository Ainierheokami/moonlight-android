package com.limelight.nvstream

/**
 * Foundation Sunshine launch parameters, following the protocol used by
 * qiin2333/moonlight-vplus (StreamConfiguration.kt / NvHTTP.kt):
 * - `useVdd`: stream a virtual display.
 * - `customScreenMode`: the host's `device_prep_e` (0 no operation, 1 activate, 2 primary,
 *   3 only display, 4 secondary); -1 / absent keeps the host configuration.
 * - `physicalScreenMode`: `off` darkens the host's physical screens, `artwork` covers them with a
 *   picture; absent keeps the host configuration. Only hosts that report it accept it.
 * - `display_name`: device id or GDI name of the display to stream.
 *
 * This file keeps the local implementation small and source-attributed while
 * avoiding a direct copy of the upstream Kotlin code.
 */
object StreamEnhancement {
    @JvmStatic
    fun appendLaunchQuery(baseQuery: String, context: ConnectionContext): String {
        if (context.isNvidiaServerSoftware) {
            return baseQuery
        }

        // Without any extension in use the query stays exactly what stock Moonlight sends.
        if (!hasActiveSunshineExtension(context)) {
            return baseQuery
        }

        val config = context.streamConfig
        val query = StringBuilder(baseQuery)
        if (config.resolutionScale != 100) {
            query.append("&resolutionScale=").append(config.resolutionScale)
        }
        // Explicit 0 as well: a VDD → physical switch must not inherit anything host-side.
        query.append("&useVdd=").append(if (config.useVdd) 1 else 0)
        if (config.customScreenMode >= 0) {
            query.append("&customScreenMode=").append(config.customScreenMode)
        }
        if (sendsPhysicalScreenMode(context)) {
            query.append("&physicalScreenMode=").append(config.physicalScreenMode)
        }
        context.displayName?.takeIf { it.isNotBlank() }?.let {
            query.append("&display_name=").append(it)
        }
        return query.toString()
    }

    @JvmStatic
    fun hasActiveSunshineExtension(context: ConnectionContext): Boolean {
        val config = context.streamConfig
        return config.resolutionScale != 100 ||
            config.useVdd ||
            config.customScreenMode >= 0 ||
            sendsPhysicalScreenMode(context) ||
            !context.displayName.isNullOrBlank()
    }

    private fun sendsPhysicalScreenMode(context: ConnectionContext): Boolean =
        context.serverPhysicalScreenModes && context.streamConfig.physicalScreenMode.isNotEmpty()

    @JvmStatic
    fun requestedWidth(config: StreamConfiguration): Int =
        scale(config.width, config.hostResolutionScaleX100)

    @JvmStatic
    fun requestedHeight(config: StreamConfiguration): Int =
        scale(config.height, config.hostResolutionScaleX100)

    private fun scale(value: Int, scaleX100: Int): Int {
        val safeScale = scaleX100.coerceAtLeast(1)
        return (value * safeScale + 50) / 100
    }
}
