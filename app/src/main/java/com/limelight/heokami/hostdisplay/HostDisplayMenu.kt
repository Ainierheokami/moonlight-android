package com.limelight.heokami.hostdisplay

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.EditText
import com.limelight.LimeLog
import com.limelight.Game
import com.limelight.R
import com.limelight.heokami.DisplayScaleSession
import com.limelight.heokami.DisplaySwitchSheet
import com.limelight.heokami.GameMenuHost
import com.limelight.heokami.screen2.SecondScreenPanel
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.http.NvHTTP.DisplayInfo
import com.limelight.utils.AppExecutors
import com.limelight.utils.AppToast
import com.limelight.utils.OverlayAlertDialog

/**
 * The in-stream menu's display tools: switching which host display is streamed, and changing a
 * display's scale (DPI). Moved out of GameMenuFragment.
 */
class HostDisplayMenu(
    private val activity: Activity,
    private val conn: NvConnection,
    private val host: GameMenuHost,
) {
    private val main = Handler(Looper.getMainLooper())

    /** Prevents double taps from stacking several DPI dialogs / parallel host requests. */
    private var scaleRequestInFlight = false

    /** What the host answered for "no display selected" (its primary), from [withHostDefaultDisplay]. */
    @Volatile
    private var hostDefaultDisplay: DisplayInfo? = null

    // ------------------------------------------------------------------ switching displays

    fun showSwitchDisplay() {
        AppToast.makeText(activity, activity.getString(R.string.display_loading_list), AppToast.LENGTH_SHORT).show()
        AppExecutors.execute {
            val listed = try { withHostDefaultDisplay(conn.displays) } catch (_: Exception) { null }
            // The display this stream captures, from hosts that can say (target=current). The host
            // leaves it out of /displays while streaming, so without this the list may lack it.
            val captured = try {
                DisplayScaleSession.currentCapture(conn, 1)
            } catch (_: Exception) {
                null    // an older host: the saved selection says which display is streamed
            }
            main.post {
                if (!canShowUi()) return@post
                if (listed.isNullOrEmpty() && captured == null) {
                    showFallbackSwitch()
                    return@post
                }
                showSwitchList(listed, captured)
            }
        }
    }

    /** Picks another display of the host to show next to the stream, or closes the one shown. */
    fun showSecondScreen(game: Game) {
        toast(activity.getString(R.string.display_loading_list))
        AppExecutors.execute {
            val listed = try { conn.displays } catch (_: Exception) { null }
            val captured = try { DisplayScaleSession.currentCapture(conn, 1) } catch (_: Exception) { null }
            val selection = HostDisplayStore.load(activity)
            val streamed = captured ?: HostDisplays.find(listed, selection)
            // Only displays that are on: the host makes no new one for a second session.
            val others = listed.orEmpty().filter {
                !HostDisplays.isVirtualFallback(it) && HostDisplays.selectionValue(it).isNotEmpty() &&
                    (streamed == null || !DisplayAction.same(it, streamed))
            }
            main.post {
                if (!canShowUi()) return@post
                val open = SecondScreenPanel.isOpen
                if (others.isEmpty() && !open) {
                    AppToast.makeText(activity, activity.getString(
                        if (listed == null) R.string.stream_enhance_displays_unavailable else R.string.screen2_no_other), AppToast.LENGTH_LONG).show()
                    return@post
                }
                val builder = OverlayAlertDialog.Builder(activity)
                    .setTitle(R.string.screen2_title)
                    .setItems(others.map { info ->
                        val name = nickname(info)
                        if (others.count { nickname(it) == name } > 1) name + " (" + info.displayName.orEmpty().substringAfterLast('\\') + ")" else name
                    }.toTypedArray<CharSequence>()) { _, which ->
                        SecondScreenPanel.show(game, HostDisplays.selectionValue(others[which]), nickname(others[which]))
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                if (open) builder.setNeutralButton(R.string.screen2_close) { _, _ -> SecondScreenPanel.closeAny() }
                builder.show()
            }
        }
    }

    /** Runs a virtual-keyboard "switch display" step ([DisplayAction]). */
    fun runAction(action: Int, target: String?, label: String?) {
        if (action == DisplayAction.PICK) {
            showSwitchDisplay()
            return
        }
        // A switch reconnects the stream: a second press meanwhile must not start another.
        val now = SystemClock.elapsedRealtime()
        if (now - lastActionAt < ACTION_DEBOUNCE_MS) return
        lastActionAt = now
        AppExecutors.execute {
            val captured = try { DisplayScaleSession.currentCapture(conn, 1) } catch (_: Exception) { null }
            var id = target.orEmpty().trim()
            var virtual = action == DisplayAction.VIRTUAL
            var name = if (!isBlank(label)) label!! else id
            if (action == DisplayAction.NEXT) {
                val listed = try { withHostDefaultDisplay(conn.displays) } catch (_: Exception) { null }
                val selection = HostDisplayStore.load(activity)
                val current = captured ?: HostDisplays.find(listed, selection)
                    ?: listed?.firstOrNull { selection.isHostDefault && isHostDefault(it) }
                val next = listed?.let { DisplayAction.next(it, current) }
                if (next == null) {
                    toast(activity.getString(if (listed == null) R.string.stream_enhance_displays_unavailable else R.string.display_none_other))
                    return@execute
                }
                id = HostDisplays.selectionValue(next)
                virtual = HostDisplays.isVirtual(next)
                name = nickname(next)
            } else if (id.isEmpty()) {
                if (!virtual) return@execute
                name = activity.getString(R.string.display_virtual_forced)
            }
            val already = if (id.isEmpty()) captured != null && HostDisplays.isVirtual(captured)
                else HostDisplays.matches(captured, id)
            if (already) {
                toast(activity.getString(R.string.display_already_streaming, name))
                return@execute
            }
            main.post {
                if (!canShowUi()) return@post
                AppToast.makeText(activity, activity.getString(R.string.display_switching_to, name), AppToast.LENGTH_SHORT).show()
                host.switchHostDisplay(id, virtual, name)
            }
        }
    }

    private fun toast(text: String) {
        main.post { if (canShowUi()) AppToast.makeText(activity, text, AppToast.LENGTH_SHORT).show() }
    }

    /** The switcher for [rawDisplays] (the host's list), with the streamed display always in it. */
    private fun showSwitchList(rawDisplays: List<DisplayInfo>?, captured: DisplayInfo?) {
        val cachedGuid = HostDisplayStore.cachedPhysicalId(activity)
        val displays: MutableList<DisplayInfo> = HostDisplays.withPlaceholders(
            rawDisplays ?: ArrayList(), cachedGuid,
            activity.getString(R.string.display_physical_primary_host),
            activity.getString(R.string.display_virtual_forced),
        ).toMutableList()
        val selection = HostDisplayStore.load(activity)

        // Which entry is streamed now: what the host says it captures, else the saved selection.
        var current: DisplayInfo? = null
        if (captured != null) {
            // The host's own answer for it: DPI changes then go by target=current.
            findSame(displays, captured)?.let { displays.remove(it) }
            current = captured
            displays.add(0, captured)
        }
        if (current == null) current = HostDisplays.find(displays, selection)
        if (current == null && selection.isHostDefault) current = displays.firstOrNull { isHostDefault(it) }
        if (current == null && !isBlank(selection.displayId)) {
            // A chosen display the host doesn't list while capturing it (typically a second monitor).
            val id = selection.displayId.trim()
            current = DisplayInfo(id, if (!isBlank(selection.label)) selection.label else id, id)
            displays.add(0, current)
        }

        val currentName: String
        val currentDetail: String
        if (current != null) {
            currentName = nickname(current)
            currentDetail = identifier(current)
            // The streamed display first.
            displays.remove(current)
            displays.add(0, current)
        } else if (selection.useVdd) {
            currentName = if (!isBlank(selection.label)) selection.label else activity.getString(R.string.display_virtual_forced)
            currentDetail = "VDD"
        } else {
            currentName = if (!isBlank(selection.label)) selection.label else activity.getString(R.string.display_physical_primary)
            currentDetail = if (!isBlank(cachedGuid)) cachedGuid else HostDisplays.PHYSICAL_PLACEHOLDER
        }

        val entries = displays.map { info ->
            val isCurrent = info === current
            val name = nickname(info)
            var detail = identifier(info)
            if (HostDisplays.isVirtual(info)) {
                detail = if (isBlank(detail) || HostDisplays.isVirtualFallback(info)) {
                    activity.getString(R.string.display_virtual)
                } else {
                    activity.getString(R.string.display_virtual) + " · " + detail
                }
            }
            var scaleText: String? = null
            var onScale: Runnable? = null
            if (canOfferScale(info)) {
                scaleText = if (info.supportsScale() && info.currentScalePercent != null) {
                    activity.getString(R.string.display_scale_button, info.currentScalePercent)
                } else {
                    activity.getString(R.string.display_scale_button_unknown)
                }
                onScale = Runnable { openScaleDialog(info) }
            }
            val onSwitch: Runnable? = if (isCurrent) null else Runnable {
                AppToast.makeText(activity, activity.getString(R.string.display_switching_to, name), AppToast.LENGTH_SHORT).show()
                host.switchHostDisplay(HostDisplays.selectionValue(info), HostDisplays.isVirtual(info), name)
            }
            DisplaySwitchSheet.Entry(name, detail, isCurrent, scaleText, onSwitch, onScale)
        }

        DisplaySwitchSheet(activity).show(activity.getString(R.string.display_switch_title), currentName, currentDetail,
            entries, activity.getString(R.string.display_none_other))
    }

    private fun showFallbackSwitch() {
        if (!canShowUi()) return
        val items = arrayOf(
            activity.getString(R.string.display_physical_primary_with_id),
            activity.getString(R.string.display_virtual_forced),
            activity.getString(R.string.display_enter_manually),
        )
        OverlayAlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.display_switch_fallback_title))
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        val cachedGuid = HostDisplayStore.cachedPhysicalId(activity)
                        val target = if (!isBlank(cachedGuid)) cachedGuid else HostDisplays.PHYSICAL_PLACEHOLDER
                        AppToast.makeText(activity, activity.getString(R.string.display_switching_to, target), AppToast.LENGTH_SHORT).show()
                        host.switchHostDisplay(target, false, activity.getString(R.string.display_physical_primary))
                    }
                    1 -> {
                        AppToast.makeText(activity, activity.getString(R.string.display_activating_virtual), AppToast.LENGTH_SHORT).show()
                        host.switchHostDisplay("", true, activity.getString(R.string.display_virtual_forced))
                    }
                    else -> {
                        val input = EditText(activity).apply { hint = activity.getString(R.string.display_name_hint) }
                        OverlayAlertDialog.Builder(activity)
                            .setTitle(activity.getString(R.string.display_enter_name_title))
                            .setView(input)
                            .setPositiveButton(android.R.string.ok) { _, _ ->
                                val custom = input.text.toString().trim()
                                if (custom.isNotEmpty()) {
                                    AppToast.makeText(activity, activity.getString(R.string.display_switching_to, custom), AppToast.LENGTH_SHORT).show()
                                    host.switchHostDisplay(custom, HostDisplays.hasVirtualHint(custom), custom)
                                }
                            }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------------ display scale (DPI)

    fun showDisplayScaleSettings() {
        if (scaleRequestInFlight) return
        scaleRequestInFlight = true
        // Dismissed when the answer comes, so it doesn't sit over the dialog's buttons.
        val loadingToast = AppToast.makeText(activity, activity.getString(R.string.display_loading_list), AppToast.LENGTH_SHORT)
        loadingToast.show()
        AppExecutors.execute {
            val scalable = ArrayList<DisplayInfo>()
            val unavailable = ArrayList<DisplayInfo>()
            // Whether the host said which display this stream captures (target=current); if not, why.
            var currentKnown = false
            var currentError: String? = null
            var error: String? = null
            try {
                // The display this stream captures comes first and is what the single-display case
                // adjusts. With several displays, the host's primary one (what an empty selector
                // resolves to) is often another monitor than the streamed one.
                val current = try {
                    DisplayScaleSession.currentCapture(conn, 2)
                } catch (e: Exception) {
                    currentError = e.message
                    LimeLog.warning("DPI: current capture unavailable: " + e.message)
                    null
                }
                currentKnown = current != null
                if (current != null) {
                    if (current.supportsScale()) scalable.add(current) else unavailable.add(current)
                }
                var rawDisplays: List<DisplayInfo>? = conn.displays
                if (current == null) {
                    // Hosts without target=current: the streamed display may be missing from the list.
                    rawDisplays = withHostDefaultDisplay(rawDisplays)
                }
                if (rawDisplays.isNullOrEmpty() && current == null) {
                    // Nothing enumerated: let the host resolve its primary display.
                    rawDisplays = listOf(DisplayInfo("", "", ""))
                }
                for (display in rawDisplays.orEmpty()) {
                    if (current != null && contains(listOf(current), display)) continue
                    // /displays is a snapshot and its DPI probe can fail transiently (virtual
                    // displays in particular). Re-check before declaring a display unsupported.
                    val info = if (display.supportsScale()) display
                    else conn.refreshDisplayScaleOptions(display, SCALE_QUERY_ATTEMPTS)
                    if (info.supportsScale()) {
                        if (!contains(scalable, info)) scalable.add(info)
                    } else {
                        unavailable.add(info)
                    }
                }
                sortCurrentFirst(scalable)
            } catch (e: Exception) {
                error = e.message
            }

            val known = currentKnown
            val knownError = currentError
            val finalError = error
            main.post {
                scaleRequestInFlight = false
                loadingToast.dismiss()
                if (!canShowUi()) return@post
                if (!known && scalable.size + unavailable.size > 1) {
                    // The host didn't say which display this stream captures: never pick one
                    // silently (with several displays that changed another monitor).
                    showScaleChooser(scalable, unavailable, knownError)
                    return@post
                }
                if (scalable.isEmpty()) {
                    var reason = finalError
                    for (info in unavailable) {
                        if (isBlank(reason) && !isBlank(info.scaleStatusMessage)) reason = info.scaleStatusMessage
                    }
                    showScaleUnavailable(reason)
                    return@post
                }
                if (scalable.size == 1) {
                    showScaleDialog(scalable[0])
                    return@post
                }
                val labels = scalable.map { display ->
                    var name = nickname(display)
                    if (isCurrentStreamDisplay(display)) name = activity.getString(R.string.display_current_option, name)
                    if (display.currentScalePercent != null) {
                        activity.getString(R.string.display_scale_display_option, name, display.currentScalePercent)
                    } else name
                }.toTypedArray<CharSequence>()
                OverlayAlertDialog.Builder(activity)
                    .setTitle(R.string.display_scale_choose_display)
                    // Re-query the chosen display so the picker shows its live value.
                    .setItems(labels) { _, which -> openScaleDialog(scalable[which]) }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
    }

    /**
     * Every display, for when the host can't say which one the stream captures. Displays whose DPI
     * can't be changed are listed too (tapping one says why), so the streamed one is never missing.
     */
    private fun showScaleChooser(scalable: List<DisplayInfo>, unavailable: List<DisplayInfo>, currentError: String?) {
        val all = scalable + unavailable
        val labels = all.map { display ->
            var name = nickname(display)
            if (isCurrentStreamDisplay(display)) name = activity.getString(R.string.display_current_option, name)
            when {
                !display.supportsScale() -> activity.getString(R.string.display_scale_option_unavailable, name)
                display.currentScalePercent != null ->
                    activity.getString(R.string.display_scale_display_option, name, display.currentScalePercent)
                else -> name
            }
        }.toTypedArray<CharSequence>()
        var title = activity.getString(R.string.display_scale_choose_display_unknown)
        if (!isBlank(currentError)) {
            title += "\n" + activity.getString(R.string.display_scale_current_unknown_reason, currentError!!.trim())
        }
        OverlayAlertDialog.Builder(activity)
            .setTitle(title)
            // Re-queried either way: a display listed as unavailable may only have failed a probe.
            .setItems(labels) { _, which -> openScaleDialog(all[which]) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Fetches fresh DPI options for [display] off the main thread, then shows the picker. */
    private fun openScaleDialog(display: DisplayInfo?) {
        if (display == null || scaleRequestInFlight) return
        scaleRequestInFlight = true
        AppExecutors.execute {
            val fresh = try {
                conn.refreshDisplayScaleOptions(display, SCALE_QUERY_ATTEMPTS)
            } catch (_: Exception) {
                display
            }
            // Fall back to the snapshot only if it was usable and the refresh wasn't.
            val result = if (fresh.supportsScale() || !display.supportsScale()) fresh else display
            main.post {
                scaleRequestInFlight = false
                if (!canShowUi()) return@post
                if (result.supportsScale()) showScaleDialog(result) else showScaleUnavailable(result.scaleStatusMessage)
            }
        }
    }

    private fun showScaleUnavailable(reason: String?) {
        val text = if (isBlank(reason)) activity.getString(R.string.display_scale_unavailable)
        else activity.getString(R.string.display_scale_unavailable_reason, reason!!.trim())
        AppToast.makeText(activity, text, AppToast.LENGTH_LONG).show()
    }

    private fun showScaleDialog(display: DisplayInfo?) {
        if (!canShowUi() || display == null || !display.supportsScale()) {
            showScaleUnavailable(display?.scaleStatusMessage)
            return
        }
        val values = display.supportedScalePercents
        val current = display.currentScalePercent
        var checked = -1
        var recommendedIndex = -1
        val labels = values.mapIndexed { i, value ->
            val isCurrent = current != null && current == value
            val isRecommended = display.recommendedScalePercent != null && display.recommendedScalePercent == value
            if (isCurrent) checked = i
            if (isRecommended) recommendedIndex = i
            when {
                isCurrent && isRecommended -> activity.getString(R.string.display_scale_option_current_recommended, value)
                isCurrent -> activity.getString(R.string.display_scale_option_current, value)
                isRecommended -> activity.getString(R.string.display_scale_option_recommended, value)
                else -> activity.getString(R.string.display_scale_option, value)
            }
        }.toTypedArray<CharSequence>()
        if (checked < 0) checked = recommendedIndex
        var selectedIndex = checked

        OverlayAlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.display_scale_title, nickname(display)))
            .setSingleChoiceItems(labels, checked) { _, which -> selectedIndex = which }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.display_scale_apply) { _, _ ->
                if (selectedIndex < 0 || selectedIndex >= values.size) {
                    AppToast.makeText(activity, R.string.display_scale_select_first, AppToast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val scalePercent = values[selectedIndex]
                if (current != null && current == scalePercent) {
                    AppToast.makeText(activity, activity.getString(R.string.display_scale_unchanged, scalePercent), AppToast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                AppToast.makeText(activity, activity.getString(R.string.display_scale_applying, scalePercent), AppToast.LENGTH_SHORT).show()
                val session = host.streamGame?.displayScaleSession
                // Lets the physical display go back to this value when the stream ends.
                session?.rememberOriginal(display)
                conn.setDisplayScale(display, scalePercent) { success, result, error ->
                    main.post {
                        if (!canShowUi()) return@post
                        if (success && result != null) {
                            val applied = result.currentScalePercent ?: scalePercent
                            // Remembered for this host + display type; re-applied on next connect.
                            session?.onUserChangedScale(display, scalePercent)
                            val messageRes = if (result.restartRequired || !result.effectiveImmediately)
                                R.string.display_scale_applied_restart else R.string.display_scale_applied
                            AppToast.makeText(activity, activity.getString(messageRes, applied), AppToast.LENGTH_LONG).show()
                        } else {
                            AppToast.makeText(activity, if (!error.isNullOrEmpty())
                                activity.getString(R.string.display_scale_failed_reason, error)
                            else activity.getString(R.string.display_scale_failed), AppToast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .show()
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Blocking. [displays] plus the host's default display when the list lacks it. While streaming,
     * Sunshine leaves the display it is capturing out of /displays (the one already duplicated fails
     * its trial duplication). A host without target=current then offers only the other displays;
     * the host's answer for no selector names its default display.
     */
    private fun withHostDefaultDisplay(displays: List<DisplayInfo>?): List<DisplayInfo> {
        val out = ArrayList(displays.orEmpty())
        val hostDefault = try {
            conn.refreshDisplayScaleOptions(DisplayInfo("", "", ""), 1)
        } catch (_: Exception) {
            return out
        }
        if (hostDefault == null || (isBlank(hostDefault.deviceId) && isBlank(hostDefault.displayName))) return out
        hostDefaultDisplay = hostDefault
        if (!contains(out, hostDefault)) out.add(0, hostDefault)
        return out
    }

    private fun isHostDefault(info: DisplayInfo?): Boolean {
        val hostDefault = hostDefaultDisplay
        if (info == null || hostDefault == null) return false
        if (!isBlank(info.deviceId) && !isBlank(hostDefault.deviceId)) {
            return info.deviceId.equals(hostDefault.deviceId, ignoreCase = true)
        }
        return !isBlank(info.displayName) && info.displayName.equals(hostDefault.displayName, ignoreCase = true)
    }

    private fun isCurrentStreamDisplay(info: DisplayInfo?): Boolean {
        if (info == null) return false
        if (info.currentCapture) return true
        val current = HostDisplayStore.load(activity)
        if (!isBlank(current.displayId)) return HostDisplays.matches(info, current.displayId)
        return if (current.useVdd) HostDisplays.isVirtual(info) else isHostDefault(info)
    }

    private fun sortCurrentFirst(displays: MutableList<DisplayInfo>) {
        val i = displays.indexOfFirst { isCurrentStreamDisplay(it) }
        if (i > 0) displays.add(0, displays.removeAt(i))
    }

    private fun canShowUi(): Boolean = !activity.isFinishing && !activity.isDestroyed

    private fun nickname(info: DisplayInfo?): String = HostDisplays.displayLabel(activity, info)

    private fun identifier(info: DisplayInfo?): String {
        if (info == null) return ""
        val deviceId = HostDisplays.normalize(info.deviceId)
        return deviceId.ifEmpty { HostDisplays.normalize(info.displayName) }
    }

    companion object {
        /** Number of attempts used when re-querying DPI options right before showing the picker. */
        private const val SCALE_QUERY_ATTEMPTS = 3

        private const val ACTION_DEBOUNCE_MS = 1_500L
        private var lastActionAt = -ACTION_DEBOUNCE_MS

        /** True for displays that exist on the host (not the synthetic "force virtual" entry). */
        private fun canOfferScale(info: DisplayInfo?): Boolean = info != null && !HostDisplays.isVirtualFallback(info)

        /** The entry of [list] that is the same monitor as [info] (by device id, else GDI name). */
        private fun findSame(list: List<DisplayInfo>, info: DisplayInfo): DisplayInfo? = list.firstOrNull { existing ->
            (!isBlank(info.deviceId) && info.deviceId.equals(existing.deviceId, ignoreCase = true)) ||
                (isBlank(info.deviceId) && !isBlank(info.displayName) &&
                    info.displayName.equals(existing.displayName, ignoreCase = true))
        }

        private fun contains(list: List<DisplayInfo>, info: DisplayInfo): Boolean = findSame(list, info) != null

        private fun isBlank(value: String?): Boolean = value.isNullOrBlank()
    }
}
