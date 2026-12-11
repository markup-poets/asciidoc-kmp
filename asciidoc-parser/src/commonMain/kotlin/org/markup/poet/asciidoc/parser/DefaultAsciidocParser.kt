package org.markup.poet.asciidoc.parser

import org.markup.poet.asciidoc.asg.AsgDocument
import org.markup.poet.asciidoc.error.ErrorSeverity
import org.markup.poet.asciidoc.error.ParseError
import org.markup.poet.asciidoc.parser.asg.BlockTreeParser
import org.markup.poet.asciidoc.preprocessor.PreprocessedLine
import org.markup.poet.asciidoc.preprocessor.Preprocessor
import org.markup.poet.asciidoc.preprocessor.PreprocessorDiagnostic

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

    override fun parse(source: String): ParseResult =
        parseSafely(sources = { SourceLines.of(source) }) { blockTreeParser.parseDocument(source) }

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

    /**
     * Reads a document the way a reader of the finished document sees it: the preprocessor
     * evaluates the conditional directives and resolves the includes, then the result is parsed.
     *
     * - No `include` or conditional node is left in the document. Only an include from a URL
     *   stays as an [org.markup.poet.asciidoc.asg.IncludeBlock], with a warning.
     * - Every location names the line in the file the text comes from; a position in an
     *   included file has that file in [org.markup.poet.asciidoc.asg.Position.file].
     * - The attributes of [options] are document attributes: the header cannot change them
     *   (unless they are defaults), and attribute references resolve to them.
     * - [ParseResult.diagnostics] has the problems with directives.
     */
    fun parse(source: String, options: ParseOptions): ParseResult {
        val preprocessed = Preprocessor(options.attributes, options.readFile, options.maxIncludeDepth)
            .process(source, options.path)
        val relocation = SourceRelocation(preprocessed.lines, options.path)
        return parseSafely(preprocessed.diagnostics, { SourceLines.of(preprocessed.lines, options.path) }) {
            relocation.relocate(blockTreeParser.parseDocument(preprocessed.lines, options.attributes))
        }
    }

    private fun parseSafely(
        diagnostics: List<PreprocessorDiagnostic> = emptyList(),
        sources: () -> SourceLines = { SourceLines.EMPTY },
        parseDocument: () -> AsgDocument,
    ): ParseResult {
        return try {
            ParseResult(
                document = parseDocument(),
                errors = emptyList(),
                warnings = emptyList(),
                diagnostics = diagnostics,
                sources = sources(),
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
                diagnostics = diagnostics,
            )
        }
    }
}
