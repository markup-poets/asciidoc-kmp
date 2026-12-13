package org.markup.poet.asciidoc.parser

import org.markup.poet.asciidoc.asg.DListBlock
import org.markup.poet.asciidoc.asg.Inline
import org.markup.poet.asciidoc.asg.InlineReplacement
import org.markup.poet.asciidoc.asg.InlineSpan
import org.markup.poet.asciidoc.asg.InlineText
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.ListBlock
import org.markup.poet.asciidoc.asg.SectionBlock
import org.markup.poet.asciidoc.asg.TableBlock
import org.markup.poet.asciidoc.asg.authorText
import org.markup.poet.asciidoc.asg.plainText
import org.markup.poet.asciidoc.asg.visitInlines
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The inline parser recognises a typographic replacement and reports it as a node. It does
 * not decide which text is shown: the node has what the author typed and what it stands
 * for, and the reader of the tree chooses ([plainText] or [authorText]).
 */
class ReplacementNodeTest {
    private fun parse(source: String, attributes: Map<String, String?> = emptyMap()) =
        DefaultAsciidocParser().parse(source, ParseOptions(path = "doc.adoc", attributes = attributes))

    private fun paragraph(source: String): List<Inline> =
        assertIs<LeafBlock>(parse(source).document.blocks.single()).inlines

    private fun replacements(inlines: List<Inline>): List<InlineReplacement> {
        val found = mutableListOf<InlineReplacement>()
        visitInlines(inlines) { if (it is InlineReplacement) found += it }
        return found
    }

    @Test
    fun everyPatternGivesOneNodeWithSourceAndValue() {
        val cases = listOf(
            "it's" to ("'" to "’"),
            "a (C) b" to ("(C)" to "©"),
            "a (R) b" to ("(R)" to "®"),
            "a (TM) b" to ("(TM)" to "™"),
            "wait... b" to ("..." to "…"),
            "a -> b" to ("->" to "→"),
            "a => b" to ("=>" to "⇒"),
            "a <- b" to ("<-" to "←"),
            "a <= b" to ("<=" to "⇐"),
            "left--right" to ("--" to "—​"),
            "a -- b" to (" -- " to " — "),
        )
        for ((source, expected) in cases) {
            val node = replacements(paragraph(source)).single()
            assertEquals(expected.first, node.source, source)
            assertEquals(expected.second, node.value, source)
        }
    }

    @Test
    fun theNodeCoversExactlyItsSourceCharacters() {
        val result = parse("Un mot -- un d'ici (C)")
        val nodes = replacements(assertIs<LeafBlock>(result.document.blocks.single()).inlines)
        assertEquals(listOf(" -- ", "'", "(C)"), nodes.map { it.source })
        assertEquals(nodes.map { it.source }, nodes.map { result.sourceText(it.location) })
        assertEquals(listOf(7 to 10, 15 to 15, 20 to 22), nodes.map { it.location!!.start.col to it.location!!.end.col })
    }

    @Test
    fun aDashAtTheEndOfALineTakesTheLineBreak() {
        val node = replacements(paragraph("line --\nnext")).single()
        assertEquals(" --\n", node.source)
        assertEquals("line — next", plainText(paragraph("line --\nnext")))
        assertEquals("line --\nnext", authorText(paragraph("line --\nnext")))
    }

    @Test
    fun aTypographicCharacterTheAuthorTypedIsPlainText() {
        val inlines = paragraph("L’atelier “QQOQCP” — fin… ©")
        assertEquals("L’atelier “QQOQCP” — fin… ©", assertIs<InlineText>(inlines.single()).value)
    }

    @Test
    fun theSameInATitleASpanAListItemAndACell() {
        val document = parse(
            """
            == L'atelier *d'ici*

            * l'item

            |===
            |l'cellule
            |===
            """.trimIndent(),
        ).document
        val section = assertIs<SectionBlock>(document.blocks.single())
        assertEquals("L'atelier d'ici", authorText(section.title))
        assertEquals("L’atelier d’ici", plainText(section.title))
        val span = section.title.filterIsInstance<InlineSpan>().single()
        assertEquals("'", replacements(span.inlines).single().source)

        val item = assertIs<ListBlock>(section.blocks[0]).items.single()
        assertEquals("l'item", authorText(item.principal))
        assertEquals(1, replacements(item.principal).size)

        val cell = assertIs<TableBlock>(section.blocks[1]).rows.single().cells.single()
        assertEquals("l'cellule", authorText(cell.inlines))
        assertEquals(1, replacements(cell.inlines).size)
    }

    @Test
    fun theSameInATermOfADescriptionList() {
        val entry = assertIs<DListBlock>(parse("l'terme:: l'explication").document.blocks.single()).items.single()
        assertEquals("l'terme", authorText(entry.terms.single()))
        assertEquals("l\u2019terme", plainText(entry.terms.single()))
        assertEquals("l'explication", authorText(entry.principal))
    }

    @Test
    fun aBlockWithoutTheReplacementsStepHasNoNodes() {
        val inlines = paragraph("[subs=-replacements]\nit's (C) -- done")
        assertTrue(replacements(inlines).isEmpty())
        assertEquals("it's (C) -- done", plainText(inlines))
    }

    @Test
    fun verbatimTextHasNoNodes() {
        val inlines = paragraph("----\nit's (C) -> ...\n----")
        assertTrue(replacements(inlines).isEmpty())
        assertEquals("it's (C) -> ...", plainText(inlines))
    }

    @Test
    fun anEscapedPatternIsTextAndTheBackslashIsGone() {
        val inlines = paragraph("\\(C) and it\\'s and \\... and \\*not bold*")
        assertTrue(replacements(inlines).isEmpty())
        assertEquals("(C) and it's and ... and *not bold*", plainText(inlines))
        assertEquals("(C) and it's and ... and *not bold*", authorText(inlines))
    }

    @Test
    fun authorTextIsTheSourceWhenThereIsNoMarkup() {
        val source = "Un mot -- un autre... (C) d'ici -> là, “cité”"
        assertEquals(source, authorText(paragraph(source)))
    }

    @Test
    fun authorTextDropsOnlyTheMarkup() {
        val section = assertIs<SectionBlock>(parse("== L'atelier *AsciiDoc* “v2” -- x").document.blocks.single())
        assertEquals("L'atelier AsciiDoc “v2” -- x", authorText(section.title))
        assertEquals("L’atelier AsciiDoc “v2” — x", plainText(section.title))
    }

    @Test
    fun aReplacementInAnAttributeValueKeepsItsSourceAndPointsAtTheReference() {
        val result = parse(":motto: c'est *bon*\n\nOn dit {motto}.")
        val inlines = assertIs<LeafBlock>(result.document.blocks.single()).inlines
        val node = replacements(inlines).single()
        assertEquals("'", node.source)
        assertEquals("{motto}", result.sourceText(node.location))
        assertEquals("On dit c'est bon.", authorText(inlines))
    }
}
