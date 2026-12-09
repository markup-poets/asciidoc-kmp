package org.markup.poet.asciidoc.parser.asg

import org.markup.poet.asciidoc.asg.DListBlock
import org.markup.poet.asciidoc.asg.InlineRaw
import org.markup.poet.asciidoc.asg.InlineText
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.plainText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Attributes every document has, and description-list terms that share a description. */
class BuiltInAttributesTest {
    private val parser = BlockTreeParser()

    private fun paragraph(source: String) = assertIs<LeafBlock>(parser.parseDocument(source).blocks.last())

    @Test
    fun emptyAndBlankLeaveNothing() {
        assertEquals("beforeafter and", plainText(paragraph("before{empty}after and{blank}").inlines))
    }

    @Test
    fun markupCharactersAreNotParsedAsMarkup() {
        val inlines = paragraph("{asterisk}not bold{asterisk} {cpp} {two-colons} {startsb}x{endsb}").inlines
        assertEquals("*", assertIs<InlineRaw>(inlines[0]).content)
        assertEquals(InlineRaw.PASSTHROUGH, assertIs<InlineRaw>(inlines[0]).format)
        assertEquals("*not bold* C++ :: [x]", plainText(inlines))
    }

    @Test
    fun charactersWithoutMarkupMeaningAreText() {
        val text = assertIs<InlineText>(paragraph("a{nbsp}b {amp} {lt}{gt} {apos}{quot} {deg}").inlines.single())
        assertEquals("a b & <> '\" °", text.value)
    }

    @Test
    fun documentAttributeWinsOverTheBuiltInOne() {
        assertEquals("x-y", plainText(paragraph("= T\n:sp: -\n\nx{sp}y").inlines))
    }

    @Test
    fun authorcountIsZeroWithoutAnAuthorLine() {
        assertEquals("0", plainText(paragraph("= T\n\n{authorcount}").inlines))
        assertEquals("1", plainText(paragraph("= T\nJane Doe\n\n{authorcount}").inlines))
    }

    @Test
    fun unknownAttributeStaysAsWritten() {
        assertEquals("{nosuch}", plainText(paragraph("{nosuch}").inlines))
    }

    @Test
    fun termsWithoutDescriptionShareTheNextOne() {
        val list = assertIs<DListBlock>(parser.parseDocument("One::\nTwo::\n\nThree:: Shared\nFour:: Own").blocks.single())
        assertEquals(2, list.items.size)
        assertEquals(listOf("One", "Two", "Three"), list.items[0].terms.map { plainText(it) })
        assertEquals("Shared", plainText(list.items[0].principal))
        assertEquals(1, list.items[0].location!!.start.line)
        assertEquals(listOf("Four"), list.items[1].terms.map { plainText(it) })
    }

    @Test
    fun termWithAttachedBlockKeepsItsOwnItem() {
        val list = assertIs<DListBlock>(parser.parseDocument("One::\n+\nAttached.\n\nTwo:: Text").blocks.single())
        assertEquals(2, list.items.size)
        assertTrue(list.items[0].principal.isEmpty())
        assertEquals(1, list.items[0].blocks.size)
    }
}
