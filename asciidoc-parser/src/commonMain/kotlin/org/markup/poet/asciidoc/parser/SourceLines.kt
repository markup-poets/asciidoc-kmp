package org.markup.poet.asciidoc.parser

import org.markup.poet.asciidoc.asg.Inline
import org.markup.poet.asciidoc.asg.Location
import org.markup.poet.asciidoc.preprocessor.PreprocessedLine

/**
 * The source lines a document was parsed from, by file and line number.
 *
 * [text] returns the characters of the source file that a location covers, markup included.
 * It is a view of the file and nothing else: the text of a node comes from the tree
 * (`plainText` for what a reader sees, `authorText` for the characters the author typed).
 */
class SourceLines private constructor(
    private val rootPath: String?,
    private val lines: Map<Pair<String?, Int>, Line>,
) {
    private class Line(val text: String, val columnOffset: Int)

    /**
     * The source text that [location] covers, or `null` if its lines are not known. Lines are
     * joined with a line feed. A line that the preprocessor left out (a conditional that does
     * not hold, a part of an included file that is not selected) is not in the text.
     */
    fun text(location: Location?): String? {
        if (location == null) return null
        val file = location.start.file?.lastOrNull()
        if (file != location.end.file?.lastOrNull() || location.end.line < location.start.line) return null
        val parts = mutableListOf<String>()
        for (number in location.start.line..location.end.line) {
            val line = lines[key(file) to number] ?: continue
            // Columns are 1-based and the end is inclusive; column 0 stands for an empty line.
            val from = if (number == location.start.line) (location.start.col - line.columnOffset - 1).coerceAtLeast(0) else 0
            val to = if (number == location.end.line) location.end.col - line.columnOffset else line.text.length
            parts += line.text.substring(from.coerceAtMost(line.text.length), to.coerceIn(from.coerceAtMost(line.text.length), line.text.length))
        }
        return if (parts.isEmpty()) null else parts.joinToString("\n")
    }

    /**
     * The source text of a run of inlines, such as a title: from the start of the first to the
     * end of the last. `null` for an empty list or inlines without locations.
     */
    fun text(inlines: List<Inline>): String? {
        val start = inlines.firstOrNull()?.location?.start ?: return null
        val end = inlines.last().location?.end ?: return null
        return text(Location(start, end))
    }

    private fun key(file: String?): String? = file ?: rootPath

    internal companion object {
        val EMPTY = SourceLines(null, emptyMap())

        /** The lines of a document that was parsed without the preprocessor. */
        fun of(source: String): SourceLines {
            val lines = HashMap<Pair<String?, Int>, Line>()
            source.replace("\r\n", "\n").split("\n").forEachIndexed { index, text -> lines[null to index + 1] = Line(text, 0) }
            return SourceLines(null, lines)
        }

        /** The lines the preprocessor produced, each under the file and line it comes from. */
        fun of(preprocessed: List<PreprocessedLine>, rootPath: String): SourceLines {
            val lines = HashMap<Pair<String?, Int>, Line>()
            for (line in preprocessed) lines[line.path to line.line] = Line(line.text, line.columnOffset)
            return SourceLines(rootPath, lines)
        }
    }
}
