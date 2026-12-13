package com.limelight.heokami.input

import org.junit.Assert.assertEquals
import org.junit.Test

class HostTextDiffTest {
    /** Replays the final texts a keyboard shows and returns what the host ends up with. */
    private fun host(vararg steps: String): String {
        val host = StringBuilder()
        var sent = ""
        for (now in steps) {
            val diff = HostTextDiff.between(sent, now)
            repeat(diff.erase) { host.delete(host.offsetByCodePoints(host.length, -1), host.length) }
            host.append(diff.type)
            sent = now
        }
        return host.toString()
    }

    @Test
    fun voiceInputThatCommitsAndRewritesTypesItOnce() {
        assertEquals("你好世界。", host("你好", "你好世", "你好世界", "你好世界。"))
    }

    @Test
    fun aRewrittenWordIsErasedFirst() {
        assertEquals(HostTextDiff(2, "he"), HostTextDiff.between("teh", "the"))
        assertEquals("我们去吃饭", host("我们", "我们区", "我们去吃饭"))
    }

    @Test
    fun takingTextBackErasesIt() {
        assertEquals(HostTextDiff(3, ""), HostTextDiff.between("hello", "he"))
        assertEquals(HostTextDiff(0, ""), HostTextDiff.between("same", "same"))
    }

    @Test
    fun anEmojiIsOneBackspaceAndNeverSplit() {
        assertEquals(HostTextDiff(1, ""), HostTextDiff.between("a😀", "a"))
        // Same high surrogate, different low one: the whole emoji is replaced.
        assertEquals(HostTextDiff(1, "😁"), HostTextDiff.between("😀", "😁"))
        assertEquals("ok😁", host("ok😀", "ok😁"))
    }
}
