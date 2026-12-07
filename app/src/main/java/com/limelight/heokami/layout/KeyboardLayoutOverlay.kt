package com.limelight.heokami.layout

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout

/**
 * Shows [KeyboardLayoutPage] over the stream, inside the stream's own window, so the stream
 * keeps running underneath (an Activity on top would pause it). The stream Activity forwards
 * back presses and picker results here.
 */
object KeyboardLayoutOverlay {
    private class Frame(context: Context) : FrameLayout(context) {
        lateinit var page: KeyboardLayoutPage
    }

    @JvmStatic
    @JvmOverloads
    fun show(activity: Activity, stream: KeyboardLayoutContext?, openNew: Boolean = false) {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        find(activity)?.let { content.removeView(it) }

        val frame = Frame(activity).apply {
            isClickable = true      // nothing below the page gets the touches
            isFocusable = true
            setBackgroundColor(0xFF000000.toInt())
        }
        frame.page = KeyboardLayoutPage(activity, stream, object : KeyboardLayoutPage.Host {
            override fun close() = hide(activity)
            override fun startForResult(intent: Intent, requestCode: Int) = activity.startActivityForResult(intent, requestCode)
        })
        frame.addView(frame.page.root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // The stream window does not resize for the keyboard: keep inputs above it.
            frame.setOnApplyWindowInsetsListener { view, insets ->
                val ime = insets.getInsets(WindowInsets.Type.ime()).bottom
                val bars = insets.getInsets(WindowInsets.Type.systemBars()).bottom
                view.setPadding(0, 0, 0, maxOf(0, ime - bars))
                insets
            }
        }
        content.addView(frame, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.requestApplyInsets()
        if (openNew) frame.page.openNewPanel()
    }

    @JvmStatic
    fun isShowing(activity: Activity): Boolean = find(activity) != null

    @JvmStatic
    fun hide(activity: Activity) {
        val frame = find(activity) ?: return
        val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(frame.windowToken, 0)
        (frame.parent as? ViewGroup)?.removeView(frame)
    }

    /** Back while the page is open: closes an open panel, or the page. False if it is not open. */
    @JvmStatic
    fun onBackPressed(activity: Activity): Boolean {
        val frame = find(activity) ?: return false
        if (!frame.page.onBackPressed()) hide(activity)
        return true
    }

    @JvmStatic
    fun onActivityResult(activity: Activity, requestCode: Int, resultCode: Int, data: Intent?): Boolean =
        find(activity)?.page?.onActivityResult(requestCode, resultCode, data) ?: false

    private fun find(activity: Activity): Frame? {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return null
        for (i in content.childCount - 1 downTo 0) {
            val child: View = content.getChildAt(i)
            if (child is Frame) return child
        }
        return null
    }
}
