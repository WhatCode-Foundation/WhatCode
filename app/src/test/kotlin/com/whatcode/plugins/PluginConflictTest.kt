package com.whatcode.plugins

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginConflictTest {
    private fun manifest(id: String, extra: String) = PluginManifestFile.parse(
        """{"id":"com.example.$id","name":"$id","version":"1.0.0","api":1,"main":"main.js","activation":["onStartup"],
           "permissions":[{"name":"ui.screens","mode":"strict","reason":"Draws"}]$extra}""",
    ).manifest!!

    @Test
    fun sameScreenConflictsUnlessNamed() {
        val a = manifest("a", ""","alters":["editor"]""")
        assertTrue(a.conflictsWith(manifest("b", "")))
        assertFalse(a.conflictsWith(manifest("c", ""","alters":["explorer"]""")))
        val d = manifest("d", ""","prerequisites":["com.example.a"]""")
        assertFalse(a.conflictsWith(d))
        assertFalse(d.conflictsWith(a))
    }
}
