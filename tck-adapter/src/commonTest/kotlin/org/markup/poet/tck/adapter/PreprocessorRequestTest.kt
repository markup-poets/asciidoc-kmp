package org.markup.poet.tck.adapter

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class PreprocessorRequestTest {
    private fun handle(request: String) = Json.parseToJsonElement(Adapter().handle(request))

    @Test
    fun returnsTheLinesWithTheirOrigin() {
        val request = """{"test":"t","context":"preprocessor/conditional","type":"preprocessor","path":"in.adoc",
            "contents":"ifdef::cloud[]\ncloud\nendif::[]\nboth\n","options":{"attributes":{"cloud":""}}}"""
        assertEquals(
            Json.parseToJsonElement("""{"lines":[{"text":"cloud","path":"in.adoc","line":2},{"text":"both","path":"in.adoc","line":4}]}"""),
            handle(request),
        )
    }

    @Test
    fun readsAdditionalFilesAndReportsDiagnostics() {
        val request = """{"type":"preprocessor","path":"in.adoc","contents":"include::a.adoc[leveloffset=1]\nendif::[]","options":{},
            "additionalFiles":[{"path":"a.adoc","contents":"a"}]}"""
        val output = handle(request).toString()
        assertEquals(
            Json.parseToJsonElement(
                """{"lines":[{"text":"a","path":"a.adoc","line":1,"leveloffset":1}],
                "diagnostics":[{"severity":"error","path":"in.adoc","line":2,"message":"unmatched preprocessor directive: endif::[]"}]}""",
            ),
            Json.parseToJsonElement(output),
        )
    }
}
