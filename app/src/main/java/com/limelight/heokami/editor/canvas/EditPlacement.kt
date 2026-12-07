package com.limelight.heokami.editor.canvas

/** Where a new or copied button goes: the first free spot, so it never lands on another one. */
object EditPlacement {
    data class Box(val left: Int, val top: Int, val width: Int, val height: Int) {
        val right get() = left + width
        val bottom get() = top + height
        fun overlaps(o: Box, gap: Int) =
            left < o.right + gap && o.left < right + gap && top < o.bottom + gap && o.top < bottom + gap
    }

    /**
     * A free top-left corner for a [width]×[height] button on a [screenW]×[screenH] screen.
     * Candidates are tried from [preferLeft],[preferTop] outwards in rings of one button step, so
     * the result stays close to where it was wanted; [avoid] holds the buttons and the toolbar.
     * When the screen is full, the preferred spot is returned (clamped to the screen).
     */
    fun findFree(
        screenW: Int, screenH: Int, width: Int, height: Int,
        preferLeft: Int, preferTop: Int, avoid: List<Box>, gap: Int = 8,
    ): Box {
        val maxLeft = (screenW - width).coerceAtLeast(0)
        val maxTop = (screenH - height).coerceAtLeast(0)
        val startLeft = preferLeft.coerceIn(0, maxLeft)
        val startTop = preferTop.coerceIn(0, maxTop)
        val stepX = width + gap
        val stepY = height + gap
        val rings = maxOf(screenW / stepX.coerceAtLeast(1), screenH / stepY.coerceAtLeast(1)) + 1
        for (ring in 0..rings) {
            for (dy in -ring..ring) {
                for (dx in -ring..ring) {
                    if (maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != ring) continue
                    val left = startLeft + dx * stepX
                    val top = startTop + dy * stepY
                    if (left < 0 || top < 0 || left > maxLeft || top > maxTop) continue
                    val box = Box(left, top, width, height)
                    if (avoid.none { it.overlaps(box, gap) }) return box
                }
            }
        }
        return Box(startLeft, startTop, width, height)
    }
}
