package org.markup.poet.asciidoc.export

import org.markup.poet.asciidoc.parser.DefaultAsciidocParser
import kotlin.test.Test
import kotlin.test.assertTrue

/** Nodes the parser builds for tables and custom block macros come out in the graph. */
class ParsedFormsExportTest {

    private fun labels(source: String): List<String> {
        val document = DefaultAsciidocParser().parse(source).document
        val visitor = GraphvizAsgVisitor()
        visitor.visit(document)
        return visitor.getCollectedData(document).nodes.map { it.label }
    }

    @Test
    fun tableFooterRowIsExported() {
        val labels = labels("[%footer]\n|===\n|h1 |h2\n\n|a |b\n|total |9\n|===")
        assertTrue("Table (2 cols, 1 rows, header, footer)" in labels, labels.toString())
        assertTrue("Cell: total" in labels, labels.toString())
        assertTrue("Cell: 9" in labels, labels.toString())
    }

    @Test
    fun spannedCellShowsItsSpan() {
        val labels = labels("|===\n2+|wide\n|a |b\n|===")
        assertTrue("Cell (2x1): wide" in labels, labels.toString())
    }

    @Test
    fun customBlockMacroShowsNameAndTarget() {
        val labels = labels("custom::target[x]")
        assertTrue("Macro: custom::target" in labels, labels.toString())
    }
}
