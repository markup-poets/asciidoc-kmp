package org.markup.poet.asciidoc.parser.asg

import org.markup.poet.asciidoc.asg.CommentBlock
import org.markup.poet.asciidoc.asg.ConditionalBlock
import org.markup.poet.asciidoc.asg.ConditionalVariant
import org.markup.poet.asciidoc.asg.IncludeBlock
import org.markup.poet.asciidoc.asg.InlineMacro
import org.markup.poet.asciidoc.asg.InlineRef
import org.markup.poet.asciidoc.asg.InlineSpan
import org.markup.poet.asciidoc.asg.InlineText
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.LeafBlockName
import org.markup.poet.asciidoc.asg.ListBlock
import org.markup.poet.asciidoc.asg.ListVariant
import org.markup.poet.asciidoc.asg.ParentBlock
import org.markup.poet.asciidoc.asg.ParentBlockName
import org.markup.poet.asciidoc.asg.Position
import org.markup.poet.asciidoc.asg.RefVariant
import org.markup.poet.asciidoc.asg.SectionBlock
import org.markup.poet.asciidoc.asg.SpanForm
import org.markup.poet.asciidoc.asg.SpanVariant
import org.markup.poet.asciidoc.asg.plainText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Unit-level mirror of the official TCK fixture semantics. The official Node
 * harness (`./run-official-tck.sh`) is the conformance gate; these tests keep
 * the same behaviors covered in the fast Gradle loop.
 */
class BlockTreeParserTest {

    private val parser = BlockTreeParser()

    @Test
    fun singleLineParagraphHasInclusiveLocations() {
        val doc = parser.parseDocument("body only")
        val paragraph = assertIs<LeafBlock>(doc.blocks.single())
        assertEquals(LeafBlockName.PARAGRAPH, paragraph.name)
        val text = assertIs<InlineText>(paragraph.inlines.single())
        assertEquals("body only", text.value)
        assertEquals(Position(1, 1), text.location?.start)
        assertEquals(Position(1, 9), text.location?.end)
        assertEquals(Position(1, 9), doc.location?.end)
    }

    @Test
    fun multiLineParagraphCoalescesIntoOneTextNodeWithNewline() {
        val doc = parser.parseDocument("line one\nline two!")
        val paragraph = assertIs<LeafBlock>(doc.blocks.single())
        val text = assertIs<InlineText>(paragraph.inlines.single())
        assertEquals("line one\nline two!", text.value)
        assertEquals(Position(2, 9), text.location?.end)
    }

    @Test
    fun emptyLinesSeparateSiblingParagraphs() {
        val doc = parser.parseDocument("first\n\n\nsecond")
        assertEquals(2, doc.blocks.size)
        val second = assertIs<LeafBlock>(doc.blocks[1])
        assertEquals(Position(4, 1), second.location?.start)
    }

    @Test
    fun documentHeaderWithTitleAndAttributes() {
        val doc = parser.parseDocument("= Document Title\n:icons: font\n:toc:\n")
        val header = doc.header!!
        val title = assertIs<InlineText>(header.title.single())
        assertEquals("Document Title", title.value)
        assertEquals(Position(1, 3), title.location?.start)
        assertEquals(Position(1, 16), title.location?.end)
        assertEquals(Position(3, 5), header.location?.end)
        assertEquals(mapOf("icons" to "font", "toc" to ""), doc.attributes)
    }

    @Test
    fun headerBodyDocument() {
        val doc = parser.parseDocument("= Document Title\n\nbody")
        assertEquals(Position(1, 16), doc.header?.location?.end)
        val paragraph = assertIs<LeafBlock>(doc.blocks.single())
        assertEquals(Position(3, 1), paragraph.location?.start)
    }

    @Test
    fun sectionNestsItsBlocksAndTitleInlines() {
        val doc = parser.parseDocument("== Section Title\n\nparagraph")
        val section = assertIs<SectionBlock>(doc.blocks.single())
        assertEquals(1, section.level)
        val title = assertIs<InlineText>(section.title.single())
        assertEquals(Position(1, 4), title.location?.start)
        assertEquals(Position(1, 16), title.location?.end)
        val child = assertIs<LeafBlock>(section.blocks.single())
        assertEquals(Position(3, 1), child.location?.start)
        assertEquals(Position(3, 9), section.location?.end)
    }

    @Test
    fun siblingSectionsDoNotNest() {
        val doc = parser.parseDocument("== One\n\ntext\n\n== Two\n\nmore")
        assertEquals(2, doc.blocks.size)
        val second = assertIs<SectionBlock>(doc.blocks[1])
        assertEquals("Two", assertIs<InlineText>(second.title.single()).value)
    }

    @Test
    fun deeperSectionNestsInsideShallowerOne() {
        val doc = parser.parseDocument("== Outer\n\n=== Inner\n\ntext")
        val outer = assertIs<SectionBlock>(doc.blocks.single())
        val inner = assertIs<SectionBlock>(outer.blocks.single())
        assertEquals(2, inner.level)
    }

    @Test
    fun constrainedStrongSpanIncludesDelimitersInLocation() {
        val inlines = parser.parseInline("*s*")
        val span = assertIs<InlineSpan>(inlines.single())
        assertEquals(SpanVariant.STRONG, span.variant)
        assertEquals(SpanForm.CONSTRAINED, span.form)
        assertEquals(Position(1, 1), span.location?.start)
        assertEquals(Position(1, 3), span.location?.end)
        val inner = assertIs<InlineText>(span.inlines.single())
        assertEquals(Position(1, 2), inner.location?.start)
        assertEquals(Position(1, 2), inner.location?.end)
    }

    @Test
    fun listingBlockKeepsDelimitersOutOfContentLocation() {
        val doc = parser.parseDocument("----\none\ntwo\n----")
        val listing = assertIs<LeafBlock>(doc.blocks.single())
        assertEquals(LeafBlockName.LISTING, listing.name)
        assertEquals("----", listing.delimiter)
        val text = assertIs<InlineText>(listing.inlines.single())
        assertEquals("one\ntwo", text.value)
        assertEquals(Position(2, 1), text.location?.start)
        assertEquals(Position(3, 3), text.location?.end)
        assertEquals(Position(1, 1), listing.location?.start)
        assertEquals(Position(4, 4), listing.location?.end)
    }

    @Test
    fun unorderedListUsesMarkerAndPrincipal() {
        val doc = parser.parseDocument("* phone\n* wallet")
        val list = assertIs<ListBlock>(doc.blocks.single())
        assertEquals("*", list.marker)
        assertEquals(2, list.items.size)
        val first = list.items[0]
        assertEquals("*", first.marker)
        val principal = assertIs<InlineText>(first.principal.single())
        assertEquals("phone", principal.value)
        assertEquals(Position(1, 3), principal.location?.start)
    }

    @Test
    fun sidebarContainsNestedBlocks() {
        val doc = parser.parseDocument("****\n* phone\n* wallet\n****")
        val sidebar = assertIs<ParentBlock>(doc.blocks.single())
        assertEquals(ParentBlockName.SIDEBAR, sidebar.name)
        assertEquals("****", sidebar.delimiter)
        assertIs<ListBlock>(sidebar.blocks.single())
        assertEquals(Position(4, 4), sidebar.location?.end)
    }

