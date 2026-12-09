package org.markup.poet.asciidoc.parser.asg

import org.markup.poet.asciidoc.asg.BlockMacro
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
}
