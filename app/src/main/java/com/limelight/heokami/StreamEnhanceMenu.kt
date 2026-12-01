package com.limelight.heokami

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.preference.PreferenceManager
import android.view.LayoutInflater
import android.view.View
import android.widget.CheckBox
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import com.limelight.Game
import com.limelight.R
import com.limelight.binding.PlatformBinding
import com.limelight.heokami.hostdisplay.HostDisplaySelection
import com.limelight.heokami.hostdisplay.HostDisplayStore
import com.limelight.heokami.hostdisplay.HostDisplays
import com.limelight.heokami.hostdisplay.ScreenMode
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvHTTP
import com.limelight.utils.AppToast
import com.limelight.utils.OverlayAlertDialog

/**
 * Stream enhancement: which host display to stream, the host's screen combination, and the
 * client-side stream options. Opened from the game menu (applies right away, reconnecting when the
 * host display changes) and from a PC's menu (applies to the next stream).
 */
object StreamEnhanceMenu {
    private const val ROTATION_SYNC = "checkbox_stream_enhance_rotation_sync"
    private const val SUPPRESS_VIDEO = "checkbox_stream_enhance_suppress_video"
    private const val FORCE_RESUME = "checkbox_force_resume_current_session"

    @JvmStatic
    fun show(game: Game, conn: NvConnection) {
        if (conn.isNvidiaServerSoftware) {
            AppToast.makeText(game, R.string.game_menu_sunshine_required, AppToast.LENGTH_LONG).show()
            return
        }
        showInternal(game, game, { conn.displays })
    }

    @JvmStatic
    fun show(activity: Activity, computer: ComputerDetails, uniqueId: String?) {
        if (computer.nvidiaServer) {
            AppToast.makeText(activity, R.string.game_menu_sunshine_required, AppToast.LENGTH_LONG).show()
            return
        }
        showInternal(activity, null) {
            val address = computer.activeAddress
                ?: computer.localAddress
                ?: computer.remoteAddress
                ?: computer.ipv6Address
                ?: computer.manualAddresses.firstOrNull()
            if (address == null || uniqueId.isNullOrEmpty()) {
                emptyList()
            } else {
                NvHTTP(
                    address,
                    computer.httpsPort,
                    uniqueId,
                    computer.serverCert,
                    PlatformBinding.getCryptoProvider(activity)
                ).displays
            }
        }
    }

