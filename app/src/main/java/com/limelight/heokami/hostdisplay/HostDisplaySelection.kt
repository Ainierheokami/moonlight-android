package com.limelight.heokami.hostdisplay

/**
 * Which host display this client asks Foundation Sunshine to stream, and how the host
 * arranges its screens for it. Sent on /launch and /resume as `display_name`, `useVdd`
 * and `customScreenMode`.
 *
 * The protocol follows qiin2333/moonlight-vplus (screen combination mode, nullable
 * useVdd); the values come from the host's `device_prep_e`.
 */
data class HostDisplaySelection(
    /** Host device id (preferred) or GDI name. Empty: the host default display, or a VDD when [useVdd]. */
    val displayId: String = "",
    val useVdd: Boolean = false,
    /** One of [ScreenMode]. */
    val screenMode: Int = ScreenMode.HOST_DEFAULT,
    /** Name shown to the user for [displayId]; display only. */
    val label: String = "",
) {
    /** No display chosen: the host streams its configured/primary display. */
    val isHostDefault: Boolean get() = displayId.isBlank() && !useVdd

    /** True when switching from [other] to this needs a fresh /launch on the host. */
    fun needsRelaunchFrom(other: HostDisplaySelection): Boolean =
        useVdd != other.useVdd ||
            !displayId.trim().equals(other.displayId.trim(), ignoreCase = true) ||
            screenMode != other.screenMode

    fun withTarget(displayId: String, useVdd: Boolean, label: String): HostDisplaySelection =
        copy(displayId = displayId.trim(), useVdd = useVdd, label = label.trim())

    companion object {
        @JvmField
        val HOST_DEFAULT = HostDisplaySelection()
    }
}

/** Foundation Sunshine `display_device::parsed_config_t::device_prep_e`, plus -1 for "host config". */
object ScreenMode {
    const val HOST_DEFAULT = -1
    const val NO_OPERATION = 0
    const val ACTIVATE = 1
    const val PRIMARY = 2
    const val EXCLUSIVE = 3
    const val SECONDARY = 4

    /** Menu order, the same as vplus: secondary before exclusive. */
    @JvmField
    val MENU_ORDER = intArrayOf(HOST_DEFAULT, NO_OPERATION, ACTIVATE, PRIMARY, SECONDARY, EXCLUSIVE)

    @JvmStatic
    fun sanitize(value: Int): Int = if (value in NO_OPERATION..SECONDARY) value else HOST_DEFAULT
}
