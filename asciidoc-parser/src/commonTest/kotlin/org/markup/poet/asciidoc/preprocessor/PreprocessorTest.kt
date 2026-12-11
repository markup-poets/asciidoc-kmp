package org.markup.poet.asciidoc.preprocessor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PreprocessorTest {
    private fun run(
        source: String,
        attributes: Map<String, String?> = emptyMap(),
        files: Map<String, String> = emptyMap(),
    ) = Preprocessor(attributes, readFile = { files[it] }).process(source, "main.adoc")

    private fun PreprocessorResult.numbered() = lines.map { it.line to it.text }

    @Test
    fun ifdefKeepsOrLeavesOutTheLinesItGuards() {
        val result = run(
            "ifdef::cloud[]\ncloud\nendif::[]\nifdef::on-premises[]\non premises\nendif::[]\nboth\n",
            mapOf("cloud" to ""),
        )
        assertEquals(listOf(2 to "cloud", 7 to "both"), result.numbered())
        assertTrue(result.lines.all { it.path == "main.adoc" && it.leveloffset == 0 })
        assertTrue(result.diagnostics.isEmpty())
    }

    @Test
    fun ifndefIsTheOpposite() {
        val result = run("ifndef::cloud[]\nnot cloud\nendif::[]\nifndef::other[]\nnot other\nendif::[]", mapOf("cloud" to ""))
        assertEquals(listOf(5 to "not other"), result.numbered())
    }

    @Test
    fun singleLineFormIsReplacedByItsText() {
        assertEquals(listOf(1 to "cloud only"), run("ifdef::cloud[cloud only]", mapOf("cloud" to "")).numbered())
        assertEquals(listOf(1 to "before", 3 to "after"), run("before\nifdef::cloud[cloud only]\nafter").numbered())
        assertEquals(listOf(1 to "not cloud"), run("ifndef::cloud[not cloud]").numbered())
    }

    @Test
    fun commaMeansAnyAndPlusMeansAll() {
        val attributes = mapOf("a" to "")
        assertEquals(listOf(1 to "x"), run("ifdef::a,b[x]", attributes).numbered())
        assertEquals(emptyList(), run("ifdef::a+b[x]", attributes).numbered())
        assertEquals(emptyList(), run("ifndef::a,b[x]", attributes).numbered())
        assertEquals(listOf(1 to "x"), run("ifndef::a+b[x]", attributes).numbered())
    }

    @Test
    fun nestedRegionsInsideALeftOutRegionStayOut() {
        val result = run("ifdef::no[]\nifndef::no[]\ninner\nendif::[]\nouter\nendif::[]\nend")
        assertEquals(listOf(7 to "end"), result.numbered())
        assertTrue(result.diagnostics.isEmpty())
    }

    @Test
    fun attributeEntriesInTheDocumentCount() {
        assertEquals(listOf(1 to ":cloud:", 3 to "yes"), run(":cloud:\nifdef::cloud[]\nyes\nendif::[]").numbered())
        assertEquals(listOf(1 to ":!cloud:"), run(":!cloud:\nifdef::cloud[yes]", mapOf("cloud" to "@")).numbered())
    }

    @Test
    fun attributesFromOutsideWinOverTheDocument() {
        assertEquals(listOf(1 to ":!cloud:", 2 to "yes"), run(":!cloud:\nifdef::cloud[yes]", mapOf("cloud" to "")).numbered())
        assertEquals(listOf(1 to ":cloud:"), run(":cloud:\nifdef::cloud[yes]", mapOf("cloud" to null)).numbered())
    }

    @Test
    fun attributeEntriesInAListingBlockAreNotRead() {
        assertEquals(listOf("----", ":cloud:", "----"), run("----\n:cloud:\n----\nifdef::cloud[yes]").lines.map { it.text })
    }

    @Test
    fun ifevalComparesValues() {
        val attributes = mapOf("version" to "3", "name" to "kmp")
        fun kept(expression: String) = run("ifeval::[$expression]\nx\nendif::[]", attributes).lines.isNotEmpty()
        assertTrue(kept("{version} >= 2"))
        assertTrue(!kept("{version} < 2"))
        assertTrue(kept("\"{name}\" == \"kmp\""))
        assertTrue(kept("'{name}' != 'other'"))
        assertTrue(!kept("\"{name}\" > 2"))
    }

    @Test
    fun operatorInsideAQuotedIfevalOperandIsText() {
        fun kept(expression: String) = run("ifeval::[$expression]\nx\nendif::[]").lines.isNotEmpty()
        assertTrue(kept("\"a == b != c <= d\" == 'a == b != c <= d'"))
        assertTrue(kept("\"a < b\" != \"a > b\""))
        assertTrue(kept("'a < b' < 'b < a'"))
        assertTrue(kept("\"same < value\"=='same < value'"))
        assertTrue(!kept("\"a < b\" == 'a > b'"))
        assertTrue(kept("2 < 10"))
    }

    @Test
    fun malformedIfevalIsReportedAndLeavesTheRegionOut() {
        val result = run("before\nifeval::[nonsense]\nx\nendif::[]\nafter")
        assertEquals(listOf(1 to "before", 5 to "after"), result.numbered())
        assertEquals(1, result.diagnostics.size)
        assertEquals(PreprocessorSeverity.WARNING, result.diagnostics[0].severity)
        assertEquals(2, result.diagnostics[0].line)
    }

    @Test
    fun endifWithoutAnOpenRegionIsReported() {
        val result = run("a\nendif::[]\nb")
        assertEquals(listOf(1 to "a", 3 to "b"), result.numbered())
        assertEquals(listOf(2), result.diagnostics.map { it.line })
    }

    @Test
    fun aBackslashKeepsTheDirectiveAsText() {
        val result = run("\\ifdef::cloud[]\n\\include::other.adoc[]")
        assertEquals(listOf("ifdef::cloud[]", "include::other.adoc[]"), result.lines.map { it.text })
    }

    @Test
    fun includeBringsInTheLinesOfTheOtherFileWithTheirOrigin() {
        val result = run(
            "before\ninclude::parts/chapter.adoc[leveloffset=+1]\nafter",
            files = mapOf("parts/chapter.adoc" to "== Chapter\ninclude::detail.adoc[leveloffset=+1]\n", "parts/detail.adoc" to "detail\n"),
        )
        assertEquals(
            listOf(
                PreprocessedLine("before", "main.adoc", 1),
                PreprocessedLine("== Chapter", "parts/chapter.adoc", 1, 1),
                PreprocessedLine("detail", "parts/detail.adoc", 1, 2),
                PreprocessedLine("after", "main.adoc", 3),
            ),
            result.lines,
        )
    }

    @Test
    fun includeTargetMayUseAnAttribute() {
        val result = run(":dir: parts\ninclude::{dir}/a.adoc[]", files = mapOf("parts/a.adoc" to "a"))
        assertEquals(listOf(":dir: parts", "a"), result.lines.map { it.text })
    }

    @Test
    fun includeSelectsLines() {
        val files = mapOf("f.adoc" to "1\n2\n3\n4\n5\n")
        assertEquals(listOf(2 to "2", 3 to "3", 5 to "5"), run("include::f.adoc[lines=\"2..3,5\"]", files = files).numbered())
        assertEquals(listOf(4 to "4", 5 to "5"), run("include::f.adoc[lines=4..-1]", files = files).numbered())
    }

    @Test
    fun includeSelectsTaggedRegions() {
        val files = mapOf("f.kt" to "top\n// tag::a[]\nin a\n// tag::b[]\nin b\n// end::b[]\n// end::a[]\nbottom\n")
        assertEquals(listOf(3 to "in a", 5 to "in b"), run("include::f.kt[tag=a]", files = files).numbered())
        assertEquals(listOf(5 to "in b"), run("include::f.kt[tag=b]", files = files).numbered())
        assertEquals(listOf(3 to "in a"), run("include::f.kt[tags=a;!b]", files = files).numbered())
        assertEquals(listOf(1 to "top", 3 to "in a", 5 to "in b", 8 to "bottom"), run("include::f.kt[tags=**]", files = files).numbered())
        assertEquals(listOf(1 to "top", 8 to "bottom"), run("include::f.kt[tags=!*]", files = files).numbered())
    }

    @Test
    fun missingIncludeIsReportedUnlessOptional() {
        val missing = run("a\ninclude::nope.adoc[]\nb")
        assertEquals(listOf(1 to "a", 3 to "b"), missing.numbered())
        assertEquals(listOf(PreprocessorSeverity.ERROR), missing.diagnostics.map { it.severity })
        assertTrue(run("include::nope.adoc[opts=optional]").diagnostics.isEmpty())
    }

    @Test
    fun includeCannotLeaveTheRootDirectory() {
        assertEquals(1, run("include::../secret.adoc[]", files = mapOf("../secret.adoc" to "x")).diagnostics.size)
    }

    @Test
    fun aFileThatIncludesItselfStopsAtTheDepthLimit() {
        val result = Preprocessor(readFile = { "x\ninclude::main.adoc[]" }, maxIncludeDepth = 3).process("include::main.adoc[]", "main.adoc")
        assertEquals(3, result.lines.size)
        assertEquals(1, result.diagnostics.size)
    }

    @Test
    fun conditionalsApplyInsideIncludedFiles() {
        val result = run("include::f.adoc[]", mapOf("x" to ""), mapOf("f.adoc" to "ifdef::x[]\nyes\nendif::[]\nifndef::x[]\nno\nendif::[]"))
        assertEquals(listOf(2 to "yes"), result.numbered())
    }

    @Test
    fun anEscapedDirectiveIsMarked() {
        val result = run("\\ifdef::cloud[]\ntext\n\\include::other.adoc[]")
        assertEquals(listOf(true, false, true), result.lines.map { it.escapedDirective })
    }

    @Test
    fun attributeNamesFromOutsideAreNotCaseSensitive() {
        val result = run("ifdef::myattr[]\nshown\nendif::[]\n:MyAttr!:\nifdef::myattr[still set]", mapOf("MyAttr" to "x"))
        assertEquals(listOf("shown", ":MyAttr!:", "still set"), result.lines.map { it.text })
    }

    @Test
    fun anIncludeFromAUrlStaysAndIsReported() {
        val result = run("include::https://example.org/part.adoc[]")
        assertEquals(listOf("include::https://example.org/part.adoc[]"), result.lines.map { it.text })
        assertEquals(listOf(PreprocessorSeverity.WARNING), result.diagnostics.map { it.severity })
        assertTrue(result.lines.none { it.escapedDirective })
    }

    @Test
    fun theEncodingAttributeIsReportedAsIgnored() {
        val result = run("include::part.adoc[encoding=iso-8859-1]", files = mapOf("part.adoc" to "part\n"))
        assertEquals(listOf("part"), result.lines.map { it.text })
        assertEquals(listOf(PreprocessorSeverity.INFO), result.diagnostics.map { it.severity })
    }

    @Test
    fun indentSetsTheIndentationOfTheIncludedLines() {
        val files = mapOf("code.kt" to "    fun main() {\n        run()\n\n    }\n")
        assertEquals(
            listOf("fun main() {", "    run()", "", "}"),
            run("include::code.kt[indent=0]", files = files).lines.map { it.text },
        )
        assertEquals(
            listOf("  fun main() {", "      run()", "", "  }"),
            run("include::code.kt[indent=2]", files = files).lines.map { it.text },
        )
    }

    @Test
    fun theOptionalOptionSilencesAMissingFile() {
        for (directive in listOf("include::missing.adoc[%optional]", "include::missing.adoc[opts=optional]")) {
            val result = run("before\n$directive\nafter")
            assertEquals(listOf("before", "after"), result.lines.map { it.text })
            assertTrue(result.diagnostics.isEmpty(), directive)
        }
    }
}
