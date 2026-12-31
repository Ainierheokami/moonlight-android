package com.limelight.heokami

import org.junit.Assert.assertEquals
import org.junit.Test

class TemplateRendererTest {
    private val data = mapOf("@data1" to "60", "@data14" to "直连", "@data15" to "12ms")

    @Test
    fun optionalPartsFollowTheFlags() {
        val template = "FPS:@data1{et: ET:@data14 @data15}{!et: LAN}"
        assertEquals("FPS:60 ET:直连 12ms", TemplateRenderer.render(template, data, setOf("et", "direct")))
        assertEquals("FPS:60 LAN", TemplateRenderer.render(template, data, emptySet()))
    }

    @Test
    fun routeFlags() {
        val template = "{direct:D}{relay:R}"
        assertEquals("D", TemplateRenderer.render(template, data, setOf("et", "direct")))
        assertEquals("R", TemplateRenderer.render(template, data, setOf("et", "relay")))
        assertEquals("", TemplateRenderer.render(template, data, emptySet()))
    }

    @Test
    fun unknownBracesAndLongerPlaceholdersStay() {
        assertEquals("{x:y} 直连", TemplateRenderer.render("{x:y} @data14", data, emptySet()))
        assertEquals("60", TemplateRenderer.render("@data1", data))
    }

    @Test
    fun hdrPart() {
        val hdr = mapOf("@data1" to "60", "@data19" to "HDR10+")
        assertEquals("60 HDR10+", TemplateRenderer.render("@data1{hdr: @data19}", hdr, setOf("hdr")))
        assertEquals("60", TemplateRenderer.render("@data1{hdr: @data19}", hdr, emptySet()))
    }
}
