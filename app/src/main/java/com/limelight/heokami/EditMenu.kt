package com.limelight.heokami

import com.limelight.Game
import com.limelight.R
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboard

/** Opens the on-screen keyboard's edit menu (a side panel over the stream) once. */
class EditMenu(private val game: Game, private val vk: VirtualKeyboard) {
    init {
        showMenu()
    }

    private fun showMenu() {
        if (menuShowing) {
            val existing = game.fragmentManager.findFragmentByTag(EditMenuFragment.TAG)
            if (existing is EditMenuFragment && existing.isAdded) return
            menuShowing = false
        }
        menuShowing = true
        game.updateSystemGestureExclusion(false)
        game.fragmentManager
            .beginTransaction()
            // The menu container sits above the on-screen controls.
            .add(R.id.menuOverlayContainer, EditMenuFragment.newInstance(game, vk), EditMenuFragment.TAG)
            .commit()
    }

    companion object {
        private var menuShowing = false

        @JvmStatic
        fun isMenuShowing(): Boolean = menuShowing

        @JvmStatic
        fun setMenuShowing(showing: Boolean) {
            menuShowing = showing
        }
    }
}
