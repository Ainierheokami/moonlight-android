package com.limelight.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class UpdateMirrorTest {
    @Test
    fun customAddressesBecomePrefixes() {
        assertEquals("https://gh-proxy.org/", UpdateMirror.normalize(" https://gh-proxy.org "))
        assertEquals("https://gh-proxy.org/", UpdateMirror.normalize("gh-proxy.org//"))
        assertEquals("https://example.com:8443/gh/", UpdateMirror.normalize("https://example.com:8443/gh"))
    }

    @Test
    fun onlyPlainHttpsAddressesCount() {
        for (bad in listOf(null, "", "  ", "http://gh-proxy.org/", "ftp://x.org", "https://", "https://a b/",
            "https://user@x.org/", "https://x.org/?u=", "https://x.org/#a")) {
            assertNull(bad, UpdateMirror.normalize(bad))
        }
    }

    @Test
    fun aMirrorsChecksumIsNotTrustedAndItsLinksMustBeOurs() {
        fun info(url: String) = UpdateChecker.ReleaseInfo("1", "https://github.com/Ainierheokami/moonlight-android/releases/tag/v1",
            url, "a.apk", null, null, false, "ab".repeat(32))
        assertNull(UpdateChecker.fromMirror(info("https://github.com/Ainierheokami/moonlight-android/releases/download/v1/a.apk")).apkSha256)
        assertThrows(IllegalArgumentException::class.java) {
            UpdateChecker.fromMirror(info("https://github.com/someone/moonlight-android/releases/download/v1/a.apk"))
        }
    }

    @Test
    fun readsGitHubsChecksum() {
        fun json(digest: String) = """{"html_url":"https://github.com/x","assets":[{"name":"Moonlight-12.1-heokami-20261222.1435-release.apk",
            "browser_download_url":"https://github.com/x.apk"$digest}]}"""
        assertEquals("0e".repeat(32), UpdateChecker.parseRelease(json(""","digest":"sha256:${"0e".repeat(32)}""""), false).apkSha256)
        assertNull(UpdateChecker.parseRelease(json(""), false).apkSha256)
        assertNull(UpdateChecker.parseRelease(json(""","digest":null"""), false).apkSha256)
    }

    @Test
    fun hashesAFile() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", UpdateDownloads.sha256("abc".byteInputStream()))
    }
}
