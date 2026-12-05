package com.limelight.utils

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import com.limelight.R

/**
 * App-owned progress dialog rendered in the Activity overlay.
 *
 * With [onCancel], the dialog shows a cancel button, and back on the dialog runs [onCancel] instead
 * of finishing the Activity.
 */
class SpinnerDialog private constructor(
    private val activity: Activity,
    private val title: String,
    private val message: String,
    private val finish: Boolean,
    private val onCancel: Runnable?,
) : Runnable {

    private var overlayHandle: OverlayContainer.DialogHandle? = null
    private var messageText: TextView? = null

    fun dismiss() {
        activity.runOnUiThread(this)
    }

    fun setMessage(message: String) {
        activity.runOnUiThread { messageText?.text = message }
    }

    /** Shows the dialog the first time it runs and dismisses it the next. */
    override fun run() {
        if (!OverlayManager.isUsable(activity)) {
            return
        }

        registerLifecycleCallbacks(activity)

        if (overlayHandle != null) {
            dismissInternal()
            return
        }

        val content = LayoutInflater.from(activity).inflate(R.layout.dialog_modern_spinner, null, false)
        content.findViewById<TextView>(R.id.spinnerTitleText).text = title
        messageText = content.findViewById<TextView>(R.id.spinnerMessageText).also { it.text = message }

        val backAction: Runnable? = when {
            onCancel != null -> onCancel
            finish -> Runnable {
                dismissInternal()
                activity.finish()
            }
            else -> null
        }
        if (onCancel != null) {
            content.findViewById<TextView>(R.id.spinnerCancelButton).apply {
                visibility = View.VISIBLE
                setOnClickListener { onCancel.run() }
            }
        }

        overlayHandle = OverlayManager.getInstance().showDialog(
            activity, content, 520, backAction != null, backAction,
        )
        if (overlayHandle != null) {
            synchronized(rundownDialogs) { rundownDialogs.add(this) }
        }
    }

    private fun dismissInternal() {
        val handle = overlayHandle
        overlayHandle = null
        handle?.remove()
        messageText = null
        synchronized(rundownDialogs) { rundownDialogs.remove(this) }
    }

    companion object {
        private val rundownDialogs = ArrayList<SpinnerDialog>()
        private var lifecycleCallbacksRegistered = false

        private val LIFECYCLE_LISTENER = object : OverlayManager.LifecycleListener {
            override fun onActivityResumed(activity: Activity) {}

            override fun onActivityDestroyed(activity: Activity) {
                synchronized(rundownDialogs) {
                    val iterator = rundownDialogs.iterator()
                    while (iterator.hasNext()) {
                        val dialog = iterator.next()
                        if (dialog.activity === activity) {
                            dialog.overlayHandle = null
                            dialog.messageText = null
                            iterator.remove()
                        }
                    }
                }
            }
        }

        @JvmStatic
        @JvmOverloads
        fun displayDialog(
            activity: Activity,
            title: String,
            message: String,
            finish: Boolean,
            onCancel: Runnable? = null,
        ): SpinnerDialog {
            val spinner = SpinnerDialog(activity, title, message, finish, onCancel)
            activity.runOnUiThread(spinner)
            return spinner
        }

        @JvmStatic
        fun closeDialogs(activity: Activity) {
            val dialogs = synchronized(rundownDialogs) {
                rundownDialogs.filter { it.activity === activity }.also { rundownDialogs.removeAll(it) }
            }
            for (dialog in dialogs) {
                activity.runOnUiThread { dialog.dismissInternal() }
            }
        }

        private fun registerLifecycleCallbacks(activity: Activity) {
            val overlayManager = OverlayManager.getInstance()
            overlayManager.initialize(activity)
            if (!lifecycleCallbacksRegistered) {
                overlayManager.addLifecycleListener(LIFECYCLE_LISTENER)
                lifecycleCallbacksRegistered = true
            }
        }
    }
}
