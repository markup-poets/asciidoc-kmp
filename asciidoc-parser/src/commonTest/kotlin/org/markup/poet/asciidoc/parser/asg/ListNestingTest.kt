package org.markup.poet.asciidoc.parser.asg

import org.markup.poet.asciidoc.asg.CommentBlock
import org.markup.poet.asciidoc.asg.DListBlock
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.ListBlock
import org.markup.poet.asciidoc.asg.ListVariant
import org.markup.poet.asciidoc.asg.ParentBlock
import org.markup.poet.asciidoc.asg.Position
import org.markup.poet.asciidoc.asg.SectionBlock
import org.markup.poet.asciidoc.asg.plainText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Lists nested in description lists and the other way round, continuations, and `#` headings. */
class ListNestingTest {
    private val parser = BlockTreeParser()

    private fun blocks(source: String) = parser.parseDocument(source).blocks

    private fun dlist(source: String) = assertIs<DListBlock>(blocks(source).single())

    @Test
    fun listAfterADescriptionBelongsToTheItem() {
        val list = dlist("Item 1:: Description\n- one\n- two\n\nItem 2:: Other")
        assertEquals(2, list.items.size)
        val nested = assertIs<ListBlock>(list.items[0].blocks.single())
        assertEquals(listOf("one", "two"), nested.items.map { plainText(it.principal) })
        assertTrue(list.items[1].blocks.isEmpty())
    }

    @Test
    fun blankLinesBeforeTheNestedListDoNotEndTheDescriptionList() {
        val list = dlist("CPU::\n\n\n. one\n. two\n\n\nMEM:: memory")
        assertEquals(2, list.items.size)
        assertTrue(list.items[0].principal.isEmpty())
        assertEquals(ListVariant.ORDERED, assertIs<ListBlock>(list.items[0].blocks.single()).variant)
    }

    @Test
    fun paragraphAfterABlankLineEndsTheDescriptionList() {
        val all = blocks("Term:: Text\n\nA paragraph.\n\nOther:: Text")
        assertEquals(3, all.size)
        assertIs<DListBlock>(all[0])
        assertIs<LeafBlock>(all[1])
        assertIs<DListBlock>(all[2])
    }

    @Test
    fun longerMarkersNestDescriptionLists() {
        val list = dlist("Root:: r\nChild::: c\nGrandchild:::: g\nChild two::: c2\nRoot two:: r2")
        assertEquals("::", list.marker)
        assertEquals(listOf("Root", "Root two"), list.items.map { plainText(it.terms.single()) })
        val children = assertIs<DListBlock>(list.items[0].blocks.single())
        assertEquals(":::", children.marker)
        assertEquals(listOf("Child", "Child two"), children.items.map { plainText(it.terms.single()) })
        val grandchildren = assertIs<DListBlock>(children.items[0].blocks.single())
        assertEquals("::::", grandchildren.marker)
        assertEquals("g", plainText(grandchildren.items.single().principal))
    }

    @Test
    fun semicolonMarkerIsItsOwnLevel() {
        val list = dlist("Colon:: a\nSemicolon;; b")
        val nested = assertIs<DListBlock>(list.items.single().blocks.single())
        assertEquals(";;", nested.marker)
        assertEquals("Semicolon", plainText(nested.items.single().terms.single()))
    }

    @Test
    fun descriptionListNestsInAListItem() {
        val list = assertIs<ListBlock>(blocks("- one\n- two\n\nTerm:: Text\n\n- three").single())
        assertEquals(listOf("one", "two", "three"), list.items.map { plainText(it.principal) })
        assertIs<DListBlock>(list.items[1].blocks.single())
    }

    @Test
    fun continuationAttachesABlockToADescription() {
        val list = dlist("Term:: Text\n+\n----\ncode\n----\n+\nA paragraph.\n\nNext:: Text")
        assertEquals(2, list.items.size)
        assertEquals(2, list.items[0].blocks.size)
        assertIs<LeafBlock>(list.items[0].blocks[0])
        assertEquals("A paragraph.", plainText(assertIs<LeafBlock>(list.items[0].blocks[1]).inlines))
    }

