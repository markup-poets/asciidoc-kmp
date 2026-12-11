package org.markup.poet.asciidoc.parser

import org.markup.poet.asciidoc.asg.Block
import org.markup.poet.asciidoc.asg.ConditionalBlock
import org.markup.poet.asciidoc.asg.IncludeBlock
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.Location
import org.markup.poet.asciidoc.asg.Position
import org.markup.poet.asciidoc.asg.SectionBlock
import org.markup.poet.asciidoc.asg.plainText
import org.markup.poet.asciidoc.preprocessor.PreprocessorSeverity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ParseWithOptionsTest {
    private fun parse(
        source: String,
        files: Map<String, String> = emptyMap(),
        attributes: Map<String, String?> = emptyMap(),
        path: String = "main.adoc",
        maxIncludeDepth: Int = 64,
    ) = DefaultAsciidocParser().parse(source, ParseOptions(path, attributes, { files[it] }, maxIncludeDepth))

    private fun Block.text(): String = plainText((this as LeafBlock).inlines)

    private fun allBlocks(blocks: List<Block>): List<Block> = blocks.flatMap { block ->
        listOf(block) + when (block) {
            is SectionBlock -> allBlocks(block.blocks)
            is ConditionalBlock -> allBlocks(block.blocks + block.elseBlocks)
            else -> emptyList()
        }
    }

    // --- structure ---

    @Test
    fun anIncludeBringsInTheBlocksOfTheOtherFile() {
        val result = parse("before\n\ninclude::part.adoc[]\n\nafter", mapOf("part.adoc" to "first\n\nsecond\n"))
        assertEquals(listOf("before", "first", "second", "after"), result.document.blocks.map { it.text() })
        assertTrue(result.diagnostics.isEmpty())
    }

    @Test
    fun aNestedIncludeIsFoundFromTheFileThatIncludesIt() {
        val result = parse(
            "include::chapters/one.adoc[]",
            mapOf("chapters/one.adoc" to "one\n\ninclude::parts/detail.adoc[]\n", "chapters/parts/detail.adoc" to "detail\n"),
        )
        assertEquals(listOf("one", "detail"), result.document.blocks.map { it.text() })
    }

    @Test
    fun aSectionOfAnIncludedFileIsASiblingOfTheSectionBeforeIt() {
        val result = parse("= Title\n\n== First\n\ntext\n\ninclude::part.adoc[]", mapOf("part.adoc" to "== Second\n\nmore\n"))
        val sections = result.document.blocks.map { assertIs<SectionBlock>(it) }
        assertEquals(listOf("First", "Second"), sections.map { plainText(it.title) })
        assertEquals(listOf(1, 1), sections.map { it.level })
    }

    @Test
    fun theLevelOffsetMovesTheSectionsOfTheIncludedFile() {
        val result = parse("== Main\n\ninclude::part.adoc[leveloffset=+1]", mapOf("part.adoc" to "== Part\n\ntext\n"))
        val main = assertIs<SectionBlock>(result.document.blocks.single())
        val part = assertIs<SectionBlock>(main.blocks.single())
        assertEquals(2, part.level)
        assertEquals("Part", plainText(part.title))
    }

    @Test
    fun tagsAndLinesSelectPartsOfTheIncludedFile() {
        val files = mapOf("part.adoc" to "one\n\n// tag::keep[]\ntwo\n// end::keep[]\n\nthree\n")
        assertEquals(listOf("two"), parse("include::part.adoc[tag=keep]", files).document.blocks.map { it.text() })
        assertEquals(listOf("one"), parse("include::part.adoc[lines=1..2]", files).document.blocks.map { it.text() })
    }

    @Test
    fun conditionalsAreEvaluated() {
        val source = "ifdef::cloud[]\ncloud\nendif::[]\n\nifndef::cloud[]\nnot cloud\nendif::[]\n\nifeval::[{level} > 2]\ndeep\nendif::[]"
        assertEquals(listOf("cloud", "deep"), parse(source, attributes = mapOf("cloud" to "", "level" to "3")).document.blocks.map { it.text() })
        assertEquals(listOf("not cloud"), parse(source, attributes = mapOf("level" to "1")).document.blocks.map { it.text() })
    }

    @Test
    fun noDirectiveNodeIsLeft() {
        val result = parse(
            "ifdef::a[]\nshown\nendif::[]\n\ninclude::part.adoc[]\n\ninclude::missing.adoc[]",
            mapOf("part.adoc" to "ifndef::a[]\nhidden\nendif::[]\npart\n"),
            mapOf("a" to ""),
        )
        assertTrue(allBlocks(result.document.blocks).none { it is IncludeBlock || it is ConditionalBlock })
        assertEquals(listOf("shown", "part"), result.document.blocks.map { it.text() })
    }

    // --- attributes ---

    @Test
    fun anAttributeFromOutsideWinsOverTheHeader() {
        val result = parse("= Title\n:product: Document\n\nThe {product}.", attributes = mapOf("product" to "Outside"))
        assertEquals("Outside", result.document.attributes["product"])
        assertEquals("The Outside.", result.document.blocks.single().text())
    }

    @Test
    fun aDefaultFromOutsideGivesWayToTheHeader() {
        val withEntry = parse("= Title\n:product: Document\n\nThe {product}.", attributes = mapOf("product" to "Default@"))
        assertEquals("The Document.", withEntry.document.blocks.single().text())
        val withoutEntry = parse("= Title\n\nThe {product}.", attributes = mapOf("product" to "Default@"))
        assertEquals("The Default.", withoutEntry.document.blocks.single().text())
    }

    @Test
    fun aNullValueKeepsTheAttributeUnset() {
        val result = parse("= Title\n:draft:\n\nifdef::draft[]\ndraft\nendif::[]\n\ntext", attributes = mapOf("draft" to null))
        assertNull(result.document.attributes["draft"])
        assertEquals(listOf("text"), result.document.blocks.map { it.text() })
    }

    @Test
    fun anAttributeFromOutsideMayNameTheIncludedFile() {
        val result = parse("include::{dir}/part.adoc[]", mapOf("parts/part.adoc" to "part\n"), mapOf("dir" to "parts"))
        assertEquals(listOf("part"), result.document.blocks.map { it.text() })
    }

    // --- diagnostics ---

    @Test
    fun aMissingIncludeIsReportedWithFileAndLine() {
        val result = parse("include::part.adoc[]", mapOf("part.adoc" to "part\n\ninclude::missing.adoc[]\n"))
        val diagnostic = result.diagnostics.single()
        assertEquals(PreprocessorSeverity.ERROR, diagnostic.severity)
        assertEquals("part.adoc" to 3, diagnostic.path to diagnostic.line)
        assertEquals(listOf("part"), result.document.blocks.map { it.text() })
    }

    @Test
    fun includesThatNestTooDeepAreReported() {
        val result = parse("include::loop.adoc[]", mapOf("loop.adoc" to "again\n\ninclude::loop.adoc[]\n"), maxIncludeDepth = 3)
        assertEquals(3, result.document.blocks.size)
        assertEquals(listOf(PreprocessorSeverity.ERROR), result.diagnostics.map { it.severity })
    }

    @Test
    fun withoutAFileReaderEveryIncludeIsMissing() {
        val result = DefaultAsciidocParser().parse("text\n\ninclude::part.adoc[]", ParseOptions())
        assertEquals(listOf("text"), result.document.blocks.map { it.text() })
        assertEquals("input.adoc", result.diagnostics.single().path)
    }

    // --- locations ---

    @Test
    fun aLocationNamesTheLineInItsOwnFile() {
        val result = parse(
            "before\n\ninclude::part.adoc[]\n\nafter",
            mapOf("part.adoc" to "first\n\nsecond *bold*\n"),
        )
        val (before, first, second, after) = result.document.blocks
        assertEquals(Location(Position(1, 1), Position(1, 6)), before.location)
        assertEquals(Location(Position(1, 1, listOf("part.adoc")), Position(1, 5, listOf("part.adoc"))), first.location)
        assertEquals(Location(Position(3, 1, listOf("part.adoc")), Position(3, 13, listOf("part.adoc"))), second.location)
        // The line after the include is line 5 of the document, not line 7 of the joined text.
        assertEquals(Location(Position(5, 1), Position(5, 5)), after.location)

        val bold = (second as LeafBlock).inlines[1]
        assertEquals(Location(Position(3, 8, listOf("part.adoc")), Position(3, 13, listOf("part.adoc"))), bold.location)
    }

    @Test
    fun aNestedIncludeNamesItsOwnFile() {
        val result = parse(
            "include::chapters/one.adoc[]",
            mapOf("chapters/one.adoc" to "one\n\ninclude::detail.adoc[]\n", "chapters/detail.adoc" to "\ndetail\n"),
        )
        val (one, detail) = result.document.blocks
        assertEquals(listOf("chapters/one.adoc"), one.location?.start?.file)
        assertEquals(Position(2, 1, listOf("chapters/detail.adoc")), detail.location?.start)
    }

    @Test
    fun linesLeftOutByAConditionalStillCount() {
        val result = parse("ifdef::missing[]\nhidden\nendif::[]\n\nshown")
        assertEquals(Location(Position(5, 1), Position(5, 5)), result.document.blocks.single().location)
    }

    @Test
    fun aColumnIsTheColumnInTheSourceWhenIndentChangesTheLine() {
        val result = parse("----\ninclude::code.txt[indent=0]\n----", mapOf("code.txt" to "    indented\n"))
        val text = (result.document.blocks.single() as LeafBlock).inlines.single()
        assertEquals(Location(Position(1, 5, listOf("code.txt")), Position(1, 12, listOf("code.txt"))), text.location)
    }

    @Test
    fun aDocumentWithoutDirectivesIsTheSameAsWithPlainParse() {
        val source = "= Title\nAuthor Name\n:attr: value\n\n== Section\n\n.Title\n[NOTE]\n====\nA *note* with {attr}.\n====\n\n* one\n** two\n\n|===\n|a |b\n|==="
        assertEquals(DefaultAsciidocParser().parse(source).document, parse(source).document)
    }
}
