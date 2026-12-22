package com.limelight.heokami.reconnect

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Finds the best address that answers without waiting out the dead ones: asks the first alone for
 * [headStartMs] (it nearly always answers), then all the others at once. Once some address
 * answered, better ones (earlier in the list) get [graceMs] more.
 */
class AddressRace<T>(
    private val headStartMs: Long,
    private val graceMs: Long,
    private val timeoutMs: Long,
    private val answers: (T) -> Boolean,
) {
    private class Answer(val index: Int, val ok: Boolean)

    /**
     * The best of [first] and [others] (asked for only when needed, best first) that answers, or
     * null. [onSlow] runs when [first] did not answer in time and the others are being asked.
     */
    fun run(first: T, cancelled: () -> Boolean, onSlow: () -> Unit, others: () -> List<T>): T? {
        val answered = LinkedBlockingQueue<Answer>()
        fun ask(index: Int, address: T) {
            Thread({
                answered.add(Answer(index, try { answers(address) } catch (e: Exception) { false }))
            }, "Address probe $index").apply { isDaemon = true }.start()
        }
        val start = now()
        ask(0, first)
        val early = poll(answered, start + headStartMs, cancelled)
        if (early?.ok == true) return first
        if (cancelled()) return null

        onSlow()
        val all = listOf(first) + others()
        val results = arrayOfNulls<Boolean>(all.size)
        if (early != null) results[0] = false
        for (i in 1 until all.size) ask(i, all[i])
        var deadline = now() + timeoutMs
        var graceStarted = false
        while (true) {
            // Known best: everything before it said no.
            val open = results.indexOfFirst { it != false }
            if (open < 0) return null
            if (results[open] == true) return all[open]
            val answer = poll(answered, deadline, cancelled) ?: break
            results[answer.index] = answer.ok
            if (answer.ok && !graceStarted) {
                graceStarted = true
                deadline = minOf(deadline, now() + graceMs)
            }
        }
        if (cancelled()) return null
        return results.indexOfFirst { it == true }.takeIf { it >= 0 }?.let { all[it] }
    }

    /** The next answer before [deadline]; wakes up now and then to notice a cancel. */
    private fun poll(queue: LinkedBlockingQueue<Answer>, deadline: Long, cancelled: () -> Boolean): Answer? {
        while (!cancelled()) {
            val left = deadline - now()
            if (left <= 0) return queue.poll()
            queue.poll(minOf(left, 100L), TimeUnit.MILLISECONDS)?.let { return it }
        }
        return null
    }

    private fun now() = System.nanoTime() / 1_000_000
}
