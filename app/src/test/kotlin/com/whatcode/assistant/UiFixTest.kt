package com.whatcode.assistant

import com.whatcode.lsp.Json
import com.whatcode.plugins.ui.UiParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class UiFixTest {
    private fun fixed(json: String) = UiFix.fix(Json.parse(json))

    private fun assertShows(json: String) {
        val parsed = UiParser.parse(fixed(json))
        assertNotNull("$json: ${parsed.error}", parsed.document)
    }

    @Test fun slipsAreCorrected() {
        listOf(
            """{"type":"input","label":"Enter something"}""",
            """{"type":"progress","value":65}""",
            """{"type":"column","children":[{"type":"input","id":"a b"},{"type":"input","id":"a b"}]}""",
            """{"type":"button"}""",
            """{"type":"switch","value":"yes"}""",
            """{"type":"choice","options":["a","a",{"label":"B"}],"value":"z"}""",
            """{"type":"choice","options":[]}""",
            """{"type":"icon","icon":"no-such-icon"}""",
            """{"type":"text","text":5,"style":"huge","tone":"pink"}""",
            """{"type":"spacer","size":"500"}""",
            """{"type":"list","items":["one",{"id":"item"},{"id":"item"}]}""",
            """{"type":"tree","nodes":[{"title":"a","children":[{}]}]}""",
            """{"type":"chart","children":[null,7,{}]}""",
            """{"body":{"type":"card","title":"T"}}""",
        ).forEach { assertShows(it) }
    }

    @Test fun percentagesBecomeFractions() {
        assertEquals(0.65, (fixed("""{"type":"progress","value":65}""") as Map<*, *>)["value"])
    }
}
