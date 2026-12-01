package com.limelight.heokami.hostdisplay

import android.content.Context
import com.limelight.R
import com.limelight.nvstream.http.NvHTTP
import java.util.Locale

/** Matching and classification of the host's `/displays` entries, shared by every display picker. */
object HostDisplays {
    /** Placeholder entry offered when the host lists no virtual display: asks the host to create one. */
    const val VIRTUAL_FALLBACK = "virtual_fallback"

    /** GDI name used for the physical placeholder when the host lists no physical display. */
    const val PHYSICAL_PLACEHOLDER = "\\\\.\\DISPLAY1"

    @JvmStatic
    fun isVirtualFallback(info: NvHTTP.DisplayInfo?): Boolean = info?.displayName == VIRTUAL_FALLBACK

    /**
     * Foundation Sunshine's VDD reports itself as "ZakoHDR"/"Zako..." or with "virtual" in its names;
     * the host has no explicit flag for it in /displays.
     */
    @JvmStatic
    fun isVirtual(info: NvHTTP.DisplayInfo?): Boolean {
        if (info == null) return false
        return isVirtualFallback(info) || hasVirtualHint(info.displayName) ||
            hasVirtualHint(info.friendlyName) || hasVirtualHint(info.deviceId)
    }

    @JvmStatic
    fun hasVirtualHint(value: String?): Boolean {
        val lower = value?.lowercase(Locale.ROOT) ?: return false
        return lower.contains("zako") || lower.contains("virtual")
    }

    /** Strips a " (Friendly name)" suffix that older builds stored together with the GDI name. */
    @JvmStatic
    fun normalize(value: String?): String {
        val trimmed = value?.trim() ?: return ""
        val suffix = trimmed.indexOf(" (")
        return if (suffix >= 0) trimmed.substring(0, suffix).trim() else trimmed
    }

    @JvmStatic
    fun matches(info: NvHTTP.DisplayInfo?, selection: String?): Boolean {
        if (info == null) return false
        val wanted = normalize(selection)
        if (wanted.isEmpty()) return false
        return wanted.equals(normalize(info.displayName), ignoreCase = true) ||
            wanted.equals(normalize(info.deviceId), ignoreCase = true) ||
            wanted.equals(normalize(info.toString()), ignoreCase = true)
    }

    /** True when [selection] is empty (host default) or the host still lists it. */
    @JvmStatic
    fun isAvailable(displays: List<NvHTTP.DisplayInfo?>?, selection: String?): Boolean {
        if (normalize(selection).isEmpty()) return true
        return displays.orEmpty().any { matches(it, selection) }
    }

    /** The value to send as `display_name` for [info]: its device id, which survives GDI renumbering. */
    @JvmStatic
    fun selectionValue(info: NvHTTP.DisplayInfo): String {
        if (isVirtualFallback(info)) return ""
        val deviceId = info.deviceId?.trim().orEmpty()
        return deviceId.ifEmpty { normalize(info.displayName) }
    }

    /** What the pickers call [info]: its monitor name when the host knows it. */
    @JvmStatic
    fun displayLabel(context: Context, info: NvHTTP.DisplayInfo?): String {
        if (info == null) return context.getString(R.string.display_unknown)
        if (isVirtualFallback(info)) return context.getString(R.string.display_virtual_forced)
        normalize(info.friendlyName).takeIf { it.isNotEmpty() }?.let { return it }
        if (isVirtual(info)) return context.getString(R.string.display_virtual)
        return normalize(info.displayName).ifEmpty { context.getString(R.string.display_physical) }
    }

    @JvmStatic
    fun firstPhysical(displays: List<NvHTTP.DisplayInfo?>?): NvHTTP.DisplayInfo? =
        displays.orEmpty().firstOrNull { it != null && !isVirtual(it) }

    /**
     * [displays] plus the placeholders the pickers offer: the cached physical display when the
     * host lists none (it drops the captured output while streaming), and [VIRTUAL_FALLBACK] when
     * no virtual display exists yet.
     */
    @JvmStatic
    fun withPlaceholders(
        displays: List<NvHTTP.DisplayInfo>?,
        cachedPhysicalId: String?,
        physicalLabel: String,
        virtualLabel: String,
    ): MutableList<NvHTTP.DisplayInfo> {
        val out = displays.orEmpty().filterNotNull().toMutableList()
        if (out.none { !isVirtual(it) } && !cachedPhysicalId.isNullOrBlank()) {
            out.add(0, NvHTTP.DisplayInfo(PHYSICAL_PLACEHOLDER, physicalLabel, cachedPhysicalId.trim()))
        }
        if (out.none { isVirtual(it) }) {
            out.add(NvHTTP.DisplayInfo(VIRTUAL_FALLBACK, virtualLabel, ""))
        }
        return out
    }

    /** The entry in [displays] that [selection] streams, or null for the host default / an unlisted id. */
    @JvmStatic
    fun find(displays: List<NvHTTP.DisplayInfo>?, selection: HostDisplaySelection): NvHTTP.DisplayInfo? {
        val list = displays.orEmpty()
        if (selection.displayId.isNotBlank()) {
            list.firstOrNull { matches(it, selection.displayId) }?.let { return it }
        }
        if (selection.useVdd) {
            return list.firstOrNull { isVirtual(it) && !isVirtualFallback(it) }
                ?: list.firstOrNull { isVirtualFallback(it) }
        }
        return null
    }
}
