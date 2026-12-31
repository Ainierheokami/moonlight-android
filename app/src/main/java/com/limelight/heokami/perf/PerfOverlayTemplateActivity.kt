package com.limelight.heokami.perf

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.preference.PreferenceManager
import android.widget.EditText
import com.limelight.R
import com.limelight.heokami.ui.PageUi
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.utils.AppToast

/**
 * Editing the simplified performance overlay's template, as a page: the field keeps what was
 * typed (no tap outside throws it away), Save stores it, and back with unsaved changes warns once.
 */
class PerfOverlayTemplateActivity : Activity() {
    private lateinit var ui: PageUi
    private lateinit var input: EditText
    private lateinit var saved: String
    private var leaveArmedAt = 0L

    private val defaultTemplate: String get() = getString(R.string.default_template_simple_perf_overlay)

    @Suppress("DEPRECATION")
    private val prefs get() = PreferenceManager.getDefaultSharedPreferences(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        saved = prefs.getString(PreferenceConfiguration.EDITTEXT_SIMPLE_PERF_OVERLAY_PREF_STRING, defaultTemplate) ?: defaultTemplate
        ui = PageUi(this)
        // A short title: a long one pushes everything else out of the toolbar.
        val page = ui.page(getString(R.string.perf_template_page_title), getString(R.string.title_simple_perf_overlay_template))
        val panel = ui.panel(page.content)
        input = ui.field(panel, getString(R.string.perf_template_page_title),
            getString(R.string.hint_simple_perf_overlay_template), saved, multiLine = true, firstInPanel = true)
        if (savedInstanceState != null) savedInstanceState.getString(STATE_TEXT)?.let { input.setText(it) }
        buildPreview(page.content)
        ui.button(panel, getString(R.string.perf_template_save), PageUi.ButtonStyle.PRIMARY) { save() }
        ui.button(panel, getString(R.string.perf_template_restore_default), PageUi.ButtonStyle.SECONDARY, topMarginDp = 8) {
            input.setText(defaultTemplate)
        }
        ui.helper(page.content, getString(R.string.instruction_text_simple_perf_overlay, defaultTemplate))
        setContentView(page.root)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TEXT, input.text.toString())
    }

    // ---- Preview: the template with sample values, styled like the overlay on a stream ----

    private lateinit var previewText: android.widget.TextView
    private var sample = 0
    private lateinit var monoSwitch: android.widget.Switch

    private fun buildPreview(parent: android.widget.LinearLayout) {
        ui.section(parent, getString(R.string.perf_template_preview))
        val stage = android.widget.FrameLayout(this).apply {
            // A dark "stream" behind the overlay, as it would look while playing.
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF1B2735.toInt(), 0xFF3A2F4A.toInt()),
            ).apply { cornerRadius = ui.dp(12).toFloat() }
            setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
        }
        previewText = android.widget.TextView(this).apply {
            setTextColor(android.graphics.Color.WHITE)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10f)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0x55000000)
                cornerRadius = 10f
            }
            setPadding(ui.dp(4), ui.dp(2), ui.dp(4), ui.dp(2))
        }
        stage.addView(previewText, android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT))
        parent.addView(stage, android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(88)).apply { topMargin = ui.dp(8) })

        // Sample states, to see the state icons change.
        val row = ui.buttonRow(parent, topMarginDp = 8)
        val labels = listOf(R.string.perf_template_sample_good, R.string.perf_template_sample_fair, R.string.perf_template_sample_poor)
        labels.forEachIndexed { i, res ->
            ui.button(row, getString(res), if (i == sample) PageUi.ButtonStyle.PRIMARY else PageUi.ButtonStyle.SECONDARY, topMarginDp = 0) {
                sample = i
                for (j in 0 until row.childCount) {
                    val b = row.getChildAt(j) as android.widget.Button
                    val on = j == i
                    b.setBackgroundResource(if (on) R.drawable.add_pc_primary_button_background else R.drawable.modern_dialog_secondary_button_background)
                    b.setTextColor(if (on) androidx.core.content.ContextCompat.getColor(this, R.color.menu_on_accent) else ui.textPrimary)
                }
                renderPreview()
            }
        }
        ui.fitRow(row)

        // The icons' look applies at once (a setting, not part of the template text).
        val stylePanel = ui.panel(parent)
        monoSwitch = ui.switchRow(stylePanel, getString(R.string.perf_icons_monochrome),
            getString(R.string.perf_icons_monochrome_summary), PerfIcons.isMonochrome(this), firstInPanel = true)
        monoSwitch.setOnCheckedChangeListener { _, on ->
            prefs.edit().putBoolean(PerfIcons.PREF_MONOCHROME, on).apply()
            renderPreview()
        }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = renderPreview()
        })
        renderPreview()
    }

    private fun renderPreview() {
        val state = when (sample) {
            0 -> PerfIcons.State(12, 0f, PerfStatus.ROUTE_DIRECT, PerfIcons.MIC_ON, 0.7f)
            1 -> PerfIcons.State(68, 0.8f, PerfStatus.ROUTE_RELAY, PerfIcons.MIC_ON, 0.35f)
            else -> PerfIcons.State(160, 6.5f, PerfStatus.ROUTE_RELAY, PerfIcons.MIC_MUTED)
        }
        val mono = ::monoSwitch.isInitialized && monoSwitch.isChecked
        val (rtt, loss, route, mic) = state
        val data = mapOf(
            "@data1" to "59.94", "@data2" to "HEVC", "@data3" to "${rtt}ms", "@data4" to "1.2/3.4",
            "@data5" to String.format(java.util.Locale.getDefault(), "%.2f%%", loss),
            "@data6" to "6.21MB/s", "@data7" to "0.02MB/s", "@data8" to "0.03MB/s", "@data9" to "0.01MB/s",
            "@data10" to "6.27MB/s", "@data11" to "6.30MB/s", "@data12" to "0.05MB/s", "@data13" to "2560x1440",
            "@data14" to if (route == PerfStatus.ROUTE_DIRECT) "Direct·UDP" else "Relay·TCP", "@data15" to "${rtt - 2}ms",
            "@data16" to "6.40MB/s", "@data17" to "1.04", "@data18" to if (route == PerfStatus.ROUTE_DIRECT) "UDP" else "TCP",
            "@data19" to "HDR10+",
        )
        val flags = mutableSetOf(com.limelight.heokami.TemplateRenderer.FLAG_EASYTIER, com.limelight.heokami.TemplateRenderer.FLAG_MIC,
            com.limelight.heokami.TemplateRenderer.FLAG_HDR,
            if (route == PerfStatus.ROUTE_DIRECT) com.limelight.heokami.TemplateRenderer.FLAG_DIRECT else com.limelight.heokami.TemplateRenderer.FLAG_RELAY)
        var text: CharSequence? = com.limelight.heokami.TemplateRenderer.render(input.text.toString(), data, flags)
        text = com.limelight.heokami.mic.MicLevelText.fill(text, true, mic == PerfIcons.MIC_MUTED, state.micLevel, mono)
        text = PerfIcons.apply(this, text, previewText.textSize, previewText.currentTextColor,
            state.copy(monochrome = mono))
        previewText.text = text
    }

    private fun save() {
        saved = input.text.toString()
        prefs.edit().putString(PreferenceConfiguration.EDITTEXT_SIMPLE_PERF_OVERLAY_PREF_STRING, saved).apply()
        AppToast.makeText(this, getString(R.string.perf_template_saved), AppToast.LENGTH_SHORT).show()
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val now = SystemClock.elapsedRealtime()
        if (input.text.toString() != saved && now - leaveArmedAt > LEAVE_CONFIRM_WINDOW_MS) {
            leaveArmedAt = now
            AppToast.makeText(this, getString(R.string.vkm_unsaved_back_again), AppToast.LENGTH_SHORT).show()
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private companion object {
        const val STATE_TEXT = "text"
        const val LEAVE_CONFIRM_WINDOW_MS = 3000L
    }
}
