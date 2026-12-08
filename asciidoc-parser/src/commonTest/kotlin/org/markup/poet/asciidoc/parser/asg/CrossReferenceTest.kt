package org.markup.poet.asciidoc.parser.asg

import org.markup.poet.asciidoc.asg.InlineRef
import org.markup.poet.asciidoc.asg.InlineSpan
import org.markup.poet.asciidoc.asg.InlineText
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.RefVariant
import org.markup.poet.asciidoc.asg.SectionBlock
import org.markup.poet.asciidoc.asg.plainText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The `xref:` macro, escaped references and macros, and where block ids attach. */
class CrossReferenceTest {
    private val parser = BlockTreeParser()

    private fun sections(source: String) = parser.parseDocument(source).blocks.filterIsInstance<SectionBlock>()

    @Test
    fun xrefMacroIsAReferenceLikeTheShorthand() {
        val ref = assertIs<InlineRef>(parser.parseInline("xref:chapter.adoc#my-section[Section *Title*]").single())
        assertEquals(RefVariant.XREF, ref.variant)
        assertEquals("chapter.adoc#my-section", ref.target)
        assertEquals("Section ", assertIs<InlineText>(ref.inlines[0]).value)
        assertIs<InlineSpan>(ref.inlines[1])
    }

    @Test
    fun xrefMacroWithEmptyBracketsHasNoText() {
        val inlines = parser.parseInline("Macro: xref:other.adoc#target[].")
        val ref = assertIs<InlineRef>(inlines[1])
        assertEquals("other.adoc#target", ref.target)
        assertTrue(ref.inlines.isEmpty())
        assertEquals(".", assertIs<InlineText>(inlines[2]).value)
    }

    @Test
    fun escapedShorthandStaysAsText() {
        assertEquals("(<<ref>>)", assertIs<InlineText>(parser.parseInline("(\\<<ref>>)").single()).value)
        val withText = parser.parseInline("See \\<<section-id, this section>>")
        assertEquals("See <<section-id, this section>>", assertIs<InlineText>(withText.single()).value)
    }

    @Test
    fun escapedMacroStaysAsText() {
        assertEquals(
            "An xref:document.adoc[link text] here",
            assertIs<InlineText>(parser.parseInline("An \\xref:document.adoc[link text] here").single()).value,
        )
        assertEquals(
            "image:photo.png[alt text]",
            assertIs<InlineText>(parser.parseInline("\\image:photo.png[alt text]").single()).value,
        )
    }

    @Test
    fun backslashBeforeOrdinaryTextIsKept() {
        assertEquals("a \\word: b", assertIs<InlineText>(parser.parseInline("a \\word: b").single()).value)
    }

    @Test
    fun idAttachesAcrossBlankLines() {
        val source = "== First\n\nBody.\n\n[[anchor]]\n\n== Second\n\n[#short]\n\n\n== Third\n\n[id=long]\n \t\n== Fourth"
        assertEquals(listOf(null, "anchor", "short", "long"), sections(source).map { it.metadata?.id })
    }

    @Test
    fun idAboveASiblingSectionIsNotLostAtTheEndOfTheSectionBefore() {
        val source = "== One\n\n=== Nested\n\ntext\n\n[#two]\n== Two"
        val (one, two) = sections(source)
        assertNull(one.metadata)
        assertEquals("two", two.metadata?.id)
        assertEquals("Nested", plainText(assertIs<SectionBlock>(one.blocks.single()).title))
    }

    @Test
    fun idAttributeIsNotKeptAsNamedAttribute() {
        val block = assertIs<LeafBlock>(parser.parseDocument("[id=p1,role=lead]\nText").blocks.single())
        assertEquals("p1", block.metadata?.id)
        assertEquals(mapOf("role" to "lead"), block.metadata?.named)
    }

    @Test
    fun attributesAttachToAParagraphAfterABlankLine() {
        val block = assertIs<LeafBlock>(parser.parseDocument("[#p1]\n\nText").blocks.single())
        assertEquals("p1", block.metadata?.id)
    }
}
