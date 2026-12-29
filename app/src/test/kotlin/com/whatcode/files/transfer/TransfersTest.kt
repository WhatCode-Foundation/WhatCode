package com.whatcode.files.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class TransfersTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val store = PhoneStore()

    private fun run(source: File, into: File, clash: TransferClash = TransferClash.KEEP_BOTH, move: Boolean = false) =
        Transfers.run(store, store, true, listOf(PhoneStore.item(source)), into.path, clash, move, temp.newFolder())

    private fun tree(): File {
        val top = temp.newFolder("src")
        File(top, "sub").mkdir()
        File(top, "sub/a.txt").writeText("hello")
        return top
    }

    @Test
    fun copiesAFolderWithWhatItHolds() {
        val into = temp.newFolder("into")
        val result = run(tree(), into)
        assertEquals(null, result.failure)
        assertEquals("hello", File(into, "src/sub/a.txt").readText())
    }

    @Test
    fun replacesOnlyAfterTheNewOneArrived() {
        val into = temp.newFolder("into")
        File(into, "f").writeText("old")
        val source = temp.newFile("f").apply { writeText("new") }
        run(source, into, TransferClash.REPLACE)
        assertEquals("new", File(into, "f").readText())
        assertEquals(listOf("f"), into.list()!!.toList())
    }

    @Test
    fun keepsTheSourceWhenALinkCouldNotComeAlong() {
        val source = tree()
        Files.createSymbolicLink(File(source, "loop").toPath(), source.toPath())
        // Two places, so that the files are copied and not renamed.
        val result = Transfers.run(
            store, store, false, listOf(PhoneStore.item(source)), temp.newFolder("into").path,
            TransferClash.KEEP_BOTH, true, temp.newFolder(),
        )
        assertEquals(1, result.leftOut)
        assertTrue(File(source, "sub/a.txt").exists())
    }

    @Test
    fun refusesAFolderIntoItself() {
        val source = tree()
        val result = run(source, File(source, "sub"))
        assertNotNull(result.failure)
        assertFalse(File(source, "sub/src").exists())
    }
}
