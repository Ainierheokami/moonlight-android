package com.limelight.heokami.hostdisplay

import com.limelight.nvstream.http.NvHTTP.DisplayInfo

/** What a virtual-keyboard "switch display" step does; stored as the step's `data`. */
object DisplayAction {
    /** Opens the display switcher. */
    const val PICK = 0

    /** Streams the display named by the step's target. */
    const val DISPLAY = 1

    /** Streams a virtual display: the step's target, or a new one when it has none. */
    const val VIRTUAL = 2

    /** Streams the next display of the host, back to the first after the last. */
    const val NEXT = 3

    /**
     * The display after [current] in a fixed order (by GDI name, DISPLAY2 before DISPLAY10), so
     * pressing again and again visits every display. Null when there is no other display.
     */
    @JvmStatic
    fun next(displays: List<DisplayInfo>, current: DisplayInfo?): DisplayInfo? {
        val real = displays.filterNot { HostDisplays.isVirtualFallback(it) }
        val all = if (current == null || real.any { same(it, current) }) real else real + current
        val sorted = all.sortedWith(compareBy({ gdiName(it).length }, { gdiName(it) }, { it.deviceId.orEmpty() }))
        val others = sorted.filterNot { current != null && same(it, current) }
        if (others.isEmpty()) return null
        val at = sorted.indexOfFirst { current != null && same(it, current) }
        return if (at < 0) others.first() else sorted[(at + 1) % sorted.size]
    }

    /** The same monitor: by device id, else by GDI name. */
    @JvmStatic
    fun same(a: DisplayInfo, b: DisplayInfo): Boolean =
        if (!a.deviceId.isNullOrBlank() && !b.deviceId.isNullOrBlank()) a.deviceId.equals(b.deviceId, ignoreCase = true)
        else gdiName(a).isNotEmpty() && gdiName(a) == gdiName(b)

    private fun gdiName(info: DisplayInfo) = HostDisplays.normalize(info.displayName).lowercase()
}
