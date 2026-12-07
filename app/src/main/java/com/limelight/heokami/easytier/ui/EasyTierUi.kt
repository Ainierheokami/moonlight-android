package com.limelight.heokami.easytier.ui

import android.app.Activity
import com.limelight.R
import com.limelight.heokami.easytier.EasyTierRuntime
import com.limelight.heokami.ui.PageUi

/** [PageUi] plus what the EasyTier pages show about a network. */
internal class EasyTierUi(activity: Activity) : PageUi(activity) {
    /** The dot and text that describe a network's state. */
    fun networkStatus(state: EasyTierRuntime.State?): Pair<Int, String> {
        val r = context.resources
        return when {
            state == null -> R.drawable.pc_status_dot_offline to r.getString(R.string.easytier_status_stopped)
            state.phase == EasyTierRuntime.Phase.FAILED ->
                R.drawable.pc_status_dot_warning to r.getString(R.string.easytier_status_failed, state.error ?: "")
            state.phase == EasyTierRuntime.Phase.STARTING || state.status == null ->
                R.drawable.pc_status_dot_warning to r.getString(R.string.easytier_status_starting)
            state.status.virtualIp == null ->
                R.drawable.pc_status_dot_warning to r.getString(R.string.easytier_status_joining)
            else -> {
                val peers = state.status.peers.size
                R.drawable.pc_status_dot_online to r.getQuantityString(
                    R.plurals.easytier_status_connected, peers, state.status.virtualIp, peers,
                )
            }
        }
    }
}
