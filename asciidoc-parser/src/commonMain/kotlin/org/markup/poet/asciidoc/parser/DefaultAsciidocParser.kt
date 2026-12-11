package org.markup.poet.asciidoc.parser

import org.markup.poet.asciidoc.asg.AsgDocument
import org.markup.poet.asciidoc.error.ErrorSeverity
import org.markup.poet.asciidoc.error.ParseError
import org.markup.poet.asciidoc.parser.asg.BlockTreeParser
import org.markup.poet.asciidoc.preprocessor.PreprocessedLine

/**
 * Default implementation of [AsciidocParser].
 *
 * Parsing is delegated to the ASG-native core ([BlockTreeParser]) — the engine
 * validated against the official AsciiDoc TCK.
 *
 * The ASG core is lenient: malformed input degrades to plain content instead
 * of producing errors, so [ParseResult.errors]/[ParseResult.warnings] are
 * normally empty. A fatal error is reported only if parsing throws, in which
 * case a minimal empty document is returned.
 */
class DefaultAsciidocParser : AsciidocParser {

    private val blockTreeParser = BlockTreeParser()

    override fun parse(source: String): ParseResult = parse(source, emptyList())

    /**
     * Parses preprocessed [source]. [lineLevelOffsets] has, for each line, the section level
     * offset its include directives asked for (`leveloffset=+1`), as
     * [org.markup.poet.asciidoc.preprocessor.PreprocessedLine.leveloffset] gives it.
     */
    fun parse(source: String, lineLevelOffsets: List<Int>): ParseResult =
        parseSafely { blockTreeParser.parseDocument(source, lineLevelOffsets) }

    /**
     * Parses the output of the [org.markup.poet.asciidoc.preprocessor.Preprocessor].
     *
     * Use this instead of joining the lines yourself: it applies the level offset of each line,
     * and it reads a directive that was escaped with a backslash as text.
     */
    fun parse(lines: List<PreprocessedLine>): ParseResult =
        parseSafely { blockTreeParser.parseDocument(lines) }

    private fun parseSafely(parseDocument: () -> AsgDocument): ParseResult {
        return try {
            ParseResult(
                document = parseDocument(),
                errors = emptyList(),
                warnings = emptyList(),
            )
        } catch (e: Exception) {
            ParseResult(
                document = AsgDocument(),
                errors = listOf(
                    ParseError(
                        message = "Critical parsing failure: ${e.message}",
                        line = 1,
                        column = 1,
                        severity = ErrorSeverity.FATAL,
                    )
                ),
                warnings = emptyList(),
            )
        }
    }
}
