package org.markup.poet.asciidoc.parser

import org.markup.poet.asciidoc.asg.Inline
import org.markup.poet.asciidoc.asg.InlineRaw
import org.markup.poet.asciidoc.asg.InlineText
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.ListBlock
import org.markup.poet.asciidoc.asg.authorText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * `sourceText` is a view of the file: the characters a location covers. It is not the text
 * of a node. These cases pin where the two differ, so that nobody takes one for the other;
 * the text of a node comes from the tree (`plainText`, `authorText`).
 */
class TextNodeSourceTextTest {
    private fun parse(source: String, files: Map<String, String> = emptyMap()) =
        DefaultAsciidocParser().parse(source, ParseOptions(path = "doc.adoc", readFile = { files[it] }))

    private fun ParseResult.paragraph(): List<Inline> = assertIs<LeafBlock>(document.blocks.single()).inlines

    @Test
    fun anEscapeKeepsItsBackslashInTheSource() {
        val result = parse("\\*not bold*")
        val node = assertIs<InlineText>(result.paragraph().single())
        assertEquals("*not bold*", node.value)
        assertEquals("\\*not bold*", result.sourceText(node.location))
    }

    @Test
    fun aPassthroughKeepsItsMarksInTheSource() {
        val result = parse("a +b *c*+ d")
        val node = assertIs<InlineText>(result.paragraph().single())
        assertEquals("a b *c* d", node.value)
        assertEquals("a +b *c*+ d", result.sourceText(node.location))

        val macro = parse("pass:[x *y*]")
        val raw = assertIs<InlineRaw>(macro.paragraph().single())
        assertEquals("x *y*", raw.content)
        assertEquals("pass:[x *y*]", macro.sourceText(raw.location))
    }

    @Test
    fun anAttributeReferenceIsTheReferenceInTheSourceAndTheValueInTheTree() {
        val result = parse(":product: Parser\n\nUse {product} now, {missing}.")
        val node = assertIs<InlineText>(result.paragraph().single())
        assertEquals("Use Parser now, {missing}.", node.value)
        assertEquals("Use {product} now, {missing}.", result.sourceText(node.location))
        assertEquals("Use Parser now, {missing}.", authorText(result.paragraph()))
    }

    @Test
    fun aWrappedListItemKeepsItsIndentationInTheSource() {
        val result = parse("* first line\n  second line")
        val principal = assertIs<ListBlock>(result.document.blocks.single()).items.single().principal
        val node = assertIs<InlineText>(principal.single())
        assertEquals("first line\nsecond line", node.value)
        assertEquals("first line\n  second line", result.sourceText(node.location))
    }

    @Test
    fun anIncludedLineWithChangedIndentationGivesTheCharactersOfTheIncludedFile() {
        val result = parse("include::part.adoc[indent=0]", mapOf("part.adoc" to "    plain text"))
        val node = assertIs<InlineText>(result.paragraph().single())
        assertEquals("plain text", node.value)
        assertEquals(listOf("part.adoc"), node.location?.start?.file)
        assertEquals("plain text", result.sourceText(node.location))
    }
}
