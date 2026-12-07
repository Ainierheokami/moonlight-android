package com.limelight.heokami.editor.canvas

import android.view.ViewGroup
import android.widget.FrameLayout
import com.limelight.Game
import com.limelight.R
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboard
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardElement
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardElementFactory
import com.limelight.heokami.EditMenu
import com.limelight.heokami.VirtualKeyboardMenu
import com.limelight.heokami.editor.ButtonEditor
import com.limelight.heokami.layout.KeyboardLayoutOverlay

/**
 * The on-screen button editor while edit mode is on: the toolbar, the selected button's frame
 * and its action bubble. Buttons keep their own drag-to-move; this adds selection, corner
 * resizing, settings / copy / delete next to the button, and free-spot placement for new ones.
 */
class EditSession(private val game: Game, private val vk: VirtualKeyboard, private val container: FrameLayout) {
    private val toolbar = EditToolbar(game)
    private val overlay = SelectionOverlay(game) { resized -> afterChange(resized) }
    private val bubble = SelectionBubble(game)
    private var groupButton: android.widget.TextView? = null
    private var started = false

    val selected: VirtualKeyboardElement? get() = overlay.element

    init {
        toolbar.action(str(R.string.vke_add)) { ButtonEditor(game, vk, null, game).show() }
        toolbar.divider()
        toolbar.action(str(R.string.vke_undo)) { select(null); vk.quashHistory() }
        toolbar.action(str(R.string.vke_redo)) { select(null); vk.forwardHistory() }
        toolbar.divider()
        toolbar.action(str(R.string.vke_grid)) {
            VirtualKeyboardMenu(game, vk).apply { setGameView(game) }.showGridLinesDialog()
        }
        groupButton = toolbar.action(str(R.string.vke_group), EditToolbar.Style.TOGGLE) { view ->
            vk.groupMove = !vk.groupMove
            toolbar.setToggle(view, vk.groupMove)
        }
        toolbar.action(str(R.string.vke_layouts)) { KeyboardLayoutOverlay.show(game, game.createKeyboardLayoutContext()) }
        toolbar.action(str(R.string.vke_more)) { EditMenu(game, vk) }
        toolbar.action("⇅") { toolbar.placeIn(root(), !toolbar.atBottom) }
        toolbar.divider()
        toolbar.action(str(R.string.vke_done), EditToolbar.Style.PRIMARY) { vk.exitEditMode() }

        bubble.addAction(str(R.string.vke_settings)) { selected?.let { ButtonEditor(game, vk, it, null).show() } }
        bubble.addAction(str(R.string.vke_copy)) { selected?.let { VirtualKeyboardElementFactory.copyButton(vk, it, game) } }
        bubble.addAction(str(R.string.vke_delete), danger = true) { deleteSelected() }
        overlay.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateBubble() }
    }

    fun start() {
        if (started) return
        started = true
        toolbar.placeIn(root(), toolbar.atBottom)
        groupButton?.let { toolbar.setToggle(it, vk.groupMove) }
        container.addView(overlay, FrameLayout.LayoutParams(0, 0))
        container.addView(bubble, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        select(null)
    }

    fun stop() {
        if (!started) return
        started = false
        select(null)
        (toolbar.parent as? ViewGroup)?.removeView(toolbar)
        container.removeView(overlay)
        container.removeView(bubble)
    }

    /** Selects a button (or none): frame, bubble and the toolbar hint follow. */
    fun select(element: VirtualKeyboardElement?) {
        if (!started) return
        overlay.attach(element)
        if (element == null) {
            bubble.hide()
            toolbar.setHint(str(R.string.vke_hint))
        } else {
            toolbar.setHint(null)
            overlay.bringToFront()
            bubble.bringToFront()
            updateBubble()
        }
    }

    /** Selects by id once the current layout pass is over (the views may be rebuilt meanwhile). */
    fun selectLater(id: Int) {
        if (!started) return
        container.post { vk.getElementByElementId(id)?.let { select(it) } }
    }

    /** A button was touched in edit mode. */
    fun onElementPressed(element: VirtualKeyboardElement) {
        if (selected !== element) select(element)
    }

    fun onElementReleased(element: VirtualKeyboardElement) {
        if (selected === element) {
            overlay.place()
            updateBubble()
        }
    }

    /** A button the user just added or copied: put it in a free spot and select it. */
    fun onElementCreated(element: VirtualKeyboardElement, nearLeft: Int, nearTop: Int) {
        if (!started) return
        val box = SelectionOverlay.boxOf(element)
        val avoid = vk.elements.filter { it !== element }.map { SelectionOverlay.boxOf(it) } + toolbarBox()
        val free = EditPlacement.findFree(container.width, container.height, box.width, box.height, nearLeft, nearTop, avoid)
        val lp = element.layoutParams as FrameLayout.LayoutParams
        lp.leftMargin = free.left
        lp.topMargin = free.top
        element.layoutParams = lp
        vk.addHistory()
        // By id and from the container: a save may rebuild the layout (new views) before this runs.
        val id = element.elementId
        container.post { vk.getElementByElementId(id)?.let { select(it) } }
    }

    /** The layout was rebuilt (undo, redo, a layout switch): the old views are gone. */
    fun onLayoutRebuilt() {
        if (!started) return
        if (overlay.parent == null) container.addView(overlay, FrameLayout.LayoutParams(0, 0))
        if (bubble.parent == null) container.addView(bubble, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        select(null)
    }

    /** Back in edit mode: drop the selection first, then leave editing (which saves). */
    fun onBack(): Boolean {
        if (selected != null) {
            select(null)
            return true
        }
        vk.exitEditMode()
        return true
    }

    private fun deleteSelected() {
        val element = selected ?: return
        select(null)
        vk.removeElementByElement(element)
        vk.addHistory()
        game.postNotification(str(R.string.vke_deleted), 2000)
    }

    private fun afterChange(element: VirtualKeyboardElement) {
        vk.addHistory()
        if (selected === element) updateBubble()
    }

    private fun updateBubble() {
        val element = selected ?: return
        val name = element.text?.takeIf { it.isNotBlank() } ?: element.buttonType.name
        bubble.showFor(name, SelectionOverlay.boxOf(element), container.width, container.height)
    }

    private fun toolbarBox(): EditPlacement.Box {
        val h = (toolbar.height.takeIf { it > 0 } ?: (60 * game.resources.displayMetrics.density).toInt())
        val top = if (toolbar.atBottom) container.height - h else 0
        return EditPlacement.Box(0, top, container.width, h)
    }

    private fun root(): FrameLayout = game.findViewById(android.R.id.content)

    private fun str(id: Int) = game.getString(id)
}
