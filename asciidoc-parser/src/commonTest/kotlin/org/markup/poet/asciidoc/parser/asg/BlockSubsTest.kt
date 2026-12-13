package org.markup.poet.asciidoc.parser.asg

import org.markup.poet.asciidoc.asg.InlineRaw
import org.markup.poet.asciidoc.asg.InlineSpan
import org.markup.poet.asciidoc.asg.InlineText
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.Position
import org.markup.poet.asciidoc.asg.SpanVariant
import org.markup.poet.asciidoc.asg.plainText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The `subs` attribute on paragraphs and on listing and literal blocks. */
class BlockSubsTest {
    private val parser = BlockTreeParser()

    private fun leaf(source: String) = assertIs<LeafBlock>(parser.parseDocument(source).blocks.last())

    @Test
    fun resolvesNamesAndModifiers() {
        val normal = InlineSubstitutions.NORMAL
        val verbatim = InlineSubstitutions.VERBATIM
        assertEquals(normal, InlineSubstitutions.of("normal", verbatim))
        assertEquals(InlineSubstitutions.NONE, InlineSubstitutions.of("none", normal))
        assertEquals(verbatim.copy(attributes = true), InlineSubstitutions.of("specialchars,attributes", normal))
        assertEquals(verbatim.copy(quotes = true), InlineSubstitutions.of("+quotes", verbatim))
        assertEquals(verbatim.copy(quotes = true), InlineSubstitutions.of("quotes+", verbatim))
        assertEquals(normal.copy(quotes = false, macros = false), InlineSubstitutions.of("-quotes,-macros", normal))
        assertEquals(verbatim, InlineSubstitutions.of("+callouts", verbatim))
        assertEquals(normal, InlineSubstitutions.of("-post_replacements", normal))
        assertEquals(verbatim.copy(quotes = true, attributes = true), InlineSubstitutions.of("q,a,c", normal))
    }

    @Test
    fun removingQuotesKeepsTheMarksInAParagraph() {
        val block = leaf("[subs=-quotes]\nThis has *bold* and (C).")
        assertEquals("This has *bold* and ©.", plainText(block.inlines))
        assertTrue(block.inlines.none { it is InlineSpan })
    }

    @Test
    fun specialCharsOnlyLeavesMacrosAndReferencesAlone() {
        val block = leaf(":version: 1.0\n\n[subs=specialchars]\nSee link:https://example.com[text], {version} -> *x*.")
        assertEquals(
            "See link:https://example.com[text], {version} -> *x*.",
            assertIs<InlineText>(block.inlines.single()).value,
        )
    }

    @Test
    fun withoutSpecialCharsTheTextIsRaw() {
        val block = leaf("[subs=-specialchars]\nraw <b>HTML</b> & more")
        assertEquals("raw <b>HTML</b> & more", assertIs<InlineRaw>(block.inlines.single()).content)
        assertIs<InlineRaw>(leaf("[subs=none]\n----\n*a* <b>\n----").inlines.single())
    }

    @Test
    fun subsThatChangeNothingAreParsedAsUsual() {
        val block = leaf("[subs=normal]\n*bold* text")
        assertEquals(SpanVariant.STRONG, assertIs<InlineSpan>(block.inlines.first()).variant)
        val listing = leaf("[subs=specialchars]\n----\n*a* <b>\n----")
        assertEquals("*a* <b>", assertIs<InlineText>(listing.inlines.single()).value)
    }

    @Test
    fun quotesInAListing() {
        val block = leaf("[subs=+quotes]\n----\nfirst\nwith *bold* text\n----")
        assertEquals("first\nwith bold text", plainText(block.inlines))
        val span = assertIs<InlineSpan>(block.inlines[1])
        assertEquals(SpanVariant.STRONG, span.variant)
        assertEquals(Position(4, 6), span.location?.start)
        assertEquals(Position(4, 11), span.location?.end)
    }

    @Test
    fun attributesInAListingAreNotParsedForMarkup() {
        val block = leaf(":name: a *bold* value\n\n[subs=+attributes]\n----\nIt is {name}.\n----")
        assertEquals("It is a *bold* value.", plainText(block.inlines))
        assertTrue(block.inlines.all { it is InlineText })
    }

    @Test
    fun replacementsInAListing() {
        assertEquals("a → b", plainText(leaf("[subs=+replacements]\n----\na -> b\n----").inlines))
    }

    @Test
    fun withoutMacrosAPassMacroIsText() {
        val block = leaf("[subs=-macros]\nUse pass:[<b>] here.")
        assertEquals("Use pass:[<b>] here.", assertIs<InlineText>(block.inlines.single()).value)
    }

    @Test
    fun codeFenceTakesSubs() {
        assertIs<InlineSpan>(leaf("[subs=+quotes]\n```\n*x*\n```").inlines.single())
    }
}