    @Test
    fun inlineMacroIsParsedWithTargetAndAttributes() {
        val inlines = parser.parseInline("see issue:123[title=Bug, urgent] now")
        assertEquals(3, inlines.size)
        val macro = assertIs<org.markup.poet.asciidoc.asg.InlineMacro>(inlines[1])
        assertEquals("issue", macro.name)
        assertEquals("123", macro.target)
        assertEquals(listOf("urgent"), macro.positional)
        assertEquals(mapOf("title" to "Bug"), macro.named)
        assertEquals("see ", assertIs<InlineText>(inlines[0]).value)
        assertEquals(" now", assertIs<InlineText>(inlines[2]).value)
    }

    @Test
    fun urlSchemesAreNotParsedAsInlineMacros() {
        val inlines = parser.parseInline("visit https://example.com[site] please")
        // Autolinks are not implemented yet; the URL must stay plain text, not become a macro.
        assertTrue(inlines.filterIsInstance<org.markup.poet.asciidoc.asg.InlineMacro>().isEmpty())
    }

    @Test
    fun wordWithColonInsideIsNotAMacro() {
        val inlines = parser.parseInline("ratio 1:2[approx]")
        // "2[approx]" — the name candidate "2..." starts mid-word, so no macro.
        assertTrue(inlines.filterIsInstance<org.markup.poet.asciidoc.asg.InlineMacro>().isEmpty())
    }

    @Test
    fun plainDocumentHasNoHeader() {
        val doc = parser.parseDocument("just text")
        assertNull(doc.header)
        assertEquals(emptyMap(), doc.attributes)
    }

    // -----------------------------------------------------------------------
    // B7 breadth
    // -----------------------------------------------------------------------

    @Test
    fun nestedListAttachesToParentItem() {
        val doc = parser.parseDocument("* one\n** one-a\n** one-b\n* two")
        val list = assertIs<ListBlock>(doc.blocks.single())
        assertEquals(2, list.items.size)
        val nested = assertIs<ListBlock>(list.items[0].blocks.single())
        assertEquals("**", nested.marker)
        assertEquals(2, nested.items.size)
        assertEquals("two", assertIs<InlineText>(list.items[1].principal.single()).value)
    }

    @Test
    fun numberedMarkersFormOneOrderedList() {
        val doc = parser.parseDocument("1. first\n2. second\n3. third")
        val list = assertIs<ListBlock>(doc.blocks.single())
        assertEquals(org.markup.poet.asciidoc.asg.ListVariant.ORDERED, list.variant)
        assertEquals(3, list.items.size)
    }

    @Test
    fun descriptionListParsesTermsAndPrincipal() {
        val doc = parser.parseDocument("CPU:: does the computing\nRAM:: remembers things")
        val dlist = assertIs<org.markup.poet.asciidoc.asg.DListBlock>(doc.blocks.single())
        assertEquals(2, dlist.items.size)
        val first = dlist.items[0]
        assertEquals("CPU", assertIs<InlineText>(first.terms.single().single()).value)
        assertEquals("does the computing", assertIs<InlineText>(first.principal.single()).value)
    }

    @Test
    fun descriptionOnFollowingLineBelongsToTerm() {
        val doc = parser.parseDocument("CPU::\nthe brain of the machine")
        val dlist = assertIs<org.markup.poet.asciidoc.asg.DListBlock>(doc.blocks.single())
        assertEquals(
            "the brain of the machine",
            assertIs<InlineText>(dlist.items.single().principal.single()).value,
        )
    }

    @Test
    fun admonitionParagraphBecomesAdmonitionBlock() {
        val doc = parser.parseDocument("NOTE: remember this")
        val admonition = assertIs<ParentBlock>(doc.blocks.single())
        assertEquals(ParentBlockName.ADMONITION, admonition.name)
        assertEquals("note", admonition.variant)
        assertNull(admonition.delimiter)
        val paragraph = assertIs<LeafBlock>(admonition.blocks.single())
        val text = assertIs<InlineText>(paragraph.inlines.single())
        assertEquals("remember this", text.value)
        assertEquals(Position(1, 7), text.location?.start)
    }

    @Test
    fun admonitionStyleOnExampleBlock() {
        val doc = parser.parseDocument("[WARNING]\n====\ncareful now\n====")
        val admonition = assertIs<ParentBlock>(doc.blocks.single())
        assertEquals(ParentBlockName.ADMONITION, admonition.name)
        assertEquals("warning", admonition.variant)
        assertEquals("====", admonition.delimiter)
        assertIs<LeafBlock>(admonition.blocks.single())
    }

    @Test
    fun breaksAreParsed() {
        val doc = parser.parseDocument("before\n\n'''\n\n<<<\n\nafter")
        assertEquals(4, doc.blocks.size)
        val thematic = assertIs<org.markup.poet.asciidoc.asg.BreakBlock>(doc.blocks[1])
        assertEquals(org.markup.poet.asciidoc.asg.BreakVariant.THEMATIC, thematic.variant)
        val page = assertIs<org.markup.poet.asciidoc.asg.BreakBlock>(doc.blocks[2])
        assertEquals(org.markup.poet.asciidoc.asg.BreakVariant.PAGE, page.variant)
    }

    @Test
    fun imageBlockMacroIsParsed() {
        val doc = parser.parseDocument("image::diagram.svg[Architecture]")
        val macro = assertIs<org.markup.poet.asciidoc.asg.BlockMacro>(doc.blocks.single())
        assertEquals(org.markup.poet.asciidoc.asg.BlockMacroName.IMAGE, macro.name)
        assertEquals("diagram.svg", macro.target)
        assertEquals("Architecture", macro.metadata?.positional?.firstOrNull())
    }

    @Test
    fun shorthandMetadataAndTitleAttachToBlock() {
        val doc = parser.parseDocument(".Listing Title\n[source#main.primary%nowrap,kotlin]\n----\nfun x() {}\n----")
        val listing = assertIs<LeafBlock>(doc.blocks.single())
        val metadata = listing.metadata!!
        assertEquals("source", metadata.positional.firstOrNull())
        assertEquals("kotlin", metadata.positional.getOrNull(1))
        assertEquals("main", metadata.id)
        assertEquals(listOf("primary"), metadata.roles)
        assertEquals(listOf("nowrap"), metadata.options)
        assertEquals("Listing Title", assertIs<InlineText>(metadata.title!!.single()).value)
    }

    @Test
    fun discreteHeadingOpensNoSection() {
        val doc = parser.parseDocument("[discrete]\n== Standalone\n\ntext after")
        assertEquals(2, doc.blocks.size)
        val heading = assertIs<org.markup.poet.asciidoc.asg.DiscreteHeading>(doc.blocks[0])
        assertEquals(1, heading.level)
        assertEquals("Standalone", assertIs<InlineText>(heading.title.single()).value)
        assertIs<LeafBlock>(doc.blocks[1]) // paragraph is a sibling, not a section child
    }

    @Test
    fun bareUrlBecomesLinkRef() {
        val inlines = parser.parseInline("docs at https://example.com/spec. done")
        val ref = inlines.filterIsInstance<org.markup.poet.asciidoc.asg.InlineRef>().single()
        assertEquals("https://example.com/spec", ref.target) // trailing dot stays outside
        assertEquals(org.markup.poet.asciidoc.asg.RefVariant.LINK, ref.variant)
    }

