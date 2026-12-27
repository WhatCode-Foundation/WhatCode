package com.whatcode.editor

import com.whatcode.editor.ContextActions.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class ContextActionsTest {
    @Test
    fun plainTextWithNothingToDoHasNoEntries() {
        assertEquals(emptyList<Action>(), ContextActions.of(ContextActions.State(empty = true)))
    }

    @Test
    fun selectionCanBeCutAndCopiedAndPasteNeedsAClipboard() {
        assertEquals(listOf(Action.CUT, Action.COPY), ContextActions.of(ContextActions.State(selection = true)))
        assertEquals(
            listOf(Action.CUT, Action.COPY, Action.PASTE),
            ContextActions.of(ContextActions.State(selection = true, clipboard = true)),
        )
    }

    @Test
    fun readOnlyFilesOnlyOfferWhatReads() {
        val s = ContextActions.State(
            readOnly = true, selection = true, clipboard = true, onName = true,
            definition = true, rename = true, format = true, formatSelection = true,
        )
        assertEquals(listOf(Action.COPY, Action.DEFINITION), ContextActions.of(s))
    }

    @Test
    fun serverActionsNeedANameOrASelection() {
        val s = ContextActions.State(definition = true, rename = true, format = true, formatSelection = true)
        assertEquals(listOf(Action.FORMAT), ContextActions.of(s))
    }
}
