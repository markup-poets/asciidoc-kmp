package org.markup.poet.asciidoc.parser

import org.markup.poet.asciidoc.asg.ConditionalBlock
import org.markup.poet.asciidoc.asg.IncludeBlock
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.LeafBlockName
import org.markup.poet.asciidoc.asg.SectionBlock
import org.markup.poet.asciidoc.asg.plainText
import org.markup.poet.asciidoc.preprocessor.Preprocessor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PreprocessedLinesParseTest {
    private fun parse(source: String, files: Map<String, String> = emptyMap()) =
        DefaultAsciidocParser().parse(Preprocessor(readFile = { files[it] }).process(source, "main.adoc").lines).document

    private fun parseBlocks(source: String, files: Map<String, String> = emptyMap()) = parse(source, files).blocks

    @Test
    fun anEscapedIncludeIsAParagraph() {
        val blocks = parse("\\include::other.adoc[]").blocks
        val paragraph = assertIs<LeafBlock>(blocks.single())
        assertEquals(LeafBlockName.PARAGRAPH, paragraph.name)
        assertEquals("include::other.adoc[]", plainText(paragraph.inlines))
    }

    @Test
    fun escapedConditionalsAreTextOfTheParagraph() {
        val blocks = parse("\\ifdef::flag[]\nShown.\n\\endif::[]").blocks
        val paragraph = assertIs<LeafBlock>(blocks.single())
        assertEquals("ifdef::flag[]\nShown.\nendif::[]", plainText(paragraph.inlines))
    }

    @Test
    fun noDirectiveNodeIsLeftAfterThePreprocessor() {
        val blocks = parseBlocks(
            "ifdef::missing[]\nhidden\nendif::[]\n\ninclude::part.adoc[]\n\n\\ifeval::[1 == 1]",
            mapOf("part.adoc" to "part\n"),
        )
        assertTrue(blocks.none { it is IncludeBlock || it is ConditionalBlock })
        assertEquals(listOf("part", "ifeval::[1 == 1]"), blocks.map { plainText((it as LeafBlock).inlines) })
    }

    @Test
    fun anIncludeFromAUrlIsStillAnIncludeNode() {
        assertIs<IncludeBlock>(parse("include::https://example.org/part.adoc[]").blocks.single())
    }

    @Test
    fun theLevelOffsetOfAnIncludeMovesItsSections() {
        val blocks = parse("== Main\n\ninclude::part.adoc[leveloffset=+1]", mapOf("part.adoc" to "== Part\n\ntext\n")).blocks
        val main = assertIs<SectionBlock>(blocks.single())
        assertEquals(2, assertIs<SectionBlock>(main.blocks.single()).level)
    }

    @Test
    fun withoutThePreprocessorDirectivesStayNodes() {
        val blocks = DefaultAsciidocParser().parse("include::other.adoc[]\n\nifdef::flag[]\ntext\nendif::[]").document.blocks
        assertIs<IncludeBlock>(blocks[0])
        assertIs<ConditionalBlock>(blocks[1])
    }
}