    @Test
    fun urlWithBracketTextBecomesLabeledLink() {
        val inlines = parser.parseInline("see https://example.com[the site] now")
        val ref = inlines.filterIsInstance<org.markup.poet.asciidoc.asg.InlineRef>().single()
        assertEquals("https://example.com", ref.target)
        assertEquals("the site", assertIs<InlineText>(ref.inlines.single()).value)
    }

    @Test
    fun definedAttributeReferenceIsSubstituted() {
        val doc = parser.parseDocument("= T\n:product: Markup Poet\n\nuse {product} and {undefined} here")
        val paragraph = assertIs<LeafBlock>(doc.blocks.single())
        // The substituted value is part of the running text: one text node.
        val text = assertIs<InlineText>(paragraph.inlines.single())
        assertEquals("use Markup Poet and {undefined} here", text.value)
        assertEquals(Position(4, 1), text.location?.start)
        assertEquals(Position(4, 34), text.location?.end)
    }

    // -----------------------------------------------------------------------
    // Include directives
    // -----------------------------------------------------------------------

    @Test
    fun includeDirectiveBecomesIncludeBlock() {
        val doc = parser.parseDocument("include::chapters/intro.adoc[]")
        val include = assertIs<IncludeBlock>(doc.blocks.single())
        assertEquals("chapters/intro.adoc", include.path)
        assertNull(include.lineRange)
        assertEquals(emptyMap(), include.attributes)
        assertEquals(Position(1, 1), include.location?.start)
        assertEquals(Position(1, 30), include.location?.end)
    }

    @Test
    fun includeWithLinesAttributeGetsLineRange() {
        val doc = parser.parseDocument("include::part.adoc[lines=2..5,leveloffset=+1]")
        val include = assertIs<IncludeBlock>(doc.blocks.single())
        assertEquals("part.adoc", include.path)
        assertEquals(2..5, include.lineRange)
        // All named attributes stay in the map, `lines` included.
        assertEquals(mapOf("lines" to "2..5", "leveloffset" to "+1"), include.attributes)
    }

    @Test
    fun includeWithSingleLineAttributeGetsDegenerateRange() {
        val doc = parser.parseDocument("include::part.adoc[lines=7]")
        val include = assertIs<IncludeBlock>(doc.blocks.single())
        assertEquals(7..7, include.lineRange)
    }

    @Test
    fun includeBetweenParagraphsSplitsThem() {
        val doc = parser.parseDocument("before\ninclude::x.adoc[]\nafter")
        assertEquals(3, doc.blocks.size)
        assertEquals("before", assertIs<InlineText>(assertIs<LeafBlock>(doc.blocks[0]).inlines.single()).value)
        assertIs<IncludeBlock>(doc.blocks[1])
        assertEquals("after", assertIs<InlineText>(assertIs<LeafBlock>(doc.blocks[2]).inlines.single()).value)
    }

    // -----------------------------------------------------------------------
    // Conditional directives
    // -----------------------------------------------------------------------

    @Test
    fun ifdefRegionWrapsEnclosedBlocks() {
        val doc = parser.parseDocument("ifdef::feature[]\nconditional content\nendif::[]")
        val conditional = assertIs<ConditionalBlock>(doc.blocks.single())
        assertEquals(ConditionalVariant.IFDEF, conditional.variant)
        assertEquals("feature", conditional.condition)
        assertTrue(conditional.elseBlocks.isEmpty())
        val paragraph = assertIs<LeafBlock>(conditional.blocks.single())
        assertEquals("conditional content", assertIs<InlineText>(paragraph.inlines.single()).value)
        assertEquals(Position(1, 1), conditional.location?.start)
        assertEquals(Position(3, 9), conditional.location?.end)
    }

    @Test
    fun ifndefRegionKeepsRawCondition() {
        val doc = parser.parseDocument("ifndef::attr1,attr2[]\ntext\nendif::[]")
        val conditional = assertIs<ConditionalBlock>(doc.blocks.single())
        assertEquals(ConditionalVariant.IFNDEF, conditional.variant)
        assertEquals("attr1,attr2", conditional.condition) // raw: evaluation is the processor's job
    }

    @Test
    fun nestedIfdefRegionsNest() {
        val doc = parser.parseDocument(
            "ifdef::outer[]\nouter text\n\nifdef::inner[]\ninner text\nendif::[]\nendif::[]",
        )
        val outer = assertIs<ConditionalBlock>(doc.blocks.single())
        assertEquals("outer", outer.condition)
        assertEquals(2, outer.blocks.size)
        val inner = assertIs<ConditionalBlock>(outer.blocks[1])
        assertEquals("inner", inner.condition)
        assertEquals(
            "inner text",
            assertIs<InlineText>(assertIs<LeafBlock>(inner.blocks.single()).inlines.single()).value,
        )
    }

    @Test
    fun singleLineIfdefWrapsContentAsOneParagraph() {
        val doc = parser.parseDocument("ifdef::debug[verbose *output* enabled]")
        val conditional = assertIs<ConditionalBlock>(doc.blocks.single())
        assertEquals(ConditionalVariant.IFDEF, conditional.variant)
        assertEquals("debug", conditional.condition)
        val paragraph = assertIs<LeafBlock>(conditional.blocks.single())
        assertEquals(LeafBlockName.PARAGRAPH, paragraph.name)
        assertEquals("verbose ", assertIs<InlineText>(paragraph.inlines[0]).value)
        assertIs<InlineSpan>(paragraph.inlines[1]) // inline markup inside the content is parsed
        assertEquals(" enabled", assertIs<InlineText>(paragraph.inlines[2]).value)
    }

    @Test
    fun ifevalRegionKeepsExpressionRaw() {
        val doc = parser.parseDocument("ifeval::[{version} >= \"2.0\"]\nnew feature\nendif::[]")
        val conditional = assertIs<ConditionalBlock>(doc.blocks.single())
        assertEquals(ConditionalVariant.IFEVAL, conditional.variant)
        assertEquals("{version} >= \"2.0\"", conditional.condition)
        assertIs<LeafBlock>(conditional.blocks.single())
    }

    @Test
    fun unclosedIfdefTakesRestOfInputAsBody() {
        val doc = parser.parseDocument("ifdef::attr[]\none\n\ntwo")
        val conditional = assertIs<ConditionalBlock>(doc.blocks.single())
        assertEquals(2, conditional.blocks.size)
        assertEquals(Position(4, 3), conditional.location?.end)
    }

    @Test
    fun strayEndifIsDroppedLeniently() {
        val doc = parser.parseDocument("endif::[]\ntext")
        val paragraph = assertIs<LeafBlock>(doc.blocks.single())
        assertEquals("text", assertIs<InlineText>(paragraph.inlines.single()).value)
    }

    @Test
    fun ifdefRegionInsideSectionStopsAtEndif() {
        val doc = parser.parseDocument("== Section\n\nifdef::a[]\nhidden\nendif::[]\n\nvisible")
        val section = assertIs<SectionBlock>(doc.blocks.single())
        assertEquals(2, section.blocks.size)
        val conditional = assertIs<ConditionalBlock>(section.blocks[0])
        assertEquals(1, conditional.blocks.size)
        assertEquals(
            "visible",
            assertIs<InlineText>(assertIs<LeafBlock>(section.blocks[1]).inlines.single()).value,
        )
    }

