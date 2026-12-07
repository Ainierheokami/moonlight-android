package com.limelight.heokami.menu

import android.app.Activity
import android.graphics.RectF
import com.limelight.R
import com.limelight.heokami.GameMenuHost
import com.limelight.portal.PortalConfig
import com.limelight.portal.PortalManagerView
import com.limelight.utils.AppToast
import com.limelight.utils.OverlayAlertDialog

/**
 * The in-stream menu's portal actions: turn portals on or off, add one, cycle the edit mode, and
 * manage each portal. Moved out of GameMenuFragment; [hideMenu] closes the menu first.
 */
class PortalMenu(
    private val activity: Activity,
    private val host: GameMenuHost,
    private val hideMenu: Runnable,
) {
    private fun manager(): PortalManagerView? = host.portalManagerView

    private fun notify(resId: Int, vararg args: Any) = host.postNotification(activity.getString(resId, *args), 2000)

    private fun managerMissing() =
        AppToast.makeText(activity, activity.getString(R.string.portal_manager_null), AppToast.LENGTH_SHORT).show()

    fun toggle() {
        hideMenu.run()
        val manager = manager() ?: return managerMissing()
        val enabled = manager.togglePortalsEnabled()
        notify(if (enabled) R.string.game_menu_portal_enable else R.string.game_menu_portal_disable)
    }

    fun add() {
        hideMenu.run()
        val manager = manager() ?: return managerMissing()
        val config = PortalConfig().apply {
            id = manager.generateNewId()
            srcRect = RectF(0.2f, 0.2f, 0.4f, 0.4f)
            dstRect = defaultTargetRect()
            enabled = true
            name = activity.getString(R.string.portal_default_name, id)
        }
        if (!manager.arePortalsEnabled()) manager.setPortalsEnabled(true)
        manager.addPortal(config)
        manager.setPortalEditingMode(config.id, 1)
        notify(R.string.portal_added_adjust_source)
    }

    /** Top right of the stream, a square of about a fifth of its short side. */
    private fun defaultTargetRect(): RectF {
        val streamView = host.streamView
        val metrics = activity.resources.displayMetrics
        val width = streamView?.width?.takeIf { it > 0 } ?: metrics.widthPixels
        val height = streamView?.height?.takeIf { it > 0 } ?: metrics.heightPixels
        val location = IntArray(2)
        streamView?.getLocationOnScreen(location)
        val size = maxOf(160f, minOf(width, height) * 0.22f)
        val margin = maxOf(24f, minOf(width, height) * 0.04f)
        val left = location[0] + width - size - margin
        val top = location[1] + margin
        return RectF(left, top, left + size, top + size)
    }

    /** Not editing → source → target → not editing. */
    fun toggleEditMode() {
        hideMenu.run()
        val manager = manager() ?: return
        if (manager.portalCount == 0) {
            notify(R.string.portal_add_first)
            return
        }
        val nextMode = when (manager.currentEditMode) { 0 -> 1; 1 -> 2; else -> 0 }
        manager.setEditingMode(nextMode)
        notify(when (nextMode) {
            1 -> R.string.game_menu_portal_edit_source
            2 -> R.string.game_menu_portal_edit_target
            else -> R.string.game_menu_portal_exit_edit
        })
    }

    fun showManager() {
        hideMenu.run()
        val manager = manager() ?: return managerMissing()
        val portals = manager.portalConfigsSnapshot
        if (portals.isEmpty()) {
            OverlayAlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.portal_manage_title))
                .setMessage(activity.getString(R.string.portal_none_message))
                .setPositiveButton(activity.getString(R.string.portal_add_full)) { _, _ -> add() }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            return
        }
        val items = portals.map { config ->
            val mode = if (config.editing) {
                activity.getString(if (config.editMode == 1) R.string.portal_edit_source else R.string.portal_edit_target)
            } else activity.getString(R.string.portal_not_editing)
            config.name + " · " + activity.getString(if (config.enabled) R.string.portal_on else R.string.portal_off) + " · " + mode
        }.toTypedArray()
        OverlayAlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.portal_manage_title))
            .setItems(items) { _, which -> showActions(portals[which].id) }
            .setPositiveButton(activity.getString(R.string.portal_add_short)) { _, _ -> add() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showActions(portalId: Int) {
        val manager = manager() ?: return
        val selected = manager.portalConfigsSnapshot.firstOrNull { it.id == portalId }
        if (selected == null) {
            notify(R.string.portal_gone)
            return
        }
        val actions = arrayOf(
            activity.getString(R.string.portal_edit_source),
            activity.getString(R.string.portal_edit_target),
            activity.getString(if (selected.enabled) R.string.portal_action_disable else R.string.portal_action_enable),
            activity.getString(R.string.portal_action_duplicate),
            activity.getString(R.string.portal_action_delete),
        )
        OverlayAlertDialog.Builder(activity)
            .setTitle(selected.name)
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> {
                        manager.setPortalEditingMode(portalId, 1)
                        notify(R.string.portal_editing_source)
                    }
                    1 -> {
                        manager.setPortalEditingMode(portalId, 2)
                        notify(R.string.portal_editing_target)
                    }
                    2 -> {
                        manager.setPortalEnabled(portalId, !selected.enabled)
                        notify(if (selected.enabled) R.string.portal_disabled_toast else R.string.portal_enabled_toast)
                    }
                    3 -> manager.duplicatePortal(portalId)?.let { duplicate ->
                        manager.setPortalEditingMode(duplicate.id, 2)
                        notify(R.string.portal_duplicated_toast)
                    }
                    4 -> confirmDelete(portalId, selected.name)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmDelete(portalId: Int, portalName: String?) {
        val manager = manager() ?: return
        OverlayAlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.portal_action_delete))
            .setMessage(activity.getString(R.string.portal_confirm_delete, portalName))
            .setPositiveButton(activity.getString(R.string.portal_delete)) { _, _ ->
                manager.removePortal(portalId)
                notify(R.string.portal_deleted_toast)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
