package com.limelight.heokami.layout

import android.app.Activity
import android.preference.PreferenceManager
import com.limelight.R
import com.limelight.nvstream.StreamConfiguration
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.utils.AppToast
import com.limelight.utils.OverlayAlertDialog

/**
 * Picks the virtual-keyboard layout for one computer or one of its apps, from their long-press
 * menus: follow the more general setting, or one layout. Further changes are on the layouts page.
 */
object LayoutBindingDialog {
    @JvmStatic
    fun showForComputer(activity: Activity, uuid: String?, computerName: String?) =
        show(activity, uuid, computerName, StreamConfiguration.INVALID_APP_ID, null)

    @JvmStatic
    fun showForApp(activity: Activity, uuid: String?, computerName: String?, appId: Int, appName: String?) =
        show(activity, uuid, computerName, appId, appName)

    private fun show(activity: Activity, uuid: String?, computerName: String?, appId: Int, appName: String?) {
        if (uuid == null) return
        val store = LayoutProfileManager.get(activity)
        val profiles = store.list()
        val forApp = !appName.isNullOrEmpty()
        val bound = if (forApp) store.getAppBinding(uuid, appId)?.profileId else store.getComputerBinding(uuid)

        // What applies without a binding here: the computer's (for an app), else the default, else the layout in use.
        val inherited = store.get((if (forApp) store.getComputerBinding(uuid) else null) ?: store.getGlobalBinding())
        val follow = if (inherited != null) activity.getString(R.string.layout_menu_follow, inherited.name)
            else activity.getString(R.string.layout_menu_follow_last)

        val labels = (listOf(follow) + profiles.map { it.name }).toTypedArray<CharSequence>()
        val checked = profiles.indexOfFirst { it.id == bound } + 1
        OverlayAlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.layout_menu_title, if (forApp) appName else computerName ?: uuid))
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                val profile = profiles.getOrNull(which - 1)
                if (forApp) store.bindApp(uuid, appId, appName, profile?.id) else store.bindComputer(uuid, profile?.id)
                dialog.dismiss()
                val text = if (profile != null) activity.getString(R.string.layout_menu_set, profile.name) else follow
                if (profile != null && !PreferenceConfiguration.readPreferences(activity).onscreenKeyboard) {
                    offerKeyboard(activity, text)
                } else {
                    AppToast.makeText(activity, text, AppToast.LENGTH_LONG).show()
                }
            }
            .setNeutralButton(R.string.layout_menu_manage) { _, _ ->
                activity.startActivity(KeyboardLayoutActivity.intent(activity, uuid, computerName, appId, appName))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** A layout was chosen, but the keyboard it is for does not show in streams. */
    private fun offerKeyboard(activity: Activity, chosen: String) {
        OverlayAlertDialog.Builder(activity)
            .setTitle(chosen)
            .setMessage(R.string.layout_menu_keyboard_off)
            .setPositiveButton(R.string.layout_menu_keyboard_on) { _, _ ->
                PreferenceManager.getDefaultSharedPreferences(activity).edit()
                    .putBoolean(PreferenceConfiguration.ONSCREEN_KEYBOARD_PREF_STRING, true).apply()
            }
            .setNegativeButton(R.string.layout_menu_keyboard_leave, null)
            .show()
    }
}