    @Test
    fun sectionInsideIfdefRegionEndsAtEndif() {
        val doc = parser.parseDocument("ifdef::a[]\n== Hidden Section\n\ntext\nendif::[]\n\nvisible")
        assertEquals(2, doc.blocks.size)
        val conditional = assertIs<ConditionalBlock>(doc.blocks[0])
        val section = assertIs<SectionBlock>(conditional.blocks.single())
        assertIs<LeafBlock>(section.blocks.single())
        assertEquals(
            "visible",
            assertIs<InlineText>(assertIs<LeafBlock>(doc.blocks[1]).inlines.single()).value,
        )
    }

    // -----------------------------------------------------------------------
    // Callout lists
    // -----------------------------------------------------------------------

    @Test
    fun calloutLinesFormCalloutList() {
        val doc = parser.parseDocument("----\nfun x() {} <1>\nval y = 1 <2>\n----\n<1> a function\n<2> a value")
        assertEquals(2, doc.blocks.size)
        val listing = assertIs<LeafBlock>(doc.blocks[0])
        // Verbatim content stays plain text: markers are NOT turned into InlineCallout.
        assertEquals("fun x() {} <1>\nval y = 1 <2>", assertIs<InlineText>(listing.inlines.single()).value)
        val list = assertIs<ListBlock>(doc.blocks[1])
        assertEquals(ListVariant.CALLOUT, list.variant)
        assertEquals("<1>", list.marker)
        assertEquals(2, list.items.size)
        assertEquals("<1>", list.items[0].marker)
        assertEquals("a function", assertIs<InlineText>(list.items[0].principal.single()).value)
        assertEquals("<2>", list.items[1].marker)
        assertEquals(Position(5, 1), list.location?.start)
        assertEquals(Position(6, 11), list.location?.end)
    }

    @Test
    fun autoNumberedCalloutMarkersAreKeptRaw() {
        val doc = parser.parseDocument("<.> first\n<.> second")
        val list = assertIs<ListBlock>(doc.blocks.single())
        assertEquals(ListVariant.CALLOUT, list.variant)
        assertEquals(listOf("<.>", "<.>"), list.items.map { it.marker })
    }

    @Test
    fun calloutListAfterABlankLineFollowsTheParagraph() {
        val doc = parser.parseDocument("some text\n\n<1> explanation")
        assertEquals(2, doc.blocks.size)
        assertIs<LeafBlock>(doc.blocks[0])
        assertIs<ListBlock>(doc.blocks[1])
    }

    /** As in Asciidoctor and the TCK (`paragraph/non-interrupting-lines`): only a delimiter ends a paragraph early. */
    @Test
    fun listItemHeadingAndBreakLinesDoNotInterruptAParagraph() {
        val doc = parser.parseDocument("A paragraph.\n* not a list item\n== Not a heading\n<1> not a callout\n\'\'\'")
        val paragraph = assertIs<LeafBlock>(doc.blocks.single())
        assertEquals("A paragraph.\n* not a list item\n== Not a heading\n<1> not a callout\n\'\'\'", plainText(paragraph.inlines))
    }

    /** TCK `span/strong/constrained-containing-unconstrained`. */
    @Test
    fun constrainedSpanMayContainAnUnconstrainedSpan() {
        val outer = assertIs<InlineSpan>(parser.parseInline("*very **s**trong*").single())
        assertEquals(SpanForm.CONSTRAINED, outer.form)
        val inner = assertIs<InlineSpan>(outer.inlines[1])
        assertEquals(SpanForm.UNCONSTRAINED, inner.form)
        assertEquals("very strong", plainText(outer.inlines))
    }

    @Test
    fun aDelimiterStillEndsAParagraph() {
        val doc = parser.parseDocument("A paragraph.\n----\ncode\n----")
        assertEquals(2, doc.blocks.size)
    }

    @Test
    fun theNextListItemEndsAParagraphAttachedToAnItem() {
        val doc = parser.parseDocument("* one\n+\nattached\n* two")
        val list = assertIs<ListBlock>(doc.blocks.single())
        assertEquals(2, list.items.size)
    }

    // -----------------------------------------------------------------------
    // Xref shorthand
    // -----------------------------------------------------------------------

    @Test
    fun xrefShorthandBecomesXrefRef() {
        val inlines = parser.parseInline("see <<intro>> now")
        assertEquals(3, inlines.size)
        val ref = assertIs<InlineRef>(inlines[1])
        assertEquals(RefVariant.XREF, ref.variant)
        assertEquals("intro", ref.target)
        assertTrue(ref.inlines.isEmpty())
        // The location includes the `<<`/`>>` delimiters.
        assertEquals(Position(1, 5), ref.location?.start)
        assertEquals(Position(1, 13), ref.location?.end)
    }

    @Test
    fun xrefShorthandWithCustomText() {
        val inlines = parser.parseInline("<<intro,the intro>>")
        val ref = assertIs<InlineRef>(inlines.single())
        assertEquals("intro", ref.target)
        val label = assertIs<InlineText>(ref.inlines.single())
        assertEquals("the intro", label.value)
        assertEquals(Position(1, 9), label.location?.start)
        assertEquals(Position(1, 17), label.location?.end)
    }

    @Test
    fun xrefMacroTargetMayContainColons() {
        val inlines = parser.parseInline("see xref:recipes:tips.adoc[the tips]")
        val ref = assertIs<InlineRef>(inlines[1])
        assertEquals(RefVariant.XREF, ref.variant)
        assertEquals("recipes:tips.adoc", ref.target)
        assertEquals("the tips", assertIs<InlineText>(ref.inlines.single()).value)
    }

    @Test
    fun xrefDoesNotFireInsideCodeSpans() {
        val inlines = parser.parseInline("`<<intro>>`")
        val span = assertIs<InlineSpan>(inlines.single())
        assertEquals(SpanVariant.CODE, span.variant)
        assertEquals("<<intro>>", assertIs<InlineText>(span.inlines.single()).value)
    }

    @Test
    fun inlineMacroDoesNotFireInsideCodeSpans() {
        // A literal syntax example quoted in backticks (e.g. documenting include:: usage)
        // must stay literal text, not become a live InlineMacro that later processing
        // tries to expand/resolve as if it were a real directive.
        val inlines = parser.parseInline("see `include::foo.adoc[]` for the syntax")
        val span = assertIs<InlineSpan>(inlines.filterIsInstance<InlineSpan>().single())
        assertEquals(SpanVariant.CODE, span.variant)
        assertEquals("include::foo.adoc[]", assertIs<InlineText>(span.inlines.single()).value)
        assertTrue(inlines.filterIsInstance<InlineMacro>().isEmpty())
    }

    @Test
    fun tripleAngleBracketIsNotAnXref() {
        val inlines = parser.parseInline("a <<<b>> c")
        assertTrue(inlines.filterIsInstance<InlineRef>().isEmpty())
    }

    @Test
    fun unclosedDoubleAngleStaysPlainText() {
        val inlines = parser.parseInline("shift << left")
        val text = assertIs<InlineText>(inlines.single())
        assertEquals("shift << left", text.value)
    }

    // -----------------------------------------------------------------------
    // Mixed document
    // -----------------------------------------------------------------------

