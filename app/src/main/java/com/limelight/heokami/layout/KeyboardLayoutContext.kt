package com.limelight.heokami.layout

/**
 * What is being streamed when the layout page is opened from a stream, so a layout can be bound
 * to "this computer" / "this app", and how to rebuild the keyboard after the active layout changed.
 */
class KeyboardLayoutContext(
    @JvmField val computerUuid: String?,
    @JvmField val computerName: String?,
    @JvmField val appId: Int,
    @JvmField val appName: String?,
    @JvmField val onLayoutChanged: Runnable,
)
