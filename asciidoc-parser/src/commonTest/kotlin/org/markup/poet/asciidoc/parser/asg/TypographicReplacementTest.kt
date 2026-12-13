package org.markup.poet.asciidoc.parser.asg

import org.markup.poet.asciidoc.asg.InlineSpan
import org.markup.poet.asciidoc.asg.InlineText
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.LeafBlockName
import org.markup.poet.asciidoc.asg.SectionBlock
import org.markup.poet.asciidoc.asg.plainText
import org.markup.poet.asciidoc.asg.withReplacementsAsText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Typographic replacements in running text, with the rules of Asciidoctor.
 * The expected values were cross-checked against acdc (github.com/nlopes/acdc)
 * in its draft mode.
 */
class TypographicReplacementTest {

    private val parser = BlockTreeParser()

    private fun text(source: String): String =
        plainText(assertIs<LeafBlock>(parser.parseDocument(source).blocks.single()).inlines)

    @Test
    fun symbolsAndArrows() {
        assertEquals("© ® ™ → ⇒ ← ⇐", text("(C) (R) (TM) -> => <- <="))
        assertEquals("wait… done", text("wait... done"))
    }

    @Test
    fun spacedDashBecomesAnEmDashBetweenThinSpaces() {
        assertEquals("a — b", text("a -- b"))
        assertEquals(" — start and end — ", text("-- start and end --"))
        assertEquals("line — next", text("line --\nnext"))
    }

    @Test
    fun dashBetweenWordsBecomesAnEmDashTheLineMayBreakAfter() {
        assertEquals("left—​right", text("left--right"))
    }

    @Test
    fun otherRunsOfHyphensStayAsWritten() {
        assertEquals("a---b and a --b and c-- d", text("a---b and a --b and c-- d"))
    }

    @Test
    fun apostropheBetweenLettersIsCurved() {
        assertEquals("don’t, Sam’s", text("don't, Sam's"))
        assertEquals("'quoted' rock 'n' roll 5'9 it'", text("'quoted' rock 'n' roll 5'9 it'"))
    }

    @Test
    fun backslashKeepsTheSourceCharacters() {
        assertEquals("... -- -> <- => <= (C) (R) (TM)", text("""\... \-- \-> \<- \=> \<= \(C) \(R) \(TM)"""))
    }

    @Test
    fun replacementsApplyInsideSpansAndTitles() {
        val paragraph = assertIs<LeafBlock>(parser.parseDocument("*don't...* and `a -> b`").blocks.single())
        assertEquals("don’t…", plainText(assertIs<InlineSpan>(paragraph.inlines[0]).inlines))
        assertEquals("a → b", plainText(assertIs<InlineSpan>(paragraph.inlines[2]).inlines))

        val section = assertIs<SectionBlock>(parser.parseDocument("== Title's end...").blocks.single())
        assertEquals("Title’s end…", plainText(section.title))
    }

    @Test
    fun replacementsJoinedIntoTextGiveOneNodeSpanningTheSource() {
        val paragraph = assertIs<LeafBlock>(parser.parseDocument("don't -- stop").blocks.single())
        val node = assertIs<InlineText>(withReplacementsAsText(paragraph.inlines).single())
        assertEquals("don\u2019t\u2009\u2014\u2009stop", node.value)
        assertEquals(1, node.location?.start?.col)
        assertEquals(13, node.location?.end?.col)
    }

    @Test
    fun verbatimBlocksAreNotTouched() {
        val listing = assertIs<LeafBlock>(parser.parseDocument("----\ndon't (C) -> ...\n----").blocks.single())
        assertEquals(LeafBlockName.LISTING, listing.name)
        assertEquals("don't (C) -> ...", plainText(listing.inlines))
    }
}
