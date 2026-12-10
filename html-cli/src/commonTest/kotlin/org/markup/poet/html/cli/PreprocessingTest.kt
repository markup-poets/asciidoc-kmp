package org.markup.poet.html.cli

import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.SectionBlock
import org.markup.poet.asciidoc.asg.plainText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PreprocessingTest {

    private fun paragraphs(source: String, files: Map<String, String> = emptyMap()): List<String> =
        preprocessAndParse(source, "in.adoc") { files[it] }.result.document.blocks
            .filterIsInstance<LeafBlock>().map { plainText(it.inlines) }

    @Test
    fun conditionalsUseTheAttributesOfTheDocument() {
        val source = "= T\n:cloud:\n:version: 3\n\n" +
            "ifdef::cloud[]\nA\nendif::[]\n\n" +
            "ifndef::cloud[]\nB\nendif::[]\n\n" +
            "ifeval::[{version} >= 2]\nC\nendif::[]\n\n" +
            "ifeval::[\"{version}\" == \"3\"]\nD\nendif::[]\n\n" +
            "ifeval::[{version} > 5]\nE\nendif::[]\n\nEnd."
        assertEquals(listOf("A", "C", "D", "End."), paragraphs(source))
    }

    @Test
    fun includesAreReadFromTheInputDirectory() {
        val files = mapOf("parts/one.adoc" to "From one.", "parts/two.adoc" to "From two.")
        assertEquals(
            listOf("Before.", "From one.", "From two.", "After."),
            paragraphs("Before.\n\ninclude::parts/one.adoc[]\n\ninclude::parts/two.adoc[]\n\nAfter.", files),
        )
    }

    @Test
    fun leveloffsetOfAnIncludeMovesItsSections() {
        val parsed = preprocessAndParse("== Top\n\ninclude::part.adoc[leveloffset=+1]", "in.adoc") {
            if (it == "part.adoc") "== Inner\n\ntext" else null
        }
        val top = assertIs<SectionBlock>(parsed.result.document.blocks.single())
        assertEquals(2, assertIs<SectionBlock>(top.blocks.single()).level)
    }

    @Test
    fun missingIncludeIsReportedAndTheRestIsKept() {
        val parsed = preprocessAndParse("Before.\n\ninclude::nowhere.adoc[]\n\nAfter.", "in.adoc") { null }
        assertEquals(1, parsed.diagnostics.size)
        assertTrue("nowhere.adoc" in parsed.diagnostics.single().message)
        assertEquals(2, parsed.result.document.blocks.size)
    }

    @Test
    fun includeOutsideTheInputDirectoryIsNotRead() {
        val asked = mutableListOf<String>()
        val parsed = preprocessAndParse("include::../secret.adoc[]\n\ninclude::/etc/passwd[]", "in.adoc") {
            asked += it
            null
        }
        // `..` never leaves the directory; an absolute path is looked up inside it.
        assertEquals(listOf("etc/passwd"), asked)
        assertEquals(2, parsed.diagnostics.size)
        assertTrue(parsed.result.document.blocks.isEmpty())
    }

    @Test
    fun pathChecks() {
        assertTrue(staysInside("a/b.adoc"))
        assertTrue(staysInside("a/../b.adoc"))
        assertFalse(staysInside("../b.adoc"))
        assertFalse(staysInside("a/../../b.adoc"))
        assertFalse(staysInside("/abs.adoc"))
        assertFalse(staysInside("C:\\abs.adoc"))
        assertEquals("docs/", directoryOf("docs/in.adoc"))
        assertEquals("", directoryOf("in.adoc"))
    }
}
