package org.markup.poet.asciidoc.parser

/**
 * How [DefaultAsciidocParser.parse] reads a document that may use the preprocessor
 * directives `include`, `ifdef`, `ifndef` and `ifeval`.
 *
 * @param path the path of the document, relative to the root directory, with forward slashes.
 *   Include targets are resolved from it, and diagnostics name it.
 * @param attributes attributes set from outside the document. Their names are not
 *   case-sensitive. They win over attribute entries in the document. A `null` value keeps the
 *   attribute unset. A value that ends with `@` is a default the document may change.
 * @param readFile returns the contents of the file at a path relative to the root directory
 *   (forward slashes), or `null` if there is no such file. It is asked for every include, so
 *   it is also the place to refuse files. The default finds no file.
 * @param maxIncludeDepth how deep includes may nest.
 */
class ParseOptions(
    val path: String = "input.adoc",
    val attributes: Map<String, String?> = emptyMap(),
    val readFile: (path: String) -> String? = { null },
    val maxIncludeDepth: Int = 64,
)