    @Test
    fun headingWithSevenMarkersFallsBackToParagraph() {
        val doc = parser.parseDocument("======= Too deep\n\nafter")
        val paragraph = assertIs<LeafBlock>(doc.blocks.first())
        assertEquals(LeafBlockName.PARAGRAPH, paragraph.name)
        assertEquals("======= Too deep", assertIs<InlineText>(paragraph.inlines.single()).value)
        assertTrue(doc.blocks.none { it is SectionBlock })
    }

    @Test
    fun headingWithSixMarkersStillOpensASection() {
        val doc = parser.parseDocument("====== Level 5")
        val section = assertIs<SectionBlock>(doc.blocks.single())
        assertEquals(5, section.level)
    }

    @Test
    fun sevenMarkerLineInsideParagraphStaysInParagraph() {
        val doc = parser.parseDocument("first line\n======= not a heading\nlast line")
        val paragraph = assertIs<LeafBlock>(doc.blocks.single())
        assertEquals(
            "first line\n======= not a heading\nlast line",
            assertIs<InlineText>(paragraph.inlines.single()).value,
        )
    }

    @Test
    fun authorLineBelowTitleBecomesAuthorAttributes() {
        val doc = parser.parseDocument("= Title\nJane Mary Doe <jane@example.com>\n:toc:\n\nbody")
        assertEquals("Jane Mary Doe", doc.attributes["author"])
        assertEquals("jane@example.com", doc.attributes["email"])
        assertEquals("Jane", doc.attributes["firstname"])
        assertEquals("Mary", doc.attributes["middlename"])
        assertEquals("Doe", doc.attributes["lastname"])
        assertEquals("JMD", doc.attributes["authorinitials"])
        assertEquals("", doc.attributes["toc"])
        val paragraph = assertIs<LeafBlock>(doc.blocks.single())
        assertEquals("body", assertIs<InlineText>(paragraph.inlines.single()).value)
    }

    @Test
    fun authorLineWithoutEmailNeedsTwoCapitalizedWords() {
        val doc = parser.parseDocument("= Title\nJohn Doe\n\nbody")
        assertEquals("John Doe", doc.attributes["author"])
        assertNull(doc.attributes["email"])
    }

    @Test
    fun anyLineDirectlyBelowTitleIsTheAuthorLine() {
        // As in Asciidoctor: the line below the title is the author line whatever it
        // looks like. A name of more than three words is not split.
        val doc = parser.parseDocument("= Title\nsome ordinary text right below")
        assertEquals("some ordinary text right below", doc.attributes["author"])
        assertEquals("some ordinary text right below", doc.header?.authors?.single()?.firstname)
        assertTrue(doc.blocks.isEmpty())
    }

    @Test
    fun structuralLineBelowTitleIsNotAnAuthorLine() {
        val doc = parser.parseDocument("= Title\n== Section\n\ntext")
        assertNull(doc.attributes["author"])
        assertIs<SectionBlock>(doc.blocks.single())
    }

    @Test
    fun authorShapedParagraphInBodyIsNotAuthorMetadata() {
        val doc = parser.parseDocument("= Title\n\nJohn Doe <john@example.com>")
        assertNull(doc.attributes["author"])
        assertIs<LeafBlock>(doc.blocks.single())
    }

    @Test
    fun revisionLineBelowAuthorLineBecomesRevisionAttributes() {
        val doc = parser.parseDocument("= Title\nJane Doe <jane@example.com>\nv1.0, 2026-01-05: First draft\n:toc:\n\nbody")
        assertEquals("1.0", doc.attributes["revnumber"])
        assertEquals("2026-01-05", doc.attributes["revdate"])
        assertEquals("First draft", doc.attributes["revremark"])
        assertEquals("", doc.attributes["toc"])
        assertEquals(4, doc.header?.location?.end?.line)
        val paragraph = assertIs<LeafBlock>(doc.blocks.single())
        assertEquals("body", assertIs<InlineText>(paragraph.inlines.single()).value)
    }

    @Test
    fun revisionLineFormsWithoutAllParts() {
        fun revision(line: String) = parser.parseDocument("= Title\nJane Doe\n$line\n\nbody").attributes
            .filterKeys { it.startsWith("rev") }

        assertEquals(mapOf("revnumber" to "1.0", "revdate" to "2026"), revision("v1.0, 2026"))
        assertEquals(mapOf("revnumber" to "2.1"), revision("v2.1"))
        assertEquals(mapOf("revdate" to "2026-01-05"), revision("2026-01-05"))
        assertEquals(mapOf("revnumber" to "3", "revdate" to "2026-01-05"), revision("3, 2026-01-05"))
        assertEquals(mapOf("revnumber" to "1.0", "revremark" to "Draft"), revision("v1.0: Draft"))
        // A time of day is not a remark separator.
        assertEquals(mapOf("revnumber" to "1.0", "revdate" to "2026-01-05 10:30"), revision("v1.0, 2026-01-05 10:30"))
    }

    @Test
    fun revisionLineIsOnlyReadBelowAnAuthorLine() {
        // The first line below the title is always the author line.
        val doc = parser.parseDocument("= Title\nv1.0, 2026")
        assertNull(doc.attributes["revnumber"])
        assertEquals("v1.0, 2026", doc.attributes["author"])
    }

    // --- Header: authors and attributes (cases from acdc's fixtures, github.com/nlopes/acdc) ---

    @Test
    fun authorLineWithSeveralAuthors() {
        val doc = parser.parseDocument(
            "= Title\nLorn_Kismet R. Lee <kismet@asciidoctor.org>; Norberto M. Lopes <nlopesml@gmail.com>\n\nbody",
        )
        val authors = doc.header!!.authors
        assertEquals(2, authors.size)
        assertEquals("Lorn Kismet", authors[0].firstname)
        assertEquals("R.", authors[0].middlename)
        assertEquals("Lee", authors[0].lastname)
        assertEquals("LRL", authors[0].initials)
        assertEquals("kismet@asciidoctor.org", authors[0].address)
        assertEquals("2", doc.attributes["authorcount"])
        assertEquals("Lorn Kismet R. Lee, Norberto M. Lopes", doc.attributes["authors"])
        assertEquals("Norberto M. Lopes", doc.attributes["author_2"])
        assertEquals("nlopesml@gmail.com", doc.attributes["email_2"])
    }

    @Test
    fun authorAttributeCountsAsOneAuthor() {
        val doc = parser.parseDocument("= Title\n:author: Test Author\n\nbody")
        val author = doc.header!!.authors.single()
        assertEquals("Test", author.firstname)
        assertEquals("Author", author.lastname)
        assertEquals("TA", doc.attributes["authorinitials"])
        assertEquals("1", doc.attributes["authorcount"])
    }

    @Test
    fun attributeEntriesWithoutTitleSetDocumentAttributes() {
        val doc = parser.parseDocument(":a: 1\n\nBody text uses {a}.")
        assertNull(doc.header)
        assertEquals("1", doc.attributes["a"])
        assertEquals("Body text uses 1.", assertIs<InlineText>(assertIs<LeafBlock>(doc.blocks.single()).inlines.single()).value)
    }

    @Test
    fun headerAttributesMayPrecedeTheTitleAndReferToEachOther() {
        val doc = parser.parseDocument("// comment\n:product: Acme\n:name: {product} Guide\n= {name}\n\nbody")
        assertEquals("Acme Guide", doc.attributes["name"])
        assertEquals("Acme Guide", assertIs<InlineText>(doc.header!!.title.single()).value)
    }

