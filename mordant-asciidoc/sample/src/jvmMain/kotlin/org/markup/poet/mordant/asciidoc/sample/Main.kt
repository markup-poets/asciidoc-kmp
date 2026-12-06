package org.markup.poet.mordant.asciidoc.sample

import com.github.ajalt.mordant.terminal.Terminal
import org.markup.poet.mordant.asciidoc.AsciiDoc
import java.io.File

/** Renders the AsciiDoc file given as the only argument to the terminal. */
fun main(args: Array<String>) {
    val path = args.singleOrNull() ?: error("usage: <file.adoc>")
    Terminal().println(AsciiDoc(File(path).readText()))
}
