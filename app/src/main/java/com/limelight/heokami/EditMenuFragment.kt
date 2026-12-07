package com.limelight.heokami

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.app.Fragment
import android.os.Bundle
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.limelight.Game
import com.limelight.R
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboard

/**
 * The on-screen keyboard's edit menu: a panel sliding in from the right with the editor's
 * actions, and undo / redo / leave editing at the bottom.
 */
class EditMenuFragment : Fragment() {
    private var game: Game? = null
    private var vk: VirtualKeyboard? = null
    private lateinit var menuPanel: View

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    @Deprecated("Deprecated in Java")
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val root = inflater.inflate(R.layout.game_menu_overlay, container, false)
        menuPanel = root.findViewById(R.id.menu_panel)
        val backgroundView = root.findViewById<View>(R.id.menu_background)
        val mainScroll = root.findViewById<View>(R.id.main_scroll)
        val bottomRow = root.findViewById<View>(R.id.bottom_action_row)
        val closeButton = root.findViewById<View>(R.id.btn_close_menu)

        // The shared menu layout's header: show this menu's title.
        (closeButton?.parent as? ViewGroup)?.let { header ->
            for (i in 0 until header.childCount) {
                val child = header.getChildAt(i)
                if (child is TextView) {
                    child.text = getString(R.string.virtual_keyboard_menu_title)
                    break
                }
            }
        }

        val game = this.game
        val activeVk = game?.virtualKeyboard
        if (activeVk == null) {
            game?.postNotification(game.getString(R.string.vk_not_ready), 2000)
            EditMenu.setMenuShowing(false)
            return root
        }
        vk = activeVk

        if (mainScroll is ScrollView) {
            val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            mainScroll.removeAllViews()
            mainScroll.addView(content)
            content.addView(TextView(activity).apply {
                text = getString(R.string.virtual_keyboard_menu_set_button_title)
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 18f
                setPadding(dp(16), dp(16), dp(16), dp(8))
            })
            val menu = VirtualKeyboardMenu(activity, activeVk)
            menu.setGameView(game)
            val gridLines = getString(R.string.menu_title_grid_lines)
            content.addView(menuButton(gridLines) { menu.showGridLinesDialog() })
            for ((label, action) in menu.createActionMap()) {
                if (label == gridLines) continue
                content.addView(menuButton(label) { action() })
            }
        }

        // Fixed at the bottom: undo, redo, leave editing.
        if (bottomRow is LinearLayout) {
            bottomRow.removeAllViews()
            bottomRow.orientation = LinearLayout.HORIZONTAL
            bottomRow.addView(bottomButton(getString(R.string.virtual_keyboard_menu_quash_history)) { activeVk.quashHistory() })
            bottomRow.addView(bottomButton(getString(R.string.virtual_keyboard_menu_forward_history)) { activeVk.forwardHistory() })
            val exit = bottomButton(getString(R.string.virtual_keyboard_menu_exit_edit)) {
                activeVk.exitEditMode()
                hideMenuWithAnimation()
            }
            exit.setBackgroundResource(R.drawable.button_background_red_dark)
            (exit.layoutParams as LinearLayout.LayoutParams).marginEnd = 0   // the last button gets the room
            bottomRow.addView(exit)
        }

        backgroundView.setOnClickListener { hideMenuWithAnimation() }
        closeButton?.setOnClickListener { hideMenuWithAnimation() }

        val panelWidth = minOf(resources.displayMetrics.widthPixels / 3, dp(400))
        menuPanel.layoutParams = menuPanel.layoutParams.apply { width = panelWidth }
        menuPanel.visibility = View.VISIBLE
        menuPanel.translationX = panelWidth.toFloat()
        showMenuWithAnimation()
        return root
    }

    private fun menuButton(label: String, action: () -> Unit): Button = Button(activity).apply {
        text = label
        isAllCaps = false
        setBackgroundResource(R.drawable.button_background_dark)
        setTextColor(0xFFFFFFFF.toInt())
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { bottomMargin = dp(8) }
        setPadding(dp(16), paddingTop, dp(16), paddingBottom)
        setOnClickListener { action() }
    }

    private fun bottomButton(label: String, action: () -> Unit): Button = Button(activity).apply {
        text = label
        isAllCaps = false
        setBackgroundResource(R.drawable.button_background_dark)
        setTextColor(0xFFFFFFFF.toInt())
        layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8) }
        // One line even when there is room to wrap.
        isSingleLine = true
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setOnClickListener { action() }
    }

    private fun showMenuWithAnimation() {
        ObjectAnimator.ofFloat(menuPanel, "translationX", menuPanel.translationX, 0f).apply {
            duration = ANIMATION_DURATION
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
        EditMenu.setMenuShowing(true)
    }

    fun hideMenuWithAnimation() {
        ObjectAnimator.ofFloat(menuPanel, "translationX", menuPanel.translationX, menuPanel.width.toFloat()).apply {
            duration = ANIMATION_DURATION
            interpolator = AccelerateDecelerateInterpolator()
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    @Suppress("DEPRECATION")
                    fragmentManager?.beginTransaction()?.remove(this@EditMenuFragment)?.commitAllowingStateLoss()
                    EditMenu.setMenuShowing(false)
                    game?.updateSystemGestureExclusion(true)
                }
            })
            start()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onDestroyView() {
        super.onDestroyView()
        EditMenu.setMenuShowing(false)
        game?.updateSystemGestureExclusion(true)
    }

    companion object {
        const val TAG = "EditMenu"
        private const val ANIMATION_DURATION = 300L

        @JvmStatic
        fun newInstance(game: Game, vk: VirtualKeyboard): EditMenuFragment =
            EditMenuFragment().apply {
                this.game = game
                this.vk = vk
            }
    }
}
