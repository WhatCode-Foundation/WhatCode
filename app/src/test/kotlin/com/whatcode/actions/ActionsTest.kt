package com.whatcode.actions

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionsTest {

    private class Phone(val values: Map<String, String> = emptyMap()) : ActionHost {
        val done = ArrayList<String>()
        var known: Action? = null
        override fun perform(tool: String, args: Map<String, String>): String {
            done.add(tool + " " + args.values.joinToString(","))
            return if (tool == "web") "rm -rf" else ""
        }
        override fun judge(question: String) = question == "yes?"
        override fun value(name: String) = values[name]
        override fun approved(name: String) = known?.takeIf { it.name == name }
        override fun sleep(millis: Long) = Unit
        override fun stopped() = false
    }

    private fun action(steps: String) = ActionFormat.parse("""{"name":"a","steps":$steps}""")

    @Test
    fun theFirstBranchThatHoldsRuns() {
        val phone = Phone(mapOf("battery" to "15"))
        val result = ActionRunner(phone).run(
            action(
                """[{"if":{"left":"{battery}","op":"<","right":"5"},"then":[{"do":"say","args":{"text":"a"}}],
                "elif":[{"if":{"ai":"yes?"},"then":[{"do":"say","args":{"text":"b {battery}"}}]}],
                "else":[{"do":"say","args":{"text":"c"}}]}]""",
            ),
        )
        assertTrue(result.ok)
        assertEquals(listOf("say b 15"), phone.done)
    }

    @Test
    fun outsideTextNeverReachesACommandEvenThroughAVariable() {
        val phone = Phone()
        val result = ActionRunner(phone).run(
            action("""[{"do":"web","args":{"url":"u"},"into":"x"},{"set":"y","to":"{x}"},{"do":"termux","args":{"command":"{y}"}}]"""),
        )
        assertFalse(result.ok)
        assertEquals(listOf("web u"), phone.done)
    }

    @Test
    fun loopsAndSelfCallsEnd() {
        assertFalse(ActionRunner(Phone()).run(action("""[{"while":{"left":"1","op":"=","right":"1"},"steps":[]}]""")).ok)
        val phone = Phone()
        phone.known = action("""[{"run":"a"}]""")
        assertFalse(ActionRunner(phone).run(phone.known!!).ok)
    }

    @Test
    fun writingAndReadingGiveTheSameAction() {
        val one = action("""[{"repeat":2,"steps":[{"wait":1},{"stop":true}]},{"if":{"not":{"any":[]}},"then":[]}]""")
        assertEquals(ActionFormat.write(one), ActionFormat.write(ActionFormat.parse(ActionFormat.write(one))))
    }

    @Test
    fun aChangedFileIsNoLongerApproved() {
        val dir = File.createTempFile("actions", "").apply { delete(); mkdirs() }
        try {
            val store = ActionStore(dir)
            store.save(action("[]"), approve = true)
            assertNotNull(store.approved("A"))
            File(dir, "actions").listFiles()!!.single().writeText(ActionFormat.write(action("""[{"stop":true}]""")))
            assertNull(store.approved("a"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aRoutineBecomesAnActionOfPlainRequests() {
        val made = ActionBlocks.fromRoutine("Morning", "open Gmail\n\n show my to-dos ")!!
        assertEquals(listOf("open Gmail", "show my to-dos"), ActionBlocks.requests(made))
        assertEquals(made, ActionFormat.parse(ActionFormat.write(made)))
        assertNull(ActionBlocks.fromRoutine("Empty", " \n "))
    }

    @Test
    fun otherBlocksAreNotPlainRequests() {
        assertNull(ActionBlocks.requests(action("""[{"wait":"1"}]""")))
    }

    @Test
    fun aTakenNameGetsANumber() {
        assertEquals("a 3", ActionBlocks.freeName("a") { it == "a" || it == "a 2" })
    }

    @Test
    fun aPhraseOrTheNameCallsAnAction() {
        val made = ActionFormat.parse("""{"name":"Lights","triggers":[{"type":"phrase","say":"good night"}],"steps":[]}""")
        assertTrue(ActionTriggers.said(made, "Good night."))
        assertTrue(ActionTriggers.said(made, "run lights"))
        assertFalse(ActionTriggers.said(made, "lights"))
    }

    @Test
    fun aBatteryTriggerFiresOnceAtTheCrossing() {
        val low = Trigger("battery", mapOf("below" to "20"))
        assertTrue(ActionTriggers.matches(low, "battery", mapOf("before" to "20", "level" to "19")))
        assertFalse(ActionTriggers.matches(low, "battery", mapOf("before" to "19", "level" to "18")))
    }

    @Test
    fun aBadTimeHasNoNextMoment() {
        assertNull(ActionTriggers.nextTime("25:00", "", 0))
        assertNotNull(ActionTriggers.nextTime("07:30", "mon", 0))
    }

    @Test
    fun everyTemplateIsAValidAction() {
        ActionIdeas.TEMPLATES.forEach { ActionFormat.parse(it.second) }
    }

    @Test
    fun anActionIsFoundInsideAnAnswer() {
        assertEquals("a", ActionIdeas.read("Here:\n```json\n{\"name\":\"a\",\"steps\":[]}\n```").name)
    }

    @Test
    fun outsideTextIsNeverPressed() {
        val phone = Phone()
        val result = ActionRunner(phone).run(action("""[{"do":"tap","args":{"text":"{title}"}}]"""), mapOf("title" to "Pay"))
        assertFalse(result.ok)
        assertTrue(phone.done.isEmpty())
    }

    @Test
    fun riskyThingsAreAskedAbout() {
        assertTrue(ActionRisk.asks("tap", mapOf("text" to "Send"), false))
        assertFalse(ActionRisk.asks("tap", mapOf("text" to "Settings"), false))
        assertTrue(ActionRisk.asks("tap", mapOf("text" to "Settings"), true))
        assertTrue(ActionRisk.asks("termux", emptyMap(), false))
    }

    @Test
    fun aLimitOfNoneLetsALongRunFinish() {
        val phone = Phone()
        val long = action("""[{"repeat":"600","steps":[{"do":"say","args":{"text":"a"}}]}]""")
        assertTrue(ActionRunner(phone, ActionLimits(0, 0, 0, 0)).run(long).ok)
        assertEquals(600, phone.done.size)
        assertFalse(ActionRunner(Phone()).run(action("""[{"repeat":"100","steps":[{"set":"a","to":"1"},{"set":"b","to":"1"},{"set":"c","to":"1"},{"set":"d","to":"1"},{"set":"e","to":"1"}]}]""")).ok)
    }

    @Test
    fun aDraftedActionShowsItsStartAndEveryStep() {
        val drafted = ActionFormat.parse("""{"name":"n","triggers":[{"type":"time","at":"07:00"}],"steps":[{"do":"termux","args":{"command":"ls"}}]}""")
        val shown = ActionBlocks.preview(drafted)
        assertTrue("time at: 07:00" in shown && "termux ls" in shown)
        assertTrue("not saved" in ActionBlocks.preview(drafted, temporary = true))
    }

    @Test
    fun anAskBlockMayNeedTheScreen() {
        val asks = action("""[{"do":"ask","args":{"request":"open the mail"}}]""")
        assertEquals(listOf("ask"), ActionBlocks.screenNeeds(asks) { null })
    }

    @Test
    fun screenNeedsLookInsideBlocksAndCalledActions() {
        val called = ActionFormat.parse("""{"name":"b","steps":[{"do":"swipe","args":{"direction":"up"}}]}""")
        val caller = ActionFormat.parse(
            """{"name":"a","triggers":[{"type":"sms"}],"steps":[{"repeat":"2","steps":[{"do":"tap","args":{"text":"OK"}}]},{"run":"b"}]}""",
        )
        assertEquals(listOf("sms", "tap", "swipe"), ActionBlocks.screenNeeds(caller) { if (it == "b") called else null })
        assertTrue(ActionBlocks.screenNeeds(action("""[{"do":"say","args":{"text":"a"}}]""")) { null }.isEmpty())
    }
}
