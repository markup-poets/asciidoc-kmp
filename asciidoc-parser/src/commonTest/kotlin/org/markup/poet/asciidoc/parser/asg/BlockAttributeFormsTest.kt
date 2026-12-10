package org.markup.poet.asciidoc.parser.asg

import org.markup.poet.asciidoc.asg.BlockMacro
import org.markup.poet.asciidoc.asg.BreakBlock
import org.markup.poet.asciidoc.asg.BreakVariant
import org.markup.poet.asciidoc.asg.InlineText
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.plainText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Long forms in block attribute lines, the `toc` attribute, and verbatim blocks without an end. */
class BlockAttributeFormsTest {
    private val parser = BlockTreeParser()

    private fun leaf(source: String) = assertIs<LeafBlock>(parser.parseDocument(source).blocks.last())

    @Test
    fun roleAndOptionsAttributesAreRolesAndOptions() {
        val metadata = leaf("[horizontal,role=\"a b\",options=\"step,trick\"]\nText").metadata!!
        assertEquals(listOf("horizontal"), metadata.positional)
        assertEquals(listOf("a", "b"), metadata.roles)
        assertEquals(listOf("step", "trick"), metadata.options)
        assertTrue(metadata.named.isEmpty())
    }

    @Test
    fun optsIsShortForOptionsAndJoinsTheShorthand() {
        val metadata = leaf("[%header.wide,opts=footer,role=wide]\nText").metadata!!
        assertEquals(listOf("header", "footer"), metadata.options)
        assertEquals(listOf("wide"), metadata.roles)
    }

    @Test
    fun titleAttributeIsTheBlockTitle() {
        val metadata = leaf("[source%nolines,title=\"Hello,world\"]\nSomething").metadata!!
        assertEquals("Hello,world", plainText(metadata.title!!))
        assertEquals(24, metadata.title!!.first().location!!.start.col)
        assertTrue("title" !in metadata.named)
    }

    @Test
    fun attributeReferencesInAttributeValuesAreReplaced() {
        val document = parser.parseDocument("= T\n:toclevels: 3\n\ntoc::[levels={toclevels},other={unknown}]")
        val macro = assertIs<BlockMacro>(document.blocks.single())
        assertEquals(mapOf("levels" to "3", "other" to "{unknown}"), macro.metadata?.named)
    }

    @Test
    fun blockMacroWithEmptyBracketsHasNoMetadata() {
        val document = parser.parseDocument("toc::[]\n\n.Title\ntoc::[]")
        assertNull(assertIs<BlockMacro>(document.blocks[0]).metadata)
        assertEquals("Title", plainText(assertIs<BlockMacro>(document.blocks[1]).metadata!!.title!!))
    }

    @Test
    fun tocPositionMovesOutOfTheTocAttribute() {
        fun attributes(header: String) = parser.parseDocument("= T\n$header\n\ntext").attributes.filterKeys { it.startsWith("toc") }
        assertEquals(mapOf("toc" to ""), attributes(":toc:"))
        assertEquals(mapOf("toc" to "", "toc-placement" to "macro", "toc-position" to "content"), attributes(":toc: macro"))
        assertEquals(mapOf("toc" to "", "toc-placement" to "preamble", "toc-position" to "content"), attributes(":toc: preamble"))
        assertEquals(
            mapOf("toc" to "", "toc-placement" to "auto", "toc-position" to "left", "toc-class" to "toc2"),
            attributes(":toc: left"),
        )
        assertEquals(mapOf("toc" to "", "toc-placement" to "auto"), attributes(":toc: auto"))
        assertEquals(
            mapOf("toc" to "", "toc-placement" to "auto", "toc-position" to "right", "toc-class" to "toc2"),
            attributes(":toc:\n:toc-position: right"),
        )
    }

    @Test
    fun unterminatedListingEndsAtTheLastTextLine() {
        val block = leaf("----\n\nfirst\n\nlast\n\n\n")
        assertEquals("\nfirst\n\nlast", assertIs<InlineText>(block.inlines.single()).value)
        assertEquals(5, block.location!!.end.line)
    }