    @Test
    fun attributeCanBeUnsetAndContinuedOnTheNextLine() {
        val doc = parser.parseDocument("= T\n:gone: x\n:gone!:\n:!other:\n:long: one \\\ntwo\n\nbody")
        assertNull(doc.attributes["gone"])
        assertEquals(setOf("gone", "other"), doc.unsetAttributes)
        assertEquals("one two", doc.attributes["long"])
    }

    @Test
    fun attributeSetWithoutValueResolvesToNothing() {
        val doc = parser.parseDocument(":flag:\n\nHas flag: {flag}")
        assertEquals("Has flag: ", assertIs<InlineText>(assertIs<LeafBlock>(doc.blocks.single()).inlines.single()).value)
    }

    @Test
    fun ordinaryTextBelowAuthorLineIsNotARevisionLine() {
        val doc = parser.parseDocument("= Title\nJane Doe\nversion notes follow")
        assertNull(doc.attributes["revnumber"])
        assertNull(doc.attributes["revdate"])
        assertIs<LeafBlock>(doc.blocks.single())
    }

    @Test
    fun listContinuationAttachesParagraphToItem() {
        val doc = parser.parseDocument("* first\n+\nattached paragraph\n* second")
        val list = assertIs<ListBlock>(doc.blocks.single())
        assertEquals(2, list.items.size)
        val attached = assertIs<LeafBlock>(list.items.first().blocks.single())
        assertEquals("attached paragraph", assertIs<InlineText>(attached.inlines.single()).value)
        assertTrue(list.items.last().blocks.isEmpty())
    }

    @Test
    fun listContinuationAttachesDelimitedBlockToItem() {
        val doc = parser.parseDocument("* first\n+\n----\ncode\n----\n* second")
        val list = assertIs<ListBlock>(doc.blocks.single())
        val listing = assertIs<LeafBlock>(list.items.first().blocks.single())
        assertEquals(LeafBlockName.LISTING, listing.name)
        assertEquals("code", assertIs<InlineText>(listing.inlines.single()).value)
        assertEquals("second", assertIs<InlineText>(list.items.last().principal.single()).value)
    }

    @Test
    fun linkMacroBecomesLinkRef() {
        val doc = parser.parseDocument("see link:https://example.com/a[the docs] now")
        val paragraph = assertIs<LeafBlock>(doc.blocks.single())
        val ref = paragraph.inlines.filterIsInstance<InlineRef>().single()
        assertEquals(RefVariant.LINK, ref.variant)
        assertEquals("https://example.com/a", ref.target)
        assertEquals("the docs", assertIs<InlineText>(ref.inlines.single()).value)
    }

    @Test
    fun linkMacroWithRelativeTargetAndEmptyText() {
        val doc = parser.parseDocument("link:index.html[]")
        val paragraph = assertIs<LeafBlock>(doc.blocks.single())
        val ref = assertIs<InlineRef>(paragraph.inlines.single())
        assertEquals("index.html", ref.target)
        assertEquals("index.html", assertIs<InlineText>(ref.inlines.single()).value)
    }

    @Test
    fun subscriptAndSuperscriptSpans() {
        val doc = parser.parseDocument("H~2~O and E=mc^2^")
        val paragraph = assertIs<LeafBlock>(doc.blocks.single())
        val spans = paragraph.inlines.filterIsInstance<InlineSpan>()
        assertEquals(listOf(SpanVariant.SUBSCRIPT, SpanVariant.SUPERSCRIPT), spans.map { it.variant })
        assertTrue(spans.all { it.form == SpanForm.UNCONSTRAINED })
        assertEquals("2", assertIs<InlineText>(spans[0].inlines.single()).value)
    }

    @Test
    fun subSupWithWhitespaceOrNoCloserStaysLiteral() {
        val doc = parser.parseDocument("a ~ b and 2^10 done")
        val paragraph = assertIs<LeafBlock>(doc.blocks.single())
        assertEquals("a ~ b and 2^10 done", assertIs<InlineText>(paragraph.inlines.single()).value)
    }

    @Test
    fun escapedSubSupDelimitersStayLiteral() {
        val doc = parser.parseDocument("""H\~2~O stays flat""")
        val paragraph = assertIs<LeafBlock>(doc.blocks.single())
        assertEquals("H~2~O stays flat", assertIs<InlineText>(paragraph.inlines.single()).value)
    }

    @Test
    fun mixedDocumentWithDirectivesAndCallouts() {
        val doc = parser.parseDocument(
            """
            = Title

            intro referencing <<setup>>

            include::setup.adoc[lines=1..3]

            ifdef::examples[]
            ----
            run() <1>
            ----
            <1> entry point
            endif::[]
            """.trimIndent(),
        )
        assertEquals(3, doc.blocks.size)
        val intro = assertIs<LeafBlock>(doc.blocks[0])
        assertEquals("setup", assertIs<InlineRef>(intro.inlines[1]).target)
        val include = assertIs<IncludeBlock>(doc.blocks[1])
        assertEquals("setup.adoc", include.path)
        assertEquals(1..3, include.lineRange)
        val conditional = assertIs<ConditionalBlock>(doc.blocks[2])
        assertEquals(2, conditional.blocks.size)
        assertEquals(LeafBlockName.LISTING, assertIs<LeafBlock>(conditional.blocks[0]).name)
        assertEquals(ListVariant.CALLOUT, assertIs<ListBlock>(conditional.blocks[1]).variant)
    }

    // --- Wrapped list-item text (#154) ---

    @Test
    fun listItemTextWrapsOntoFollowingLines() {
        val doc = parser.parseDocument("* item one\nwrapped text\n* item two")
        val list = assertIs<ListBlock>(doc.blocks.single())
        assertEquals(2, list.items.size)
        val text = assertIs<InlineText>(list.items[0].principal.single())
        assertEquals("item one\nwrapped text", text.value)
        assertEquals(Position(1, 3), text.location?.start)
        assertEquals(Position(2, 12), text.location?.end)
        assertEquals(Position(1, 1), list.items[0].location?.start)
        assertEquals(Position(2, 12), list.items[0].location?.end)
        assertEquals("item two", assertIs<InlineText>(list.items[1].principal.single()).value)
    }

    @Test
    fun indentedWrappedListLineDropsItsIndentation() {
        val doc = parser.parseDocument(". first\n  second *bold*")
        val list = assertIs<ListBlock>(doc.blocks.single())
        val principal = list.items.single().principal
        assertEquals("first\nsecond ", assertIs<InlineText>(principal[0]).value)
        val strong = assertIs<InlineSpan>(principal[1])
        assertEquals(Position(2, 10), strong.location?.start)
        assertEquals(Position(2, 15), strong.location?.end)
    }