    @Test
    fun continuationOnATermWithoutText() {
        val list = dlist("Term::\n+\n--\ninside\n--")
        assertTrue(list.items.single().principal.isEmpty())
        assertIs<ParentBlock>(list.items.single().blocks.single())
    }

    @Test
    fun descriptionTextWrapsOntoTheNextLines() {
        val item = dlist("Term:: first\n  second\nthird").items.single()
        assertEquals("first\nsecond\nthird", plainText(item.principal))
        assertEquals(Position(3, 5), item.location?.end)
    }

    @Test
    fun commentsAfterAContinuationDoNotBreakIt() {
        val list = assertIs<ListBlock>(blocks("* one\n+\n// note\nAttached.\n* two\n+\n////\nhidden\n////\nAlso attached.").single())
        assertEquals("Attached.", plainText(assertIs<LeafBlock>(list.items[0].blocks.single()).inlines))
        assertIs<CommentBlock>(list.items[1].blocks[0])
        assertEquals("Also attached.", plainText(assertIs<LeafBlock>(list.items[1].blocks[1]).inlines))
    }

    @Test
    fun continuationBeforeTheNextItemAttachesNothing() {
        val list = assertIs<ListBlock>(blocks("* one\n+\n// note\n* two").single())
        assertEquals(2, list.items.size)
        assertTrue(list.items.all { it.blocks.isEmpty() })
    }

    @Test
    fun blankLineBeforeAContinuationAttachesToTheEnclosingItem() {
        val list = assertIs<ListBlock>(blocks("* parent\n** child\n\n+\nFor the parent.\n\n* second").single())
        assertEquals(2, list.items.size)
        val attached = list.items[0].blocks
        assertEquals(2, attached.size)
        assertTrue(assertIs<ListBlock>(attached[0]).items.single().blocks.isEmpty())
        assertEquals("For the parent.", plainText(assertIs<LeafBlock>(attached[1]).inlines))
    }

    @Test
    fun blockMacroIsNoDescriptionListItem() {
        val all = blocks("Term:: Text\n\nimage::a.png[]")
        assertEquals(2, all.size)
        assertIs<DListBlock>(all[0])
    }

    @Test
    fun hashMarksStartASection() {
        val section = assertIs<SectionBlock>(blocks("## Title\n\n* item").single())
        assertEquals(1, section.level)
        assertEquals("Title", plainText(section.title))
        assertIs<ListBlock>(section.blocks.single())
    }

    @Test
    fun lineLevelOffsetsShiftSectionTitles() {
        // `= Part` and `== Sub` come from an include with leveloffset=+1.
        val document = parser.parseDocument("== Main\n\n= Part\n\n== Sub\n\n== Next", listOf(0, 0, 1, 1, 1, 1, 0))
        val sections = document.blocks.map { assertIs<SectionBlock>(it) }
        assertEquals(listOf("Main", "Part", "Next"), sections.map { plainText(it.title) })
        assertEquals(listOf(1, 1, 1), sections.map { it.level })
        val sub = assertIs<SectionBlock>(sections[1].blocks.single())
        assertEquals(2, sub.level)
    }

    @Test
    fun hashWithoutASpaceIsText() {
        assertIs<LeafBlock>(blocks("#hashtag text").single())
    }

    @Test
    fun attachedParagraphEndsAtTheNextContinuationLine() {
        val document = BlockTreeParser().parseDocument("* Item\n+\nAttached paragraph.\n+\n. Five\n. Six\n* Sibling")
        val list = kotlin.test.assertIs<org.markup.poet.asciidoc.asg.ListBlock>(document.blocks.single())
        kotlin.test.assertEquals(2, list.items.size)
        val attached = list.items[0].blocks
        kotlin.test.assertEquals(2, attached.size)
        val paragraph = kotlin.test.assertIs<org.markup.poet.asciidoc.asg.LeafBlock>(attached[0])
        kotlin.test.assertEquals("Attached paragraph.", org.markup.poet.asciidoc.asg.plainText(paragraph.inlines))
        kotlin.test.assertEquals(2, kotlin.test.assertIs<org.markup.poet.asciidoc.asg.ListBlock>(attached[1]).items.size)
    }
}
