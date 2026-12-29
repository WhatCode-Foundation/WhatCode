package com.whatcode.actions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionShellTextTest {

    @Test
    fun screenNodesHaveWordsAndCentres() {
        val xml = """<hierarchy><node text="Send &amp; close" class="android.widget.Button" clickable="true" bounds="[0,0][100,50]" /></hierarchy>"""
        val node = ActionShellText.nodes(xml).single()
        assertEquals("Send & close", node.words)
        assertEquals(50 to 25, node.x to node.y)
    }

    @Test
    fun theFrontAppIsFound() {
        assertEquals("com.example.mail", ActionShellText.front("  topResumedActivity=ActivityRecord{1a2 u0 com.example.mail/.Main t5}"))
    }

    @Test
    fun notificationsAreRead() {
        val dump = "  NotificationRecord(0x1: pkg=com.chat user=UserHandle{0} id=1 key=0|com.chat|1|null|10: x)\n" +
            "      flags=0x10\n      android.title=String (Asha)\n      android.text=String (Hi (again))\n"
        val note = ActionShellText.notes(dump).single()
        assertEquals("com.chat", note.app)
        assertEquals("Asha", note.title)
        assertEquals("Hi (again)", note.text)
        assertTrue(!note.ongoing)
    }

    @Test
    fun messagesKeepTheirLines() {
        val rows = "Row: 0 _id=7, address=+100, body=one\ntwo, three\nRow: 1 _id=8, address=Bank, body=ok\n"
        val found = ActionShellText.sms(rows)
        assertEquals(listOf(7L, 8L), found.map { it.id })
        assertEquals("one\ntwo, three", found[0].text)
    }
}
