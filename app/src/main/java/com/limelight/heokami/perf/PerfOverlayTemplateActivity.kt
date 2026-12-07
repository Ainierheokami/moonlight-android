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