    @Test
    fun listingWithOneEmptyLineHasNoText() {
        assertTrue(leaf("----\n\n----").inlines.isEmpty())
        assertEquals("\n", assertIs<InlineText>(leaf("----\n\n\n----").inlines.single()).value)
    }

    @Test
    fun markdownThematicBreaksAndLongPageBreaks() {
        val source = "---\n\n- - -\n\n***\n\n* * *\n\n___\n\n''''\n\n<<<\n\n<<<<"
        val breaks = parser.parseDocument(source).blocks.map { assertIs<BreakBlock>(it).variant }
        assertEquals(List(6) { BreakVariant.THEMATIC } + List(2) { BreakVariant.PAGE }, breaks)
    }

    @Test
    fun listItemsAndTextAreNotBreaks() {
        val blocks = parser.parseDocument("- - - text\n\n-- -\n\n<<< after").blocks
        assertTrue(blocks.none { it is BreakBlock })
    }

    @Test
    fun breakKeepsItsAttributeLines() {
        val block = assertIs<BreakBlock>(parser.parseDocument(".Last page\n[#last.print,page-layout=landscape]\n<<<").blocks.single())
        assertEquals("last", block.metadata?.id)
        assertEquals(listOf("print"), block.metadata?.roles)
        assertEquals(mapOf("page-layout" to "landscape"), block.metadata?.named)
        assertEquals("Last page", plainText(block.metadata!!.title!!))
        assertNull(assertIs<BreakBlock>(parser.parseDocument("'''").blocks.single()).metadata)
    }

    @Test
    fun singleQuotesAroundAValueAreNotPartOfIt() {
        val metadata = leaf("[title='A _title_',reftext='Ref',cols='1,2']\nText").metadata!!
        assertEquals("A title", plainText(metadata.title!!))
        assertEquals("Ref", metadata.named["reftext"])
        assertEquals("'1", metadata.named["cols"]) // a comma ends the value: only "..." keeps one
    }

    @Test
    fun apostropheInAValueStays() {
        assertEquals(listOf("quote", "O'Brien"), leaf("[quote,O'Brien]\nText").metadata?.positional)
    }

    @Test
    fun namedStyleIsTheFirstSlot() {
        assertEquals(listOf("normal"), leaf("[style=normal]\nText").metadata?.positional)
        assertEquals(listOf("normal", "x"), leaf("[discrete,x,style=normal]\nText").metadata?.positional)
        assertEquals(listOf("normal"), leaf("[discrete]\n[style=normal]\nText").metadata?.positional)
        assertEquals(listOf("discrete"), leaf("[style=normal]\n[discrete]\nText").metadata?.positional)
    }

    @Test
    fun floatIsADiscreteHeading() {
        val blocks = parser.parseDocument("[float]\n== One\n\n[style=discrete]\n== Two\n\n[discrete]\n[style=normal]\n== Three").blocks
        assertIs<org.markup.poet.asciidoc.asg.DiscreteHeading>(blocks[0])
        assertIs<org.markup.poet.asciidoc.asg.DiscreteHeading>(blocks[1])
        assertIs<org.markup.poet.asciidoc.asg.SectionBlock>(blocks[2])
    }

    @Test
    fun documentRunsFromItsFirstToItsLastLineWithText() {
        val trailingAnchor = parser.parseDocument("= T\n\nBefore.\n\n[[unused-anchor]]").location!!
        assertEquals(1, trailingAnchor.start.line)
        assertEquals(5, trailingAnchor.end.line)
        assertEquals(17, trailingAnchor.end.col)
        val leadingComment = parser.parseDocument("\n// before\n\n= Title\n\nPara\n\n").location!!
        assertEquals(2, leadingComment.start.line)
        assertEquals(6, leadingComment.end.line)
        assertEquals(4, leadingComment.end.col)
        assertNull(parser.parseDocument("\n\n").location)
    }

    @Test
    fun unterminatedBlockEndsAtTheLastLineWithText() {
        val example = parser.parseDocument("====\nBody text.\n\n").blocks.single().location!!
        assertEquals(2, example.end.line)
        assertEquals(10, example.end.col)
        val listing = parser.parseDocument("----\ncode\n").blocks.single().location!!
        assertEquals(2, listing.end.line)
        assertEquals(4, listing.end.col)
    }
}
