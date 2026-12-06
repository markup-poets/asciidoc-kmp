/*
 * Adapted from the internal BlockQuote widget of Mordant's mordant-markdown module
 * (https://github.com/ajalt/mordant), Copyright AJ Alt, licensed under the Apache License 2.0.
 * Changed: package name only.
 */
package org.markup.poet.mordant.asciidoc

import com.github.ajalt.mordant.rendering.*
import com.github.ajalt.mordant.terminal.Terminal

internal class BlockQuote(private val content: Widget) : Widget {
    override fun measure(t: Terminal, width: Int): WidthRange {
        return content.measure(t, width - 2) + 2
    }

    override fun render(t: Terminal, width: Int): Lines {
        val style = t.theme.style("markdown.blockquote")
        val bar = Span.word(t.theme.string("markdown.blockquote.bar"), style)
        val justBar = Line(listOf(bar))
        val paddedBar = listOf(bar, Span.space(style = style))
        val lines = content.render(t, width - 2).withStyle(style).lines
        return Lines(lines.map { if (it.isEmpty()) justBar else Line(paddedBar + it) })
    }
}