    private fun showInternal(
        activity: Activity,
        game: Game?,
        fetchDisplays: () -> List<NvHTTP.DisplayInfo>,
    ) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_stream_enhance, null)
        val displayStatus = view.findViewById<TextView>(R.id.stream_enhance_displays_status)
        val displayGroup = view.findViewById<RadioGroup>(R.id.stream_enhance_displays)
        val screenModeRow = view.findViewById<View>(R.id.stream_enhance_screen_mode_row)
        val screenModeText = view.findViewById<TextView>(R.id.stream_enhance_screen_mode)
        val screenModeHint = view.findViewById<TextView>(R.id.stream_enhance_screen_mode_hint)
        val rotationSync = view.findViewById<CheckBox>(R.id.stream_enhance_rotation_sync)
        val suppressVideo = view.findViewById<CheckBox>(R.id.stream_enhance_suppress_video)
        val forceResume = view.findViewById<CheckBox>(R.id.stream_enhance_force_resume)

        rotationSync.isChecked = prefs.getBoolean(ROTATION_SYNC, false)
        suppressVideo.isChecked = prefs.getBoolean(SUPPRESS_VIDEO, false)
        forceResume.isChecked = prefs.getBoolean(FORCE_RESUME, false)

        val saved = HostDisplayStore.load(prefs)
        var selection = saved

        // Screen combination: one host device_prep value for whichever display is streamed.
        val modeNames = activity.resources.getStringArray(R.array.host_screen_combination_names)
        val modeHints = activity.resources.getStringArray(R.array.host_screen_combination_descriptions)
        fun refreshScreenMode() {
            val index = ScreenMode.MENU_ORDER.indexOf(selection.screenMode).coerceAtLeast(0)
            screenModeText.text = activity.getString(R.string.stream_enhance_screen_mode_value, modeNames[index])
            screenModeHint.text = modeHints[index]
        }
        refreshScreenMode()
        screenModeRow.setOnClickListener {
            val checked = ScreenMode.MENU_ORDER.indexOf(selection.screenMode).coerceAtLeast(0)
            OverlayAlertDialog.Builder(activity)
                .setTitle(R.string.title_host_screen_combination)
                .setSingleChoiceItems(modeNames, checked) { dialog, which ->
                    selection = selection.copy(screenMode = ScreenMode.MENU_ORDER[which])
                    refreshScreenMode()
                    dialog.dismiss()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

        // Display list: host default first, then what the host lists (plus placeholders), then a
        // saved id the host does not list right now so opening the dialog never drops it.
        fun addDisplayOption(text: String, target: HostDisplaySelection, checked: Boolean) {
            val button = RadioButton(activity).apply {
                id = View.generateViewId()
                this.text = text
                setTextColor(0xFFE5E5EA.toInt())
                textSize = 14f
            }
            button.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) {
                    selection = selection.withTarget(target.displayId, target.useVdd, target.label)
                }
            }
            displayGroup.addView(button)
            if (checked) displayGroup.check(button.id)
        }

        fun buildDisplayOptions(fetched: List<NvHTTP.DisplayInfo>, failed: Boolean) {
            displayGroup.removeAllViews()
            val displays = HostDisplays.withPlaceholders(
                fetched,
                HostDisplayStore.cachedPhysicalId(activity),
                activity.getString(R.string.display_physical_primary_host),
                activity.getString(R.string.display_virtual_forced),
            )
            val current = if (saved.isHostDefault) null else HostDisplays.find(displays, saved)

            addDisplayOption(
                activity.getString(R.string.stream_enhance_host_default),
                HostDisplaySelection.HOST_DEFAULT,
                saved.isHostDefault,
            )
            for (info in displays) {
                val label = HostDisplays.displayLabel(activity, info)
                val id = HostDisplays.selectionValue(info)
                val text = if (id.isEmpty() || id == label) label else "$label\n$id"
                addDisplayOption(
                    text,
                    HostDisplaySelection(displayId = id, useVdd = HostDisplays.isVirtual(info), label = label),
                    info === current,
                )
            }
            if (!saved.isHostDefault && current == null) {
                val label = saved.label.ifBlank { saved.displayId }
                    .ifBlank { activity.getString(R.string.display_virtual_forced) }
                addDisplayOption(
                    activity.getString(R.string.stream_enhance_saved_display, label),
                    saved,
                    true,
                )
            }

            displayStatus.visibility = if (failed) View.VISIBLE else View.GONE
            if (failed) displayStatus.setText(R.string.stream_enhance_displays_unavailable)
        }

        Thread {
            var failed = false
            val fetched = try {
                fetchDisplays()
            } catch (_: Exception) {
                failed = true
                emptyList()
            }
            HostDisplays.firstPhysical(fetched)?.let { HostDisplayStore.cachePhysicalId(activity, it.deviceId) }
            Handler(Looper.getMainLooper()).post {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    buildDisplayOptions(fetched, failed || fetched.isEmpty())
                }
            }
        }.start()

        val builder = OverlayAlertDialog.Builder(activity)
            .setTitle(R.string.game_menu_stream_enhance)
            .setView(view)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                prefs.edit()
                    .putBoolean(ROTATION_SYNC, rotationSync.isChecked)
                    .putBoolean(SUPPRESS_VIDEO, suppressVideo.isChecked)
                    .putBoolean(FORCE_RESUME, forceResume.isChecked)
                    .apply()

                // In a stream a changed host display reconnects now; elsewhere it waits for the next stream.
                val reconnecting = if (game != null) {
                    game.applyHostDisplaySelection(selection)
                } else {
                    HostDisplayStore.save(prefs, selection)
                    false
                }
                AppToast.makeText(
                    activity,
                    if (reconnecting) R.string.stream_enhance_switching else R.string.game_menu_stream_enhance_saved,
                    AppToast.LENGTH_SHORT
                ).show()
            }
        if (game != null) {
            builder.setNeutralButton(R.string.game_menu_sync_rotation_now) { _, _ ->
                prefs.edit().putBoolean(ROTATION_SYNC, true).apply()
                game.syncCurrentStreamRotation()
            }
        }
        builder.show()
    }
}