    @Test
    fun wrappedListTextStopsAtBlankLineContinuationAndBlocks() {
        val blank = parser.parseDocument("* item\n\nparagraph")
        assertEquals(2, blank.blocks.size)
        assertIs<LeafBlock>(blank.blocks[1])

        val continuation = parser.parseDocument("* item\nmore\n+\n----\ncode\n----")
        val item = assertIs<ListBlock>(continuation.blocks.single()).items.single()
        assertEquals("item\nmore", assertIs<InlineText>(item.principal.single()).value)
        assertEquals(LeafBlockName.LISTING, assertIs<LeafBlock>(item.blocks.single()).name)

        val delimited = parser.parseDocument("* item\n----\ncode\n----")
        assertEquals(2, delimited.blocks.size)
        assertEquals("item", assertIs<InlineText>(assertIs<ListBlock>(delimited.blocks[0]).items.single().principal.single()).value)
    }

    @Test
    fun blockAnchorLineSetsTheIdOfTheBlockBelow() {
        val paragraph = assertIs<LeafBlock>(parser.parseDocument("[[note]]\ntext").blocks.single())
        assertEquals("note", paragraph.metadata?.id)
        assertEquals("text", assertIs<InlineText>(paragraph.inlines.single()).value)

        val section = assertIs<SectionBlock>(parser.parseDocument("[[top,The top]]\n[.lead]\n== Title").blocks.single())
        assertEquals("top", section.metadata?.id)
        assertEquals("The top", section.metadata?.named?.get("reftext"))
        assertEquals(listOf("lead"), section.metadata?.roles)

        // Not an anchor: stays text.
        val text = assertIs<LeafBlock>(parser.parseDocument("[[]]\ntext").blocks.single())
        assertEquals("[[]]\ntext", assertIs<InlineText>(text.inlines.single()).value)
    }

    @Test
    fun blockAttributesAfterListContinuationBelongToTheAttachedBlock() {
        // Used to throw NoSuchElementException ("List is empty"); found with acdc's
        // fixture compatibility_comment_contexts.adoc (github.com/nlopes/acdc).
        val listing = parser.parseDocument("* item\n+\n[source,kotlin]\n----\ncode\n----")
        val code = assertIs<LeafBlock>(assertIs<ListBlock>(listing.blocks.single()).items.single().blocks.single())
        assertEquals(LeafBlockName.LISTING, code.name)
        assertEquals(listOf("source", "kotlin"), code.metadata?.positional)

        val paragraph = parser.parseDocument("* item\n+\n[.lead]\nattached text")
        val attached = assertIs<LeafBlock>(assertIs<ListBlock>(paragraph.blocks.single()).items.single().blocks.single())
        assertEquals("attached text", assertIs<InlineText>(attached.inlines.single()).value)
        assertEquals(listOf("lead"), attached.metadata?.roles)

        // Nothing to attach: must not throw.
        parser.parseDocument("* item\n+\n[.attached]\n////\nhidden\n////\nafter")
        parser.parseDocument("* item\n+\n[.attached]")
    }

    @Test
    fun wrappedListTextKeepsNestedItemsNested() {
        val doc = parser.parseDocument("* parent\nwrapped\n** child\nalso wrapped\n* sibling")
        val list = assertIs<ListBlock>(doc.blocks.single())
        assertEquals(2, list.items.size)
        assertEquals("parent\nwrapped", assertIs<InlineText>(list.items[0].principal.single()).value)
        val nested = assertIs<ListBlock>(list.items[0].blocks.single())
        assertEquals("child\nalso wrapped", assertIs<InlineText>(nested.items.single().principal.single()).value)
    }

    // --- Comments (#154) ---

    @Test
    fun lineCommentBecomesCommentBlockNotParagraph() {
        val doc = parser.parseDocument("para\n\n// a comment\n\nnext")
        assertEquals(3, doc.blocks.size)
        val comment = assertIs<CommentBlock>(doc.blocks[1])
        assertEquals("a comment", comment.text)
        assertEquals(Position(3, 1), comment.location?.start)
        assertEquals(Position(3, 12), comment.location?.end)
        assertEquals("next", assertIs<InlineText>(assertIs<LeafBlock>(doc.blocks[2]).inlines.single()).value)
    }

    @Test
    fun adjacentLineCommentsFormOneCommentBlock() {
        val doc = parser.parseDocument("// one\n//two\n//")
        val comment = assertIs<CommentBlock>(doc.blocks.single())
        assertEquals("one\ntwo\n", comment.text)
        assertEquals(Position(3, 2), comment.location?.end)
    }

    @Test
    fun tripleSlashIsNotALineComment() {
        val doc = parser.parseDocument("/// not a comment")
        assertEquals("/// not a comment", assertIs<InlineText>(assertIs<LeafBlock>(doc.blocks.single()).inlines.single()).value)
    }

    @Test
    fun delimitedCommentBlockKeepsContentVerbatim() {
        val doc = parser.parseDocument("////\nhidden *text*\n\n== not a section\n////\n\nshown")
        assertEquals(2, doc.blocks.size)
        val comment = assertIs<CommentBlock>(doc.blocks[0])
        assertEquals("hidden *text*\n\n== not a section", comment.text)
        assertEquals(Position(1, 1), comment.location?.start)
        assertEquals(Position(5, 4), comment.location?.end)
        assertIs<LeafBlock>(doc.blocks[1])
    }

    @Test
    fun unterminatedCommentBlockRunsToEndOfInput() {
        val doc = parser.parseDocument("before\n\n////\nhidden\nmore")
        assertEquals(2, doc.blocks.size)
        assertEquals("hidden\nmore", assertIs<CommentBlock>(doc.blocks[1]).text)
    }

    @Test
    fun lineCommentInsideParagraphIsDropped() {
        val doc = parser.parseDocument("line one\n// hidden\nline *two*")
        val paragraph = assertIs<LeafBlock>(doc.blocks.single())
        assertEquals("line one\nline ", assertIs<InlineText>(paragraph.inlines[0]).value)
        val strong = assertIs<InlineSpan>(paragraph.inlines[1])
        assertEquals(Position(3, 6), strong.location?.start)
        assertEquals(Position(3, 10), paragraph.location?.end)
    }

    @Test
    fun commentBlockDelimiterEndsParagraph() {
        val doc = parser.parseDocument("text\n////\nhidden\n////")
        assertEquals(2, doc.blocks.size)
        assertEquals("text", assertIs<InlineText>(assertIs<LeafBlock>(doc.blocks[0]).inlines.single()).value)
        assertIs<CommentBlock>(doc.blocks[1])
    }

    @Test
    fun lineCommentBetweenListItemsDoesNotSplitTheList() {
        val doc = parser.parseDocument("* one\n// hidden\n* two\n** nested\n// hidden\n* three")
        val list = assertIs<ListBlock>(doc.blocks.single())
        assertEquals(3, list.items.size)
        assertEquals("one", assertIs<InlineText>(list.items[0].principal.single()).value)
    }

    @Test
    fun lineCommentAfterBlankLineSeparatesAdjacentLists() {
        val doc = parser.parseDocument("* one\n\n//\n\n* two")
        assertEquals(3, doc.blocks.size)
        assertIs<ListBlock>(doc.blocks[0])
        assertIs<CommentBlock>(doc.blocks[1])
        assertIs<ListBlock>(doc.blocks[2])
    }

    @Test
    fun commentKeepsBlockMetadataAttachedToTheNextBlock() {
        val doc = parser.parseDocument(".Title\n// note to self\n[source,kotlin]\n----\ncode\n----")
        assertEquals(2, doc.blocks.size)
        val listing = assertIs<LeafBlock>(doc.blocks[1])
        assertEquals(listOf("source", "kotlin"), listing.metadata?.positional)
        assertEquals("Title", assertIs<InlineText>(listing.metadata?.title?.single()).value)
    }

