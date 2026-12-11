package org.markup.poet.asciidoc.parser

import org.markup.poet.asciidoc.asg.AsgDocument
import org.markup.poet.asciidoc.asg.Inline
import org.markup.poet.asciidoc.asg.Location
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
 * include, a malformed conditional. It is empty when the preprocessor did not run.
 *
 * [sources] has the source lines, to get the text as the author wrote it: see [sourceText].
 */
data class ParseResult(
    val document: AsgDocument,
    val errors: List<ParseError>,
    val warnings: List<ParseWarning>,
    val diagnostics: List<PreprocessorDiagnostic> = emptyList(),
    val sources: SourceLines = SourceLines.EMPTY,
) {
    /** The source text that [location] covers, before any substitution. See [SourceLines.text]. */
    fun sourceText(location: Location?): String? = sources.text(location)

    /**
     * The source text of a run of inlines, before any substitution. For a title this is the
     * title as it stands in the source line: `L'atelier *AsciiDoc*`, where the inlines have a
     * typographic apostrophe and a bold span.
     */
    fun sourceText(inlines: List<Inline>): String? = sources.text(inlines)
}
