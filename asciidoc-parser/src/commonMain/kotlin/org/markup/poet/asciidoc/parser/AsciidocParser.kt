package org.markup.poet.asciidoc.parser

import org.markup.poet.asciidoc.asg.AsgDocument
import org.markup.poet.asciidoc.error.ParseError
import org.markup.poet.asciidoc.error.ParseWarning
import org.markup.poet.asciidoc.preprocessor.PreprocessorDiagnostic

/**
 * Main parser interface for processing AsciiDoc source text.
 */
interface AsciidocParser {
    /**
     * Parse AsciiDoc source text into the ASG document model.
     */
    fun parse(source: String): ParseResult
}

/**
 * Result of parsing operation containing the ASG document and any errors/warnings.
 *
 * [diagnostics] has what the preprocessor reported, each with its file and line: a missing
 * include, a conditional that is never closed. It is empty when the preprocessor did not run.
 */
data class ParseResult(
    val document: AsgDocument,
    val errors: List<ParseError>,
    val warnings: List<ParseWarning>,
    val diagnostics: List<PreprocessorDiagnostic> = emptyList(),
)