    @Test
    fun commentsAreNotParsedInsideVerbatimBlocks() {
        val doc = parser.parseDocument("----\n// kept\n////\n----")
        val listing = assertIs<LeafBlock>(doc.blocks.single())
        assertEquals("// kept\n////", assertIs<InlineText>(listing.inlines.single()).value)
    }

    @Test
    fun lineCommentsInTheDocumentHeaderAreSkipped() {
        val doc = parser.parseDocument("// license\n= Title\n// hidden\nJane Doe\n// hidden\n:key: value\n// hidden\n:other: x\n\nbody {key}")
        assertEquals("Title", assertIs<InlineText>(doc.header?.title?.single()).value)
        assertEquals("Jane Doe", doc.attributes["author"])
        assertEquals("value", doc.attributes["key"])
        assertEquals("x", doc.attributes["other"])
        assertEquals("body value", plainText(assertIs<LeafBlock>(doc.blocks.single()).inlines))
    }

    @Test
    fun leadingCommentWithoutTitleStaysInTheBody() {
        val doc = parser.parseDocument("// note\nbody")
        assertEquals(2, doc.blocks.size)
        assertIs<CommentBlock>(doc.blocks[0])
    }

    // --- List nesting by marker (#154) ---

    private fun itemTexts(list: ListBlock): List<String> = list.items.map { plainText(it.principal) }

    @Test
    fun differentMarkerNestsInTheCurrentItem() {
        val doc = parser.parseDocument("- dash\n* star\n. num\n- second dash")
        val dashes = assertIs<ListBlock>(doc.blocks.single())
        assertEquals(listOf("dash", "second dash"), itemTexts(dashes))
        val stars = assertIs<ListBlock>(dashes.items[0].blocks.single())
        assertEquals(ListVariant.UNORDERED, stars.variant)
        assertEquals(listOf("star"), itemTexts(stars))
        val numbers = assertIs<ListBlock>(stars.items[0].blocks.single())
        assertEquals(ListVariant.ORDERED, numbers.variant)
        assertEquals(listOf("num"), itemTexts(numbers))
    }

    @Test
    fun orderedListNestsInUnorderedItemAndBack() {
        // Fixture conformance-list-nesting-mixed.
        val doc = parser.parseDocument("* Item 1\n** Nested 1.1\n* Item 2\n. Ordered 2.1\n. Ordered 2.2\n* Item 3")
        val list = assertIs<ListBlock>(doc.blocks.single())
        assertEquals(listOf("Item 1", "Item 2", "Item 3"), itemTexts(list))
        assertEquals(listOf("Nested 1.1"), itemTexts(assertIs<ListBlock>(list.items[0].blocks.single())))
        val ordered = assertIs<ListBlock>(list.items[1].blocks.single())
        assertEquals(ListVariant.ORDERED, ordered.variant)
        assertEquals(listOf("Ordered 2.1", "Ordered 2.2"), itemTexts(ordered))
    }

    @Test
    fun markerOfAnEnclosingListReturnsToThatLevel() {
        val doc = parser.parseDocument("* a\n** b\n*** c\n* d\n** e")
        val top = assertIs<ListBlock>(doc.blocks.single())
        assertEquals(listOf("a", "d"), itemTexts(top))
        val second = assertIs<ListBlock>(top.items[0].blocks.single())
        assertEquals(listOf("b"), itemTexts(second))
        assertEquals(listOf("c"), itemTexts(assertIs<ListBlock>(second.items[0].blocks.single())))
        assertEquals(listOf("e"), itemTexts(assertIs<ListBlock>(top.items[1].blocks.single())))
    }

    @Test
    fun blankLineDoesNotSeparateListsButALineCommentDoes() {
        val fused = parser.parseDocument("* a\n\n. b")
        val list = assertIs<ListBlock>(fused.blocks.single())
        assertEquals(listOf("b"), itemTexts(assertIs<ListBlock>(list.items.single().blocks.single())))

        val separated = parser.parseDocument("* a\n\n//\n\n. b")
        assertEquals(3, separated.blocks.size)
        assertEquals(ListVariant.UNORDERED, assertIs<ListBlock>(separated.blocks[0]).variant)
        assertEquals(ListVariant.ORDERED, assertIs<ListBlock>(separated.blocks[2]).variant)
    }

    @Test
    fun blankLineBeforeADifferentMarkerNestsInTheDeepestItem() {
        // Same input and expected nesting as the acdc fixture block_monotonic_coverage.adoc
        // (https://github.com/nlopes/acdc, MIT OR Apache-2.0), where both its Asciidoctor
        // and draft modes agree.
        val doc = parser.parseDocument("* Item one\n* Item two\n** Nested item\n\n. First\n. Second\n.. Nested ordered")
        val list = assertIs<ListBlock>(doc.blocks.single())
        assertEquals(listOf("Item one", "Item two"), itemTexts(list))
        val nested = assertIs<ListBlock>(list.items[1].blocks.single())
        assertEquals(listOf("Nested item"), itemTexts(nested))
        val ordered = assertIs<ListBlock>(nested.items.single().blocks.single())
        assertEquals(ListVariant.ORDERED, ordered.variant)
        assertEquals(listOf("First", "Second"), itemTexts(ordered))
        assertEquals(listOf("Nested ordered"), itemTexts(assertIs<ListBlock>(ordered.items[1].blocks.single())))
    }

    @Test
    fun explicitNumbersFormOneList() {
        val doc = parser.parseDocument("1. one\n2. two\n* nested\n3. three")
        val list = assertIs<ListBlock>(doc.blocks.single())
        assertEquals(listOf("one", "two", "three"), itemTexts(list))
        assertEquals(listOf("nested"), itemTexts(assertIs<ListBlock>(list.items[1].blocks.single())))
    }

    @Test
    fun indentedMarkersAreListItems() {
        val doc = parser.parseDocument("* a\n  ** b *bold*\n     wrapped\n  ** c\n* d")
        val top = assertIs<ListBlock>(doc.blocks.single())
        assertEquals(listOf("a", "d"), itemTexts(top))
        val nested = assertIs<ListBlock>(top.items[0].blocks.single())
        assertEquals(listOf("b bold\nwrapped", "c"), itemTexts(nested))
        val item = nested.items[0]
        assertEquals("**", item.marker)
        assertEquals(Position(2, 3), item.location?.start)
        val strong = assertIs<InlineSpan>(item.principal[1])
        assertEquals(Position(2, 8), strong.location?.start)
        assertEquals(Position(2, 13), strong.location?.end)
    }

    @Test
    fun indentationDoesNotDecideNesting() {
        // Same marker, so one flat list in spite of the indentation.
        val doc = parser.parseDocument("* a\n  * b\n    * c")
        assertEquals(listOf("a", "b", "c"), itemTexts(assertIs<ListBlock>(doc.blocks.single())))
    }

    @Test
    fun indentedListStartsAtTheTopLevel() {
        val doc = parser.parseDocument("  - one\n  - two")
        val list = assertIs<ListBlock>(doc.blocks.single())
        assertEquals(listOf("one", "two"), itemTexts(list))
        assertEquals(Position(1, 3), list.location?.start)
    }
}
