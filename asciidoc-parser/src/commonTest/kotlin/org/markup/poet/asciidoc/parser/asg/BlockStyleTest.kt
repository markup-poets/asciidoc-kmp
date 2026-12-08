package org.markup.poet.asciidoc.parser.asg

import org.markup.poet.asciidoc.asg.DiscreteHeading
import org.markup.poet.asciidoc.asg.InlineSpan
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.LeafBlockForm
import org.markup.poet.asciidoc.asg.LeafBlockName
import org.markup.poet.asciidoc.asg.plainText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Block styles on paragraphs, literal paragraphs, verse blocks, code fences and metadata lines. */
class BlockStyleTest {
    private val parser = BlockTreeParser()

    private fun leaf(source: String) = assertIs<LeafBlock>(parser.parseDocument(source).blocks.single())

    @Test
    fun sourceStyleOnAParagraphMakesAListing() {
        val block = leaf("[source,ruby]\nputs *1*\nputs 2")
        assertEquals(LeafBlockName.LISTING, block.name)
        assertEquals(LeafBlockForm.PARAGRAPH, block.form)
        assertEquals("puts *1*\nputs 2", plainText(block.inlines))
        assertTrue(block.inlines.none { it is InlineSpan })
        assertEquals(listOf("source", "ruby"), block.metadata?.positional)
    }

    @Test
    fun listingAndLiteralStylesOnAParagraph() {
        assertEquals(LeafBlockName.LISTING, leaf("[listing]\na  b").name)
        assertEquals(LeafBlockName.LITERAL, leaf("[literal]\na  b").name)
    }

    @Test
    fun indentedParagraphIsLiteralWithoutTheSharedIndent() {
        val block = leaf("  first *x*\n   second")
        assertEquals(LeafBlockName.LITERAL, block.name)
        assertEquals(LeafBlockForm.INDENTED, block.form)
        assertEquals("first *x*\n second", plainText(block.inlines))
    }

    @Test
    fun onlyTheFirstLineDecidesAndUnindentedLinesKeepEverything() {
        assertEquals(" one\ntwo", plainText(leaf(" one\ntwo").inlines))
        assertEquals(LeafBlockName.PARAGRAPH, leaf("one\n two").name)
    }

    @Test
    fun verseStyleKeepsInlineMarkup() {
        val paragraph = leaf("[verse]\nroses *red*\nviolets")
        assertEquals(LeafBlockName.VERSE, paragraph.name)
        assertEquals(LeafBlockForm.PARAGRAPH, paragraph.form)
        assertTrue(paragraph.inlines.any { it is InlineSpan })

        val block = leaf("[verse,Author]\n____\nroses\n\n*red*\n____")
        assertEquals(LeafBlockName.VERSE, block.name)
        assertEquals(LeafBlockForm.DELIMITED, block.form)
        assertEquals("____", block.delimiter)
        assertEquals("roses\n\nred", plainText(block.inlines))
    }

    @Test
    fun fencedCodeIsASourceListing() {
        val block = leaf("```ruby\nputs 1\n\nputs 2\n```")
        assertEquals(LeafBlockName.LISTING, block.name)
        assertEquals("```", block.delimiter)
        assertEquals("puts 1\n\nputs 2", plainText(block.inlines))
        assertEquals(listOf("source"), block.metadata?.positional)
        assertEquals("ruby", block.metadata?.named?.get("language"))
        assertNull(leaf("```\nplain\n```").metadata)
    }

    @Test
    fun fencedCodeEndsAParagraph() {
        assertEquals(2, parser.parseDocument("text\n```\ncode\n```").blocks.size)
    }

    @Test
    fun emptyPositionalSlotsKeepTheirPlace() {
        assertEquals(listOf("source", "rust", "", "linenums"), leaf("[source,rust,,linenums]\n----\nx\n----").metadata?.positional)
        assertEquals(listOf("", "rust"), leaf("[,rust]\n----\nx\n----").metadata?.positional)
        assertEquals(listOf("", "rust"), leaf("[#id,rust]\n----\nx\n----").metadata?.positional)
        assertEquals(listOf("source"), leaf("[source,,]\n----\nx\n----").metadata?.positional)
    }

    @Test
    fun discreteHeadingKeepsItsStyle() {
        val heading = assertIs<DiscreteHeading>(parser.parseDocument("[discrete]\n== Title").blocks.single())
        assertEquals(listOf("discrete"), heading.metadata?.positional)
    }

    @Test
    fun metadataKnowsItsLines() {
        val block = leaf(".Title\n[source,ruby]\n----\nx\n----")
        val location = block.metadata?.location
        assertEquals(1, location?.start?.line)
        assertEquals(2, location?.end?.line)
        assertEquals(13, location?.end?.col)
        assertEquals(3, block.location?.start?.line)
    }
}
