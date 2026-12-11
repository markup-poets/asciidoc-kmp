package org.markup.poet.html.cli

import org.markup.poet.asciidoc.parser.DefaultAsciidocParser
import org.markup.poet.asciidoc.parser.ParseResult
import org.markup.poet.asciidoc.preprocessor.Preprocessor
import org.markup.poet.asciidoc.preprocessor.PreprocessorDiagnostic

/** A parsed document and what the preprocessor reported on the way. */
class PreprocessedParse(val result: ParseResult, val diagnostics: List<PreprocessorDiagnostic>)

/**
 * Runs the preprocessor over [content] and parses its output, so that conditional
 * directives (`ifdef`, `ifndef`, `ifeval`) are evaluated and `include` directives are
 * resolved before the parser sees the text.
 *
 * [readFile] gets the path of an included file relative to the directory of the input
 * file and returns its contents, or `null` if there is no such file. Paths that leave
 * that directory (absolute paths, `..`) are never passed on: the file counts as missing.
 */
fun preprocessAndParse(content: String, inputName: String, readFile: (path: String) -> String?): PreprocessedParse {
    val preprocessed = Preprocessor(readFile = { path -> if (staysInside(path)) readFile(path) else null })
        .process(content, inputName)
    val result = DefaultAsciidocParser().parse(preprocessed.text, preprocessed.lines.map { it.leveloffset })
    return PreprocessedParse(result, preprocessed.diagnostics)
}

/** True for a relative path that does not climb out of its root directory. */
internal fun staysInside(path: String): Boolean {
    if (path.isEmpty() || path.startsWith("/") || path.startsWith("\\") || path.getOrNull(1) == ':') return false
    var depth = 0
    for (segment in path.replace('\\', '/').split('/')) {
        when (segment) {
            "", "." -> Unit
            ".." -> if (--depth < 0) return false
            else -> depth++
        }
    }
    return true
}

/** The directory part of [path], with its trailing separator; empty for a bare file name. */
internal fun directoryOf(path: String): String {
    val cut = maxOf(path.lastIndexOf('/'), path.lastIndexOf('\\'))
    return if (cut < 0) "" else path.substring(0, cut + 1)
}
