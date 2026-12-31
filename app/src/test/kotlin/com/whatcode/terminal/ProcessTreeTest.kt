package com.whatcode.terminal

import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessTreeTest {

    @Test
    fun endsWhatTheProgramStarted() {
        val builder = ProcessBuilder("sh", "-c", "sleep 30 & sleep 30; true")
        val mark = ProcessTree.tag(builder.environment())
        val process = builder.start()
        Thread.sleep(300)
        val ended = ArrayList<Int>()

        ProcessTree.kill(mark) { pid ->
            ended.add(pid)
            Runtime.getRuntime().exec(arrayOf("kill", "-9", pid.toString())).waitFor()
        }

        assertTrue(ended.size >= 3)
        assertTrue(process.waitFor(5, TimeUnit.SECONDS))
    }

    @Test
    fun leavesOtherProgramsAlone() {
        val other = ProcessBuilder("sleep", "30").start()
        ProcessTree.kill("no such mark") { error("nothing to end") }
        assertFalse(other.waitFor(100, TimeUnit.MILLISECONDS))
        other.destroy()
    }
}
