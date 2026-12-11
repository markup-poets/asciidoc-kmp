package org.markup.poet.asciidoc.parser.asg

import org.markup.poet.asciidoc.asg.CommentBlock
import org.markup.poet.asciidoc.asg.InlineRef
import org.markup.poet.asciidoc.asg.InlineText
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.RefVariant
import org.markup.poet.asciidoc.asg.SectionBlock
import org.markup.poet.asciidoc.asg.plainText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Source blocks named by their language, the `comment` style, ids with spaces, `mailto:` and link text. */
class SourceCommentAndLinkFormsTest {
    private val parser = BlockTreeParser()

    private fun blocks(source: String) = parser.parseDocument(source).blocks

    private fun link(source: String) =
        assertIs<InlineRef>(assertIs<LeafBlock>(blocks(source).single()).inlines.single())

    @Test
    fun languageWithoutStyleMakesAListingBlockASourceBlock() {
        val block = assertIs<LeafBlock>(blocks("[,ruby]\n----\nputs 1\n----").single())
        assertEquals(listOf("source", "ruby"), block.metadata?.positional)
    }

    @Test
    fun languageWithoutStyleDoesNotChangeALiteralBlock() {
        val block = assertIs<LeafBlock>(blocks("[,ruby]\n....\nputs 1\n....").single())
        assertEquals(listOf("", "ruby"), block.metadata?.positional)
    }

    @Test
    fun laterAttributeLineKeepsTheSlotsItLeavesEmpty() {
        fun positional(second: String) =
            assertIs<LeafBlock>(blocks("[source,rust]\n$second\n----\nx\n----").single()).metadata?.positional
        assertEquals(listOf("source", "rust"), positional("[source,options=linenums]"))
        assertEquals(listOf("source", "rust"), positional("[source,,options=linenums]"))
        assertEquals(listOf("source", "python"), positional("[source,python]"))
        assertEquals(listOf("source", "rust"), positional("[%nowrap]"))
    }

    @Test
    fun commentStyleOnAnOpenBlockHidesItsContent() {
        val result = blocks("[comment]\n--\nHidden.\n\n== Hidden heading\n\nMore.\n--\n\nShown.")
        val comment = assertIs<CommentBlock>(result[0])
        assertEquals("Hidden.\n\n== Hidden heading\n\nMore.", comment.text)
        assertEquals(1, comment.location?.start?.line)
        assertEquals(8, comment.location?.end?.line)
        assertEquals("Shown.", plainText(assertIs<LeafBlock>(result[1]).inlines))
        assertEquals(2, result.size)
    }

    @Test
    fun commentStyleOnAParagraphHidesItsLines() {
        val result = blocks("[comment]\nOne\ntwo.\n\nShown.")
        assertEquals("One\ntwo.", assertIs<CommentBlock>(result[0]).text)
        assertEquals("Shown.", plainText(assertIs<LeafBlock>(result[1]).inlines))
    }

    @Test
    fun commentStyleDoesNotHideAListingBlock() {
        assertIs<LeafBlock>(blocks("[comment]\n----\ncode\n----").single())
    }

    @Test
    fun anchorWithASpaceIsAStyleNotAnId() {
        val section = assertIs<SectionBlock>(blocks("[[my section id]]\n== One").single())
        assertNull(section.metadata?.id)
        assertEquals(listOf("[my section id]"), section.metadata?.positional)
    }

    @Test
    fun shorthandIdWithASpaceIsAStyleNotAnId() {
        val section = assertIs<SectionBlock>(blocks("[#another space id]\n== One").single())
        assertNull(section.metadata?.id)
        assertEquals(listOf("#another space id"), section.metadata?.positional)
    }

    @Test
    fun validAnchorIsStillAnId() {
        val section = assertIs<SectionBlock>(blocks("[[valid-id,Reference text]]\n== One").single())
        assertEquals("valid-id", section.metadata?.id)
        assertEquals("Reference text", section.metadata?.named?.get("reftext"))
    }

    @Test
    fun mailtoMacroIsALinkWithItsText() {
        val ref = link("mailto:me@example.org[Write *me*]")
        assertEquals(RefVariant.LINK, ref.variant)
        assertEquals("mailto:me@example.org", ref.target)
        assertEquals("Write me", plainText(ref.inlines))
        assertEquals(33, ref.location?.end?.col)
    }

    @Test
    fun mailtoSubjectAndBodyBecomeTheQuery() {
        val ref = link("mailto:me@example.org[Label,Hello there,Body & more]")
        assertEquals("mailto:me@example.org?subject=Hello%20there&body=Body%20%26%20more", ref.target)
        assertEquals("Label", plainText(ref.inlines))
    }

    @Test
    fun mailtoWithoutTextShowsTheAddress() {
        val ref = link("mailto:me@example.org[,Subject]")
        assertEquals("mailto:me@example.org?subject=Subject", ref.target)
        assertEquals("me@example.org", plainText(ref.inlines))
        assertEquals("mailto:me@example.org", link("mailto:me@example.org[]").target)
    }

    @Test
    fun urlInLinkTextIsNotALinkOfItsOwn() {
        val ref = link("http://example.com/a[http://example.com/a]")
        assertEquals("http://example.com/a", assertIs<InlineText>(ref.inlines.single()).value)
        val macro = link("link:page.html[see https://example.org now]")
        assertEquals("see https://example.org now", assertIs<InlineText>(macro.inlines.single()).value)
    }
}
