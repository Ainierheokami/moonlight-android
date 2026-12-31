package com.limelight.heokami

import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.preference.PreferenceManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.limelight.utils.AppToast
import com.limelight.utils.OverlayAlertDialog
import com.limelight.Game
import com.limelight.LimeLog
import com.limelight.R
import com.limelight.heokami.bitrate.AutoBitrate
import com.limelight.nvstream.NvConnection
import com.limelight.preferences.PreferenceConfiguration

/**
 * Runtime bitrate adjustment UI inspired by qiin2333/moonlight-vplus
 * BitrateCardController.kt. The slider mapping is reimplemented here and the
 * host command is routed through this project's NvConnection/NvHTTP stack.
 */
object StreamBitrateMenu {
    @JvmStatic
    fun show(game: Game, conn: NvConnection) {
        val view = LayoutInflater.from(game).inflate(R.layout.dialog_seekbar, null)
        val valueText = view.findViewById<TextView>(R.id.bitrate_value)
        val seekBar = view.findViewById<SeekBar>(R.id.bitrate_seekbar)
        seekBar.max = 59

        fun updateValue(kbps: Int) {
            valueText.text = game.getString(R.string.game_menu_current_bitrate_mbps, kbps / 1000f)
        }

        fun updateValueForProgress(progress: Int) {
            updateValue(progressToKbps(progress))
        }

        fun applyBitrate(progress: Int) {
            val bitrateKbps = progressToKbps(progress)
            LimeLog.info("Runtime bitrate UI apply requested: $bitrateKbps Kbps")
            conn.setBitrate(bitrateKbps) { success, error ->
                Handler(Looper.getMainLooper()).post {
                    if (success) {
                        PreferenceConfiguration.setDeviceBitrate(
                            game,
                            game.intent.getStringExtra(Game.EXTRA_PC_UUID),
                            game.intent.getStringExtra(Game.EXTRA_HOST),
                            bitrateKbps,
                        )
                        game.prefConfig?.bitrate = bitrateKbps
                        AppToast.makeText(game, R.string.game_menu_bitrate_applied, AppToast.LENGTH_SHORT).show()
                    } else {
                        AppToast.makeText(game, error ?: game.getString(R.string.game_menu_bitrate_failed), AppToast.LENGTH_LONG).show()
                    }
                }
            }
        }

        val currentBitrateKbps = conn.currentBitrate
        seekBar.progress = kbpsToProgress(currentBitrateKbps)
        updateValue(currentBitrateKbps)
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                updateValueForProgress(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) {
                applyBitrate(seekBar.progress)
            }
        })

        addAutoBitrate(game, conn, view as ViewGroup)

        OverlayAlertDialog.Builder(game)
            .setTitle(R.string.game_menu_adjust_bitrate)
            .setView(view)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.game_menu_bitrate_apply_now) { _, _ -> applyBitrate(seekBar.progress) }
            .show()
    }

    /** The switch, and what the automatic bitrate is doing while the dialog is open. */
    private fun addAutoBitrate(game: Game, conn: NvConnection, parent: ViewGroup) {
        val density = game.resources.displayMetrics.density
        val toggle = Switch(game).apply {
            setText(R.string.game_menu_auto_bitrate)
            setTextColor(Color.WHITE)
            textSize = 16f
            minHeight = (48 * density).toInt()
            isChecked = game.prefConfig?.autoBitrate == true
        }
        val status = TextView(game).apply {
            setTextColor(Color.LTGRAY)
            textSize = 13f
        }
        parent.addView(toggle, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        parent.addView(status, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        fun update() {
            val now = AutoBitrate.currentKbps()
            status.text = when (AutoBitrate.state) {
                AutoBitrate.State.ACTIVE -> game.getString(R.string.game_menu_auto_bitrate_now, now / 1000f, conn.currentBitrate / 1000f)
                AutoBitrate.State.CHECKING -> game.getString(R.string.game_menu_auto_bitrate_checking)
                AutoBitrate.State.UNSUPPORTED -> game.getString(R.string.auto_bitrate_unsupported)
                AutoBitrate.State.OFF -> game.getString(R.string.summary_auto_bitrate)
            }
        }
        toggle.setOnCheckedChangeListener { _, on ->
            game.prefConfig?.autoBitrate = on
            PreferenceManager.getDefaultSharedPreferences(game).edit()
                .putBoolean(PreferenceConfiguration.AUTO_BITRATE_PREF_STRING, on).apply()
            // The status line below says so when the host cannot do it.
            AutoBitrate.setEnabled(on, null)
            update()
        }
        val refresh = object : Runnable {
            override fun run() {
                update()
                status.postDelayed(this, 1_000)
            }
        }
        status.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = refresh.run()
            override fun onViewDetachedFromWindow(v: View) {
                v.removeCallbacks(refresh)
            }
        })
        update()
    }

    private fun progressToKbps(progress: Int): Int = when {
        progress <= 9 -> 500 + progress * 500
        progress <= 24 -> 5_000 + (progress - 9) * 1_000
        progress <= 39 -> 20_000 + (progress - 24) * 2_000
        progress <= 49 -> 50_000 + (progress - 39) * 5_000
        else -> 100_000 + (progress - 49) * 10_000
    }

    private fun kbpsToProgress(kbps: Int): Int =
        (0..59).minByOrNull { kotlin.math.abs(progressToKbps(it) - kbps) } ?: 0
}
