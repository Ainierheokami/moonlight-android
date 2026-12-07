package com.limelight.heokami.ds5

import android.hardware.input.InputManager
import android.hardware.lights.Light
import android.hardware.lights.LightState
import android.hardware.lights.LightsManager
import android.hardware.lights.LightsRequest
import android.os.Build
import android.view.InputDevice
import androidx.annotation.RequiresApi

/**
 * What one controller's lights should show: the host's RGB colour, the lightbar brightness and
 * the player number from Foundation Sunshine's DualSense extension. A lights session request
 * replaces everything the session asked for before, so every change sends the whole state.
 */
class Ds5Lights {
    private var rgb: Int? = null
    private var brightness = 0
    private var player = 0

    fun setColor(argb: Int) { rgb = argb }

    /** Takes the fields of a 0x5515 body; true when something visible changed. */
    fun take(f: Ds5Output.Fields): Boolean {
        var changed = false
        if (f.has(Ds5Output.LIGHTBAR_BRIGHTNESS) && f.lightbarBrightness != brightness) {
            brightness = f.lightbarBrightness
            changed = rgb != null
        }
        if (f.has(Ds5Output.PLAYER_LEDS)) {
            val number = Ds5Output.playerNumber(f.playerLeds)
            if (number != player) {
                player = number
                changed = true
            }
        }
        return changed
    }

    @RequiresApi(Build.VERSION_CODES.S)
    fun apply(device: InputDevice, session: LightsManager.LightsSession) {
        val builder = LightsRequest.Builder()
        var any = false
        for (light in device.lightsManager.lights) {
            val color = rgb
            if (light.hasRgbControl() && color != null) {
                builder.addLight(light, LightState.Builder().setColor(Ds5Output.applyBrightness(color, brightness)).build())
                any = true
            } else if (light.type == Light.LIGHT_TYPE_PLAYER_ID && player > 0) {
                builder.addLight(light, LightState.Builder().setPlayerId(player).build())
                any = true
            }
        }
        if (any) session.requestLights(builder.build())
    }
}
